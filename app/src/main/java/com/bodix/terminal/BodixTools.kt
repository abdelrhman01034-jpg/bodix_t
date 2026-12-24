package com.bodix.terminal

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Toast
import java.io.File

/** Native, app-private tools. All file operations are confined to the BODIX home directory. */
internal object BodixTools {
    private fun home(context: Context) = File(context.filesDir, "home").apply { mkdirs() }

    fun fileManager(context: Context, onEdit: (File) -> Unit) {
        browse(context, home(context), onEdit)
    }

    private fun browse(context: Context, directory: File, onEdit: (File) -> Unit) {
        val root = home(context).canonicalFile
        val current = directory.canonicalFile
        if (current != root && !current.path.startsWith(root.path + File.separator)) {
            Toast.makeText(context, "Access outside BODIX home is blocked", Toast.LENGTH_SHORT).show()
            return
        }
        val children = current.listFiles()?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name }) ?: emptyList()
        val labels = mutableListOf<String>()
        val targets = mutableListOf<File?>()
        if (current != root) { labels.add(".."); targets.add(current.parentFile) }
        children.forEach { labels.add((if (it.isDirectory) "📁 " else "📄 ") + it.name); targets.add(it) }
        AlertDialog.Builder(context)
            .setTitle("Files • /home/" + current.relativeTo(root).path.let { if (it == ".") "" else it })
            .setItems(labels.toTypedArray()) { _, which ->
                val selected = targets[which] ?: root
                if (selected.isDirectory) browse(context, selected, onEdit) else onEdit(selected)
            }
            .setPositiveButton("New file") { _, _ -> prompt(context, "New file name", "") { name ->
                if (!validName(name)) toast(context, "Invalid file name")
                else {
                    val file = File(current, name)
                    if (file.exists()) toast(context, "File already exists")
                    else { runCatching { file.createNewFile() }.onSuccess { onEdit(file) }.onFailure { toast(context, it.message ?: "Cannot create file") } }
                }
            } }
            .setNeutralButton("New folder") { _, _ ->
                prompt(context, "Create folder", "") { name ->
                    if (!validName(name)) toast(context, "Invalid folder name")
                    else runCatching { File(current, name).mkdirs() }.onFailure { toast(context, it.message ?: "Cannot create folder") }
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    fun editFile(context: Context, file: File) {
        val root = home(context).canonicalFile
        val target = runCatching { file.canonicalFile }.getOrNull() ?: return
        if (target != root && !target.path.startsWith(root.path + File.separator)) {
            toast(context, "Access outside BODIX home is blocked"); return
        }
        if (target.isDirectory) { toast(context, "Select a file, not a folder"); return }
        if (target.length() > 1024 * 1024) { toast(context, "File is larger than 1 MB; use the terminal editor"); return }
        val editor = EditText(context).apply {
            setText(runCatching { target.readText() }.getOrDefault(""))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            minLines = 12
            setSelection(text.length)
        }
        val scroll = ScrollView(context).apply { addView(editor) }
        AlertDialog.Builder(context)
            .setTitle(target.name)
            .setView(scroll, 18, 4, 18, 4)
            .setPositiveButton("Save") { _, _ ->
                runCatching { target.writeText(editor.text.toString()) }
                    .onSuccess { toast(context, "Saved: " + target.name) }
                    .onFailure { toast(context, it.message ?: "Save failed") }
            }
            .setNeutralButton("Run in terminal") { _, _ ->
                runCatching { target.writeText(editor.text.toString()) }
                    .onFailure { toast(context, it.message ?: "Save failed"); return@setNeutralButton }
                val quoted = "'" + target.absolutePath.replace("'", "'\\''") + "'"
                val command = when (target.extension.lowercase()) {
                    "py" -> "python $quoted"
                    "js" -> "node $quoted"
                    "sh" -> "bash $quoted"
                    else -> "cat $quoted"
                }
                (context as? MainActivity)?.runTerminalCommand(command)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    fun codeEditor(context: Context, onEdit: (File) -> Unit) {
        val root = home(context)
        val files = root.walkTopDown().filter { it.isFile && it.length() <= 1024 * 1024 }.take(200).toList()
        val labels = files.map { it.relativeTo(root).path }.toTypedArray()
        AlertDialog.Builder(context).setTitle("Code Editor")
            .setItems(labels) { _, index -> onEdit(files[index]) }
            .setPositiveButton("New file") { _, _ -> prompt(context, "File name (inside /home)", "main.py") { name ->
                if (!validName(name)) toast(context, "Use a simple file name")
                else {
                    val file = File(root, name)
                    if (file.exists()) toast(context, "File already exists")
                    else { runCatching { file.createNewFile() }.onSuccess { onEdit(file) }.onFailure { toast(context, it.message ?: "Create failed") } }
                }
            } }
            .setNegativeButton("Close", null).show()
    }

    fun packages(context: Context, run: (String) -> Unit) {
        val options = arrayOf("Update package lists", "Upgrade installed packages", "Search packages", "Install package(s)")
        AlertDialog.Builder(context).setTitle("Native Termux Packages")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> run("pkg update")
                    1 -> run("pkg upgrade")
                    2 -> prompt(context, "Package search", "") { query ->
                        if (query.isBlank() || query.length > 80 || !query.matches(Regex("[A-Za-z0-9+_. -]+"))) toast(context, "Invalid search")
                        else run("pkg search '" + query.replace("'", "") + "'")
                    }
                    3 -> prompt(context, "Package names (space separated)", "python") { names ->
                        val parts = names.trim().split(Regex("\\s+"))
                        if (parts.isEmpty() || parts.any { !it.matches(Regex("[A-Za-z0-9+_.-]+")) }) toast(context, "Invalid package name")
                        else run("pkg install " + parts.joinToString(" "))
                    }
                }
            }.setNegativeButton("Close", null).show()
    }

    fun settings(context: Context) {
        val prefix = File(context.filesDir, "usr")
        val details = "BODIX Terminal\nVersion 1.2-termux-vt\nArchitecture: " +
            (android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown") +
            "\nHome: " + home(context).absolutePath +
            "\nPrefix: " + prefix.absolutePath +
            "\nBootstrap: " + if (File(prefix, "bin/bash").canExecute()) "installed" else "not installed"
        AlertDialog.Builder(context).setTitle("Settings & Runtime").setMessage(details)
            .setPositiveButton("Clear terminal") { _, _ -> (context as? MainActivity)?.runTerminalCommand("clear") }
            .setNegativeButton("Close", null).show()
    }

    fun help(context: Context) {
        val message = "BODIX Terminal\n\n• Tap the session label to switch active sessions.\n• Use + New Session to create another shell.\n• Floating Terminal shares the active shell session.\n• Files and code are stored inside the private BODIX home directory.\n• Packages uses the native Termux pkg/apt tools.\n\nUseful commands:\npkg update\npkg search python\npkg install python git nodejs\npython file.py\nnode file.js\n\nIf package installation fails, the signed BODIX package repository must be published and configured first."
        AlertDialog.Builder(context).setTitle("Help").setMessage(message)
            .setPositiveButton("Open support") { _, _ ->
                runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://t.me/Body_beh1"))) }
            }.setNegativeButton("Close", null).show()
    }

    private fun prompt(context: Context, title: String, initial: String, action: (String) -> Unit) {
        val input = EditText(context).apply { setText(initial); singleLine = true }
        AlertDialog.Builder(context).setTitle(title).setView(input)
            .setPositiveButton("Continue") { _, _ -> action(input.text.toString().trim()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun validName(value: String) = value.isNotBlank() && value.length <= 120 &&
        value != "." && value != ".." && !value.contains('/') && !value.contains('\\') &&
        !value.contains('\u0000')

    private fun toast(context: Context, message: String) =
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
