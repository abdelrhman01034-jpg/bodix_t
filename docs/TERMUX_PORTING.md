# BODIX native Termux port

## Runtime

BODIX uses the official Termux `terminal-view`, `terminal-emulator`, and `TerminalSession` PTY implementation. The foreground terminal and floating terminal attach to the same session object. Native Termux `bash`, `apt`, `dpkg`, and `pkg` run from the BODIX prefix at `files/usr`.

The app does not use Debian/PRoot as its package manager. `BodixPackageRepository` removes upstream `com.termux` source entries and configures the signed BODIX main repository. The rebuilt `root-repo` and `x11-repo` setup packages add BODIX-signed root and X11 sources when requested. This is essential: upstream Termux binaries are built with app-specific paths and must not be mixed with BODIX binaries.

## Fork identity

`scripts/configure-termux-fork.py` changes only the two build properties that upstream documents as safe for a fork:

- `TERMUX__NAME="BODIX"`
- `TERMUX_APP__PACKAGE_NAME="com.bodix.terminal"`

The official `properties.sh` derives `TERMUX_APP__DATA_DIR`, `TERMUX__ROOTFS`, `TERMUX__HOME`, and `TERMUX__PREFIX` from those values. Do not append guessed `TERMUX_REPO_*` variables or change `TERMUX__INTERNAL_NAME`; upstream explicitly warns against changing other properties unless doing a full fork.

## Building the complete native package catalogue

The `full-package-catalog.yml` workflow runs `scripts/build-full-termux-catalog.sh` for the selected ABI(s). That script:

1. Clones the official `termux/termux-packages` repository.
2. Applies the BODIX fork-safe package identity.
3. Uses the official Docker package builder and `build-all.sh` with the complete upstream build order.
4. Collects all generated `.deb` packages and builds `Packages`/`Packages.gz` indexes for the ABI.
5. The publish job combines architecture indexes, generates APT `Release` metadata, signs `Release` and `InRelease`, and deploys the repository to GitHub Pages.

The supported upstream architectures are `aarch64`, `arm`, `i686`, and `x86_64`. Building all packages for all four architectures is extremely resource intensive and may exceed GitHub runner disk/time quotas. A failed build should be rerun for one ABI at a time; the workflow exposes each ABI as a manual input.

## Signing and deployment

A stable signing key is mandatory. Store its ASCII-armored private key in the GitHub Actions secret `BODIX_APT_SIGNING_PRIVATE_KEY`. If encrypted, store its passphrase in `BODIX_APT_SIGNING_PASSPHRASE`. The workflows import this key at runtime, export only the public key into the APK assets, and use the private key only to sign repository metadata.

Enable GitHub Pages with **Settings → Pages → Build and deployment → Source: GitHub Actions**. The repository is deployed at `https://OWNER.github.io/REPOSITORY/apt/` and the Android workflow writes that URL to `app/src/main/assets/bodix-repo-url.txt`.

Never commit or upload the private signing key as a normal source file. The public key `bodix-archive-keyring.gpg` is safe to embed in the app.

## Manual device verification

After the repository is deployed and the APK is built, test on a physical Android device:

```sh
printf '%s\n' "$PREFIX" "$HOME"
bash --version
pkg update
pkg search python
pkg install python git nodejs openssh
apt update
```

Also verify `python --version`, `node --version`, `git --version`, `ssh -V`, Ctrl-C/Ctrl-D, terminal resizing, text selection/copy/paste, and that the floating window controls the same PTY session.

## Upstream references

- Build packages: https://github.com/termux/termux-packages/wiki/Building-packages
- Build environment: https://github.com/termux/termux-packages/wiki/build-environment
- Termux fork-safe properties: `scripts/properties.sh` in the upstream `termux/termux-packages` repository.
