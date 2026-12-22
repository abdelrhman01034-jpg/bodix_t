package com.bodix.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.content.Context.INPUT_METHOD_SERVICE
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalViewClient

/** Thin app-owned adapter around the official Termux VT emulator callbacks. */
internal class BodixSessionClient(
    private val context: Context,
    private val changed: (TerminalSession) -> Unit,
    private val finished: (TerminalSession) -> Unit
) : TerminalSessionClient {
    override fun onTextChanged(changedSession: TerminalSession) = changed(changedSession)
    override fun onTitleChanged(changedSession: TerminalSession) = changed(changedSession)
    override fun onSessionFinished(finishedSession: TerminalSession) = finished(finishedSession)
    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("BODIX terminal", text))
    }
    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip ?: return
        val value = clip.getItemAt(0).coerceToText(context)?.toString() ?: return
        session?.write(value.toByteArray(), 0, value.toByteArray().size)
    }
    override fun onBell(session: TerminalSession) { }
    override fun onColorsChanged(session: TerminalSession) { }
    override fun onTerminalCursorStateChange(state: Boolean) { }
    override fun setTerminalShellPid(session: TerminalSession, pid: Int) { }
    override fun getTerminalCursorStyle(): Int? = null
    override fun logError(tag: String, message: String) { android.util.Log.e("BODIX/$tag", message) }
    override fun logWarn(tag: String, message: String) { android.util.Log.w("BODIX/$tag", message) }
    override fun logInfo(tag: String, message: String) { android.util.Log.i("BODIX/$tag", message) }
    override fun logDebug(tag: String, message: String) { android.util.Log.d("BODIX/$tag", message) }
    override fun logVerbose(tag: String, message: String) { android.util.Log.v("BODIX/$tag", message) }
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) { android.util.Log.e("BODIX/$tag", message, e) }
    override fun logStackTrace(tag: String, e: Exception) { android.util.Log.e("BODIX/$tag", "", e) }
}

internal class BodixTerminalViewClient(
    private val context: Context,
    private val terminalView: View,
    private val controlArmed: () -> Boolean = { false },
    private val altArmed: () -> Boolean = { false },
    private val consumeModifiers: () -> Unit = { }
) : TerminalViewClient {
    override fun onScale(scale: Float) = scale.coerceIn(0.75f, 1.5f)
    override fun onSingleTapUp(e: MotionEvent) {
        terminalView.requestFocus()
        val imm = context.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(terminalView, InputMethodManager.SHOW_IMPLICIT)
    }
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = true
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) { }
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession) = false
    override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean { consumeModifiers(); return false }
    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey() = controlArmed()
    override fun readAltKey() = altArmed()
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean {
        if (controlArmed() || altArmed()) consumeModifiers()
        return false
    }
    override fun onEmulatorSet() { }
    override fun logError(tag: String, message: String) { android.util.Log.e("BODIX/$tag", message) }
    override fun logWarn(tag: String, message: String) { android.util.Log.w("BODIX/$tag", message) }
    override fun logInfo(tag: String, message: String) { android.util.Log.i("BODIX/$tag", message) }
    override fun logDebug(tag: String, message: String) { android.util.Log.d("BODIX/$tag", message) }
    override fun logVerbose(tag: String, message: String) { android.util.Log.v("BODIX/$tag", message) }
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) { android.util.Log.e("BODIX/$tag", message, e) }
    override fun logStackTrace(tag: String, e: Exception) { android.util.Log.e("BODIX/$tag", "", e) }
}
