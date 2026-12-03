package com.superate.app.data.local

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * Installs bundled visual resources into app-private persistent storage.
 * The APK remains the source of truth for updates; copying is atomic and
 * never requires external-storage permissions or network access.
 */
class BundledBrandingAssetStore(private val context: Context) {
    private val destination = File(context.filesDir, "branding")

    fun installBundledAssets() {
        val assetRoot = "branding"
        val names = runCatching { context.assets.list(assetRoot).orEmpty() }.getOrDefault(emptyArray())
        if (names.isEmpty()) return
        if (!destination.exists() && !destination.mkdirs()) return

        names.filterNot { it.isBlank() || it.contains('/') }.forEach { name ->
            runCatching {
                val target = File(destination, name)
                val sourceBytes = context.assets.open("$assetRoot/$name").use { it.readBytes() }
                if (target.isFile && target.readBytes().contentEquals(sourceBytes)) return@runCatching

                val temporary = File(destination, ".$name.tmp")
                temporary.outputStream().use { it.write(sourceBytes) }
                if (target.exists() && !target.delete()) {
                    temporary.delete()
                    return@runCatching
                }
                if (!temporary.renameTo(target)) {
                    temporary.delete()
                    return@runCatching
                }
            }
        }
    }

    fun localAsset(name: String): File? {
        if (name.isBlank() || name.contains('/') || name.contains('\\')) return null
        return File(destination, name).takeIf { it.isFile }
    }
}
