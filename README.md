# BODIX Terminal

BODIX is a Termux-derived Android terminal experience with its own application identity (`com.bodix.terminal`), BODIX branding, a hidden side drawer, extra keys, multiple persistent sessions, and a movable floating terminal.

## Runtime design

- Uses the official Termux `terminal-view` / `terminal-emulator` libraries for VT rendering, keyboard input, scrollback, text selection, ANSI colours, alternate screen support and terminal sessions.
- Uses the official Termux `TerminalSession` PTY implementation. The main terminal and floating terminal attach to the same process-wide session objects.
- Starts a foreground terminal service when BODIX opens. The service owns the process lifetime and notification while the app is in the background; overlay permission is needed only for the optional floating bubble, not for keeping shell sessions active.
- The service is configured not to stop when the app task is swiped away. As with Termux, Android force-stop, reboot, or killing the app process can end live shell processes; a restarted service cannot resurrect a process that Android already killed.
- Builds the Termux bootstrap and package recipes from the official `termux/termux-packages` source with the BODIX Android identity `com.bodix.terminal`.
- The native Termux `apt`, `dpkg`, and `pkg` tools are used in the same BODIX prefix and share one package database. Debian/PRoot is not used as a substitute package manager.
- BODIX's APT sources are separately rebuilt and signed for the upstream `main`, `root`, and `x11` channels. The `root-repo` and `x11-repo` setup packages are patched to point to BODIX. Official `com.termux` binary repositories are never used because their binaries embed different app data paths.
- The bootstrap workflow includes Bash, APT, `pkg`, core utilities, Python, Node.js, Git, OpenSSH and PRoot. Additional packages are installed with native `pkg` from the BODIX repository.

## First launch and package commands

The full package-catalogue workflow can build BODIX packages for `aarch64`, `arm`, `i686` and `x86_64`. The Android APK workflow currently embeds the `aarch64` bootstrap only (ARM64). It also embeds the BODIX repository URL and public signing key when the signing secret is configured. The package repository must be published before package installation/update works.

Inside BODIX:

```sh
pkg update
pkg upgrade
pkg search python
pkg install python git nodejs openssh
apt update
apt install curl
# Optional Termux channels:
pkg install root-repo x11-repo
```

These commands use the native Termux package manager and BODIX package index. Package names and availability follow the upstream Termux recipes rebuilt for BODIX, not Debian stable.

## Full native Termux package catalogue

Run **Actions → BODIX full native Termux package catalogue**. The workflow:

1. Checks out the official `termux/termux-packages` recipes.
2. Changes only the documented fork-safe build properties: BODIX product name and `TERMUX_APP__PACKAGE_NAME=com.bodix.terminal`. The build system derives the correct private data path and prefix from those values.
3. Runs the official Docker-based Termux build environment and `build-all.sh` for the full dependency-resolved package build order.
4. Builds the selected architecture(s), creates APT `Packages` indexes, combines them into one signed repository, and deploys it to GitHub Pages under `/apt/`.

The workflow defaults to **all four ABIs** and keeps the upstream `main`, `root`, and `x11` channels separate. This is a very large native build and may exceed GitHub-hosted runner time, disk or Pages site-size limits. If it fails, rerun one ABI at a time (`aarch64`, `arm`, `i686`, `x86_64`). Start with `aarch64` for an ARM64 Android device. The generated repository is separate from the APK and can be updated independently.

## Required one-time GitHub setup

APT repositories must be signed with a stable private key. Do not commit the private key into the repository.

1. Create an OpenPGP signing key on your own trusted computer.
2. Export the armored private key and add its full contents as a GitHub Actions secret named `BODIX_APT_SIGNING_PRIVATE_KEY`.
3. If the key is passphrase-protected, add `BODIX_APT_SIGNING_PASSPHRASE` as another Actions secret.
4. In repository Settings → Pages, select **GitHub Actions** as the deployment source.

The same private-key secret is used only by GitHub Actions to sign repository metadata; the APK contains only the public key. Never place the private key in app assets or commit it to Git.

## Build APK

First run **Actions → BODIX full native Termux package catalogue** and wait for the repository deployment. Then run **Actions → BODIX Android build** after the signing secret and GitHub Pages have been configured. The current APK workflow builds and embeds the ARM64 (`aarch64`) Termux bootstrap, then builds and uploads `BODIX-ARM64-debug-apk`.

Local build prerequisites: JDK 17, Gradle 8.6, Android SDK platform 34 and Android Build Tools 34.0.0.

The supported reproducible build is the **BODIX Android build** GitHub Actions workflow, which generates the bootstrap asset before invoking Gradle. A local Gradle-only build requires the matching `bootstrap-aarch64.zip` to already exist in `app/src/main/assets/`.

## Verification and limits

- The source package is statically checked, but this environment does not have Android SDK/NDK or Docker access to execute the complete Termux package build or compile/install the APK. GitHub Actions must run the real builds.
- The full Termux package build is resource-intensive. Four complete ABI builds may exceed hosted-runner limits; run architectures separately if necessary.
- The GitHub Pages site has storage/bandwidth limits. If the complete package repository exceeds those limits, host the exact same signed `/apt/` directory on a static object-storage/CDN service and update the repository URL embedded in the Android build.
- Android may stop background processes under battery or memory pressure. The foreground service helps preserve the floating terminal, but Android does not guarantee indefinite execution.

## Upstream and licensing

BODIX uses Termux terminal libraries and rebuilds Termux package recipes. Review upstream and package-specific licenses/notices before redistribution:

- https://github.com/termux/termux-app
- https://github.com/termux/termux-packages
- https://github.com/termux/termux-app/wiki/Termux-Libraries
