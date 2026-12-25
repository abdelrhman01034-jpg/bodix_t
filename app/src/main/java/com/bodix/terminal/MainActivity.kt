package com.bodix.terminal

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.content.Context
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import android.view.View
import android.view.MotionEvent
import android.widget.GridLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.termux.view.TerminalView
import android.app.AlertDialog

class MainActivity : AppCompatActivity() {
    private var activeSession: TerminalEngine.Session? = null
    private var unsubscribeOutput: (() -> Unit)? = null
    private lateinit var output: TerminalView
    private lateinit var sessionLabel: TextView
    private var ctrlArmed = false
    private var altArmed = false
    private lateinit var drawer: View
    private lateinit var scrim: View
    private lateinit var keyboardBar: GridLayout
    private var downX = 0f
    private var downY = 0f
    @Volatile private var startingSession = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        output = findViewById(R.id.tvTerminal)
        sessionLabel = findViewById(R.id.tvSession)
        sessionLabel.setOnClickListener { cycleSession() }
        drawer = findViewById(R.id.sideDrawer)
        scrim = findViewById(R.id.drawerScrim)
        keyboardBar = findViewById(R.id.keyboardBar)
        output.setOnClickListener { showTerminalKeyboard() }
        // Start the foreground session keeper while the activity is visible.
        // This does not require overlay permission; FLOAT remains an optional surface.
        ContextCompat.startForegroundService(
            this,
            Intent(this, FloatingTerminalService::class.java).setAction(FloatingTerminalService.ACTION_KEEP_ALIVE)
        )
        startSession()
        findViewById<Button>(R.id.btnMenu).setOnClickListener { toggleDrawer() }
        scrim.setOnClickListener { closeDrawer() }
        findViewById<Button>(R.id.menuHome).setOnClickListener { closeDrawer() }
        findViewById<Button>(R.id.menuKeyboard).setOnClickListener {
            closeDrawer()
            keyboardBar.visibility = if (keyboardBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        findViewById<Button>(R.id.menuSettings).setOnClickListener { closeDrawer(); BodixTools.settings(this) }
        findViewById<Button>(R.id.menuCode).setOnClickListener { closeDrawer(); BodixTools.codeEditor(this) { BodixTools.editFile(this, it) } }
        findViewById<Button>(R.id.menuPackages).setOnClickListener { closeDrawer(); BodixTools.packages(this) { runTerminalCommand(it) } }
        findViewById<Button>(R.id.menuHelp).setOnClickListener { closeDrawer(); BodixTools.help(this) }
        findViewById<View>(R.id.mainContent).setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; false }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - downX
                    val dy = kotlin.math.abs(event.y - downY)
                    if (dy < 90 && downX < 28 && dx > 90) { openDrawer(); true }
                    else if (dy < 90 && dx < -90 && drawer.visibility == View.VISIBLE) { closeDrawer(); true }
                    else false
                }
                else -> false
            }
        }
        findViewById<Button>(R.id.btnNewSession).setOnClickListener { closeDrawer(); startSession(createNew = true) }
        findViewById<Button>(R.id.btnFloating).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                Toast.makeText(this, "Allow display over other apps, then tap again.", Toast.LENGTH_LONG).show()
            } else ContextCompat.startForegroundService(
                this,
                Intent(this, FloatingTerminalService::class.java).setAction(FloatingTerminalService.ACTION_SHOW_FLOATING)
            )
        }
        findViewById<TextView>(R.id.btnTelegram).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Body_beh1")))
        }
        bindKey(R.id.keyEsc, "\u001b")
        bindKey(R.id.keyTab, "\t")
        bindKey(R.id.keyHome, "\u001b[H")
        bindKey(R.id.keyUp, "\u001b[A")
        bindKey(R.id.keyDown, "\u001b[B")
        bindKey(R.id.keyLeft, "\u001b[D")
        bindKey(R.id.keyRight, "\u001b[C")
        bindKey(R.id.keyEnd, "\u001b[F")
        bindKey(R.id.keyPgUp, "\u001b[5~")
        bindKey(R.id.keyPgDn, "\u001b[6~")
        findViewById<Button>(R.id.keyCtrl).setOnClickListener { ctrlArmed = !ctrlArmed; Toast.makeText(this, if (ctrlArmed) "CTRL armed" else "CTRL off", Toast.LENGTH_SHORT).show() }
        findViewById<Button>(R.id.keyAlt).setOnClickListener { altArmed = !altArmed; Toast.makeText(this, if (altArmed) "ALT armed" else "ALT off", Toast.LENGTH_SHORT).show() }
        findViewById<Button>(R.id.keyClear).setOnClickListener { send("\u000c") }
        findViewById<Button>(R.id.keyKeyboard).setOnClickListener { output.requestFocus(); (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(output, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT) }
    }

    private fun showTerminalKeyboard() {
        output.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        imm.showSoftInput(output, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
    }

    private fun openDrawer() { drawer.visibility = View.VISIBLE; scrim.visibility = View.VISIBLE }
    private fun closeDrawer() { drawer.visibility = View.GONE; scrim.visibility = View.GONE }
    private fun toggleDrawer() { if (drawer.visibility == View.VISIBLE) closeDrawer() else openDrawer() }

    private fun bindKey(id: Int, value: String) { findViewById<Button>(id).setOnClickListener { send(value); output.requestFocus() } }

    @Synchronized private fun startSession(createNew: Boolean = false) {
        if (startingSession) return
        startingSession = true
        // Bootstrap extraction can involve hundreds of megabytes. Never perform it
        // on the UI thread or Android may report an application-not-responding error.
        Thread({
            try {
                // Bootstrap extraction/configuration is disk-heavy and stays off the UI thread.
                TerminalEngine.prepare(applicationContext)
                runOnUiThread {
                    try {
                        val session = if (createNew) TerminalEngine.create(applicationContext)
                            else TerminalEngine.getOrCreate(applicationContext)
                        startingSession = false
                        if (!isFinishing && !isDestroyed) showSession(session)
                    } catch (e: Exception) {
                        startingSession = false
                        if (!isFinishing && !isDestroyed) {
                            Toast.makeText(this, "Unable to create terminal: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    startingSession = false
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(this, "Unable to start terminal: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }, "BODIX-Terminal-Init").start()
    }

    @Synchronized private fun showSession(session: TerminalEngine.Session) {
        activeSession = session
        TerminalEngine.activate(session.id)
        unsubscribeOutput?.invoke()
        unsubscribeOutput = TerminalEngine.subscribe(session) { output.post { output.onScreenUpdated() } }
        output.setTerminalViewClient(BodixTerminalViewClient(this, output, { ctrlArmed }, { altArmed }, { ctrlArmed = false; altArmed = false }))
        output.attachSession(session.terminal)
        output.requestFocus()
        output.post { showTerminalKeyboard() }
        sessionLabel.text = "SESSION ${session.id}  •  ${TerminalEngine.all().count { it.alive }} OPEN  •  TAP TO SWITCH"
    }

    private fun cycleSession() {
        val sessions = TerminalEngine.all().filter { it.alive }
        if (sessions.size < 2) return
        val currentIndex = sessions.indexOfFirst { it.id == activeSession?.id }
        showSession(sessions[(currentIndex + 1).mod(sessions.size)])
    }

    internal fun runTerminalCommand(command: String) {
        val session = activeSession ?: TerminalEngine.active()
        if (session == null || !session.alive) {
            Toast.makeText(this, "Terminal is not ready yet", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            TerminalEngine.write(session, command + "\n")
            output.post { output.onScreenUpdated() }
        } catch (e: Exception) {
            Toast.makeText(this, "Command failed: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    @Synchronized private fun send(value: String) {
        val session = activeSession ?: TerminalEngine.active() ?: return
        try {
            var data = value
            if (ctrlArmed && data.length == 1) { data = (data[0].code and 0x1f).toChar().toString(); ctrlArmed = false }
            if (altArmed) { data = "\u001b$data"; altArmed = false }
            TerminalEngine.write(session, data)
        } catch (e: Exception) { Toast.makeText(this, "Terminal input failed: ${e.localizedMessage}", Toast.LENGTH_SHORT).show() }
    }

    override fun onResume() {
        super.onResume()
        if (::output.isInitialized) {
            output.onScreenUpdated()
            // Bring up the software keyboard whenever the terminal screen is resumed.
            output.post { showTerminalKeyboard() }
        }
    }

    override fun onDestroy() {
        // Sessions remain owned by the process-wide engine so the floating overlay can reuse them.
        unsubscribeOutput?.invoke()
        unsubscribeOutput = null
        super.onDestroy()
    }
}
