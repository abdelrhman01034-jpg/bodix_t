package com.bodix.terminal

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.app.NotificationCompat
import com.termux.view.TerminalView
import kotlin.math.abs

class FloatingTerminalService : Service() {

    companion object {
        private const val CHANNEL_ID = "bodix_terminal_channel"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_STOP_SERVICE = "com.bodix.terminal.ACTION_STOP"
        const val ACTION_KEEP_ALIVE = "com.bodix.terminal.ACTION_KEEP_ALIVE"
        const val ACTION_SHOW_FLOATING = "com.bodix.terminal.ACTION_SHOW_FLOATING"
        private const val DRAG_THRESHOLD_PX = 10
    }

    private lateinit var windowManager: WindowManager
    private lateinit var floatingView: View
    private lateinit var layoutParams: WindowManager.LayoutParams

    private lateinit var bubbleContainer: FrameLayout
    private lateinit var terminalContainer: LinearLayout
    private lateinit var terminalHeader: LinearLayout
    private lateinit var tvOutput: TerminalView
    private lateinit var btnClear: Button
    private lateinit var btnMinimize: Button
    private lateinit var btnClose: Button

    private val mainHandler = Handler(Looper.getMainLooper())
    private var terminalSession: TerminalEngine.Session? = null
    private var unsubscribeOutput: (() -> Unit)? = null
    private var unsubscribeActive: (() -> Unit)? = null
    private var isAddedToWindow = false
    @Volatile private var creatingSession = false
    private var floatingCtrlArmed = false
    private var floatingAltArmed = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForegroundServiceNotification()

        // Keep the PTY owner alive even when the optional overlay permission is absent.
        // The foreground notification is the background-lifetime anchor, not the bubble.
        startPersistentShell()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                TerminalEngine.closeAll()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SHOW_FLOATING -> {
                if (!Settings.canDrawOverlays(this)) {
                    android.widget.Toast.makeText(this, "Allow display over other apps to use the floating terminal.", android.widget.Toast.LENGTH_LONG).show()
                } else if (!isAddedToWindow) {
                    setupFloatingWindow()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isAddedToWindow) {
            windowManager.removeView(floatingView)
            isAddedToWindow = false
        }
        unsubscribeOutput?.invoke()
        unsubscribeOutput = null
        unsubscribeActive?.invoke()
        unsubscribeActive = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
    }

    private fun startForegroundServiceNotification() {
        val openAppIntent = Intent(this, MainActivity::class.java)
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, FloatingTerminalService::class.java).apply {
            action = ACTION_STOP_SERVICE
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.action_stop_service),
                stopPendingIntent
            )
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("InflateParams")
    private fun setupFloatingWindow() {
        if (isAddedToWindow) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        floatingView = LayoutInflater.from(this).inflate(R.layout.floating_bubble, null)

        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 180
        }

        bubbleContainer = floatingView.findViewById(R.id.bubbleContainer)
        terminalContainer = floatingView.findViewById(R.id.terminalContainer)
        terminalHeader = floatingView.findViewById(R.id.terminalHeader)
        tvOutput = floatingView.findViewById(R.id.tvOutput)
        btnClear = floatingView.findViewById(R.id.btnClear)
        btnMinimize = floatingView.findViewById(R.id.btnMinimize)
        btnClose = floatingView.findViewById(R.id.btnClose)

        tvOutput.setTerminalViewClient(BodixTerminalViewClient(this, tvOutput, { floatingCtrlArmed }, { floatingAltArmed }, { floatingCtrlArmed = false; floatingAltArmed = false }))
        setupDragAndClickListeners()
        setupTerminalControls()

        windowManager.addView(floatingView, layoutParams)
        isAddedToWindow = true
        TerminalEngine.active()?.let { attachSession(it) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDragAndClickListeners() {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        bubbleContainer.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > DRAG_THRESHOLD_PX || abs(dy) > DRAG_THRESHOLD_PX) {
                        isDragging = true
                    }
                    layoutParams.x = initialX + dx
                    layoutParams.y = initialY + dy
                    windowManager.updateViewLayout(floatingView, layoutParams)
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        expandTerminal()
                    }
                    true
                }

                else -> false
            }
        }

        terminalHeader.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    layoutParams.x = initialX + (event.rawX - initialTouchX).toInt()
                    layoutParams.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(floatingView, layoutParams)
                    true
                }

                else -> false
            }
        }
    }

    private fun setupTerminalControls() {
        btnMinimize.setOnClickListener {
            minimizeTerminal()
        }

        btnClose.setOnClickListener {
            // Close only the floating window. Keep the background service and PTY sessions alive.
            if (isAddedToWindow) {
                windowManager.removeView(floatingView)
                isAddedToWindow = false
                unsubscribeOutput?.invoke()
                unsubscribeOutput = null
                terminalSession = null
            }
        }

        btnClear.setOnClickListener { sendFloating("\u000c") }
        bindFloatingKey(R.id.floatEsc, "\u001b")
        bindFloatingKey(R.id.floatTab, "\t")
        bindFloatingKey(R.id.floatUp, "\u001b[A")
        bindFloatingKey(R.id.floatDown, "\u001b[B")
        bindFloatingKey(R.id.floatLeft, "\u001b[D")
        bindFloatingKey(R.id.floatRight, "\u001b[C")
        bindFloatingKey(R.id.floatHome, "\u001b[H")
        bindFloatingKey(R.id.floatEnd, "\u001b[F")
        bindFloatingKey(R.id.floatPgUp, "\u001b[5~")
        bindFloatingKey(R.id.floatPgDn, "\u001b[6~")
        floatingView.findViewById<Button>(R.id.floatCtrl).setOnClickListener { floatingCtrlArmed = !floatingCtrlArmed }
        floatingView.findViewById<Button>(R.id.floatAlt).setOnClickListener { floatingAltArmed = !floatingAltArmed }
    }

    private fun bindFloatingKey(id: Int, value: String) {
        floatingView.findViewById<Button>(id).setOnClickListener { sendFloating(value) }
    }

    private fun sendFloating(value: String) {
        val session = terminalSession ?: TerminalEngine.active() ?: return
        try {
            var data = value
            if (floatingCtrlArmed && data.length == 1) {
                data = (data[0].code and 0x1f).toChar().toString()
                floatingCtrlArmed = false
            }
            if (floatingAltArmed) {
                data = "\u001b$data"
                floatingAltArmed = false
            }
            TerminalEngine.write(session, data)
            tvOutput.post { tvOutput.onScreenUpdated() }
        } catch (e: Exception) {
            android.util.Log.e("BODIX", "Floating terminal input failed", e)
        }
    }

    private fun expandTerminal() {
        bubbleContainer.visibility = View.GONE
        terminalContainer.visibility = View.VISIBLE

        layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        layoutParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        windowManager.updateViewLayout(floatingView, layoutParams)

        tvOutput.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        imm.showSoftInput(tvOutput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
    }

    private fun minimizeTerminal() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        imm.hideSoftInputFromWindow(tvOutput.windowToken, 0)

        terminalContainer.visibility = View.GONE
        bubbleContainer.visibility = View.VISIBLE

        layoutParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        windowManager.updateViewLayout(floatingView, layoutParams)
    }

    private fun startPersistentShell() {
        unsubscribeActive = TerminalEngine.observeActive { session ->
            mainHandler.post { if (isAddedToWindow) attachSession(session) }
        }
        if (TerminalEngine.active() == null && !creatingSession) {
            creatingSession = true
            Thread({
                try {
                    TerminalEngine.prepare(applicationContext)
                    mainHandler.post {
                        try {
                            val session = TerminalEngine.getOrCreate(applicationContext)
                            // The service also runs in keep-alive-only mode. In that mode
                            // no floating layout exists yet, so never touch the lateinit
                            // TerminalView until the overlay has actually been created.
                            terminalSession = session
                            if (isAddedToWindow) attachSession(session)
                        } catch (e: Exception) {
                            android.util.Log.e("BODIX", "Unable to create terminal session", e)
                        } finally {
                            creatingSession = false
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("BODIX", "Unable to prepare terminal", e)
                    mainHandler.post { creatingSession = false }
                }
            }, "BODIX-Floating-Terminal-Init").start()
        }
    }

    private fun attachSession(session: TerminalEngine.Session) {
        if (terminalSession?.id == session.id) return
        unsubscribeOutput?.invoke()
        terminalSession = session
        tvOutput.setTerminalViewClient(BodixTerminalViewClient(this, tvOutput, { floatingCtrlArmed }, { floatingAltArmed }, { floatingCtrlArmed = false; floatingAltArmed = false }))
        tvOutput.attachSession(session.terminal)
        unsubscribeOutput = TerminalEngine.subscribe(session) { mainHandler.post { if (terminalSession?.id == session.id) tvOutput.onScreenUpdated() } }
    }



}
