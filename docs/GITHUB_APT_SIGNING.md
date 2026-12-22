# BODIX APT signing setup

The native `pkg` client verifies repository metadata. Keep one signing key for the lifetime of the repository so already-installed BODIX builds continue trusting future package updates.

## Create a key

On a trusted computer with GnuPG installed:

```sh
gpg --full-generate-key
# Choose an OpenPGP key suitable for signing, and keep its passphrase safe.
gpg --list-secret-keys --keyid-format LONG
# Replace KEY_ID with the fingerprint or long key ID shown above.
gpg --armor --export-secret-keys KEY_ID > bodix-apt-private.asc
```

Copy the complete contents of `bodix-apt-private.asc` into the GitHub repository's Actions secret named `BODIX_APT_SIGNING_PRIVATE_KEY`. If the key has a passphrase, create a second Actions secret named `BODIX_APT_SIGNING_PASSPHRASE` with that passphrase.

Never commit `bodix-apt-private.asc`, paste it into an issue, or include it in the APK. The Android build exports only the public half to `bodix-archive-keyring.gpg`.

## Enable Pages

In the repository, open **Settings → Pages → Build and deployment** and choose **GitHub Actions**. Then run **Actions → BODIX full native Termux package catalogue**. Once that completes, run **Actions → BODIX Android build** to create an APK containing the matching public key and repository URL.

If the signing key is ever rotated, rebuild and redistribute the APK with the new public key before publishing packages signed by the new key.
