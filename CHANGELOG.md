# BODIX changelog

## 1.2-termux-vt
- Replaced the custom text-output terminal surface with the official Termux TerminalView and VT emulator library.
- Replaced the app-owned PTY reader/writer loop with official Termux TerminalSession sessions.
- Connected the main and floating terminal views to the same process-wide sessions.
- Removed the separate command input field from the floating window; input now goes directly to the terminal surface.
- Reopened app sessions reconnect to the active session instead of always creating a new one.
- Replaced the Debian/PRoot package bridge with native Termux `apt`, `dpkg`, and `pkg` backed by a BODIX-signed rebuild of the upstream Termux package channels.
- Added BODIX-specific bootstrap generation for aarch64, arm, i686 and x86_64, plus CI for native package catalogues and APK builds.

## 1.1-pty
- Initial PTY and floating-session prototype.
