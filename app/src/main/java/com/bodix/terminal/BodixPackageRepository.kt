package com.bodix.terminal

import android.content.Context
import java.io.File

/** Installs the BODIX-signed native Termux APT source configuration.
 * No com.termux binary repository is used by this fork. */
internal object BodixPackageRepository {
    @Synchronized fun configure(context: Context) {
        val prefix = File(context.filesDir, "usr")
        val apt = File(prefix, "etc/apt")
        if (!apt.exists()) return

        val repoUrl = runCatching {
            context.assets.open("bodix-repo-url.txt").bufferedReader().use { it.readText().trim().trimEnd('/') }
        }.getOrDefault("")
        val keyAsset = runCatching {
            context.assets.open("bodix-archive-keyring.gpg").use { it.readBytes() }
        }.getOrNull()

        // Remove upstream Termux source entries: their packages are compiled
        // for com.termux paths and must never be installed into BODIX.
        val sourcesDir = File(apt, "sources.list.d").apply { mkdirs() }
        // Remove only upstream Termux repository entries. Preserve BODIX root/x11
        // channel files installed later by the native root-repo/x11-repo packages.
        sourcesDir.listFiles()?.forEach { file ->
            val content = runCatching { file.readText() }.getOrDefault("")
            if (content.contains("packages.termux.dev") || content.contains("packages-cf.termux.dev")) {
                file.deleteRecursively()
            }
        }
        val sourceList = File(apt, "sources.list")
        val keyDir = File(apt, "trusted.gpg.d").apply { mkdirs() }
        val keyFile = File(keyDir, "bodix-archive-keyring.gpg")

        if (repoUrl.startsWith("https://") && keyAsset != null && keyAsset.isNotEmpty()) {
            keyFile.writeBytes(keyAsset)
            val arch = when (android.os.Build.SUPPORTED_ABIS.firstOrNull()) {
                "arm64-v8a" -> "aarch64"
                "armeabi-v7a", "armeabi" -> "arm"
                "x86_64" -> "x86_64"
                "x86" -> "i686"
                else -> ""
            }
            sourceList.writeText(
                if (arch.isNotEmpty()) buildString {
                    append("deb [arch=$arch signed-by=${keyFile.absolutePath}] $repoUrl stable main\n")
                } else "# BODIX repository unavailable for this device ABI\n"
            )
        } else {
            keyFile.delete()
            sourceList.writeText(
                "# BODIX repository is not configured yet.\n" +
                    "# Build and publish the signed BODIX Termux package catalogue first.\n"
            )
        }
    }
}
