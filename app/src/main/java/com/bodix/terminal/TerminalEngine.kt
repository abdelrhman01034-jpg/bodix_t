package com.bodix.terminal

import android.content.Context
import android.os.Looper
import com.termux.terminal.TerminalSession
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Process-wide Termux TerminalSession owner shared by the main screen and floating overlay. */
object TerminalEngine {
    data class Session internal constructor(
        val id: Int,
        val terminal: TerminalSession,
        internal val listeners: CopyOnWriteArrayList<(String) -> Unit> = CopyOnWriteArrayList(),
        @Volatile var alive: Boolean = true,
        @Volatile internal var lastTranscript: String = ""
    )

    private val ids = AtomicInteger(0)
    private val sessions = CopyOnWriteArrayList<Session>()
    private val activeListeners = CopyOnWriteArrayList<(Session) -> Unit>()
    @Volatile private var activeId: Int = 0
    @Volatile private var bootstrapPrepared: Boolean = false
    @Volatile private var bootstrapInstalled: Boolean = false

    /** Heavy bootstrap work runs on a worker thread; TerminalSession itself must be created on main. */
    @Synchronized fun prepare(context: Context) {
        if (bootstrapPrepared) return
        val appContext = context.applicationContext
        bootstrapInstalled = TermuxBootstrap.installIfPresent(appContext)
        check(bootstrapInstalled) {
            "The ARM64 Termux bootstrap could not be installed. Refusing to start a misleading system-shell fallback."
        }
        BodixPackageRepository.configure(appContext)
        bootstrapPrepared = true
    }

    @Synchronized fun getOrCreate(context: Context): Session {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "TerminalSession must be created on the Android main thread"
        }
        return active() ?: create(context.applicationContext)
    }

    @Synchronized fun create(context: Context): Session {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "TerminalSession must be created on the Android main thread"
        }
        check(bootstrapPrepared) { "Terminal bootstrap has not been prepared" }
        val appContext = context.applicationContext
        val installed = bootstrapInstalled
        val home = File(appContext.filesDir, "home").apply { mkdirs() }
        val shell = if (installed) TermuxBootstrap.shell(appContext) else "/system/bin/sh"
        val env = if (installed) TermuxBootstrap.environment(appContext) else arrayOf(
            "HOME=${home.absolutePath}", "PATH=/system/bin:/system/xbin", "TERM=xterm-256color",
            "LANG=C.UTF-8", "TMPDIR=${appContext.cacheDir.absolutePath}"
        )
        lateinit var session: Session
        val client = BodixSessionClient(appContext, { changed ->
            if (changed === session.terminal) publishTranscript(session)
        }, { finished ->
            if (finished === session.terminal) {
                session.alive = false
                publishTranscript(session)
            }
        })
        val terminal = TerminalSession(shell, home.absolutePath, arrayOf("-i"), env, 5000, client)
        session = Session(ids.incrementAndGet(), terminal)
        sessions.add(session)
        activeId = session.id
        // Start PTY immediately; TerminalView will update the dimensions when attached.
        terminal.updateSize(100, 30)
        notifyActive(session)
        return session
    }

    private fun publishTranscript(session: Session) {
        val transcript = try {
            session.terminal.emulator?.screen?.transcriptText ?: ""
        } catch (_: Exception) { "" }
        val previous = session.lastTranscript
        session.lastTranscript = transcript
        val delta = if (transcript.startsWith(previous)) transcript.substring(previous.length) else transcript
        if (delta.isNotEmpty()) session.listeners.forEach { listener -> try { listener(delta) } catch (_: Exception) { } }
    }

    fun all(): List<Session> = sessions.toList()
    fun active(): Session? = sessions.firstOrNull { it.id == activeId && it.alive } ?: sessions.lastOrNull { it.alive }
    fun activate(id: Int) { sessions.firstOrNull { it.id == id && it.alive }?.let { activeId = id; notifyActive(it) } }
    fun history(session: Session): String = try { session.terminal.emulator?.screen?.transcriptText ?: session.lastTranscript } catch (_: Exception) { session.lastTranscript }
    fun observeActive(listener: (Session) -> Unit): () -> Unit { activeListeners.add(listener); active()?.let(listener); return { activeListeners.remove(listener) } }
    private fun notifyActive(session: Session) { activeListeners.forEach { listener -> try { listener(session) } catch (_: Exception) { } } }
    fun subscribe(session: Session, listener: (String) -> Unit): () -> Unit { session.listeners.add(listener); val history = history(session); if (history.isNotEmpty()) listener(history); return { session.listeners.remove(listener) } }
    fun write(session: Session, text: String) {
        check(session.alive && session.terminal.isRunning()) { "Terminal session has ended" }
        val bytes = text.toByteArray(Charsets.UTF_8)
        session.terminal.write(bytes, 0, bytes.size)
    }
    fun resize(session: Session, rows: Int, cols: Int) { if (session.alive) session.terminal.updateSize(cols, rows) }
    @Synchronized fun closeAll() { sessions.forEach { it.terminal.finishIfRunning(); it.alive = false; it.listeners.clear() }; sessions.clear(); activeListeners.clear(); activeId = 0 }
}
