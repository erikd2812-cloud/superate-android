package com.superate.app.data.local

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Installs visual resources shipped in the APK into app-private persistent storage.
 * Files are replaced atomically so an interrupted update never destroys the last
 * successfully installed copy. No network or shared-storage permission is needed.
 */
class BundledBrandingAssetStore(private val context: Context) {
    private val destination = File(context.filesDir, "branding")

    fun installBundledAssets() {
        val names = runCatching { context.assets.list("branding").orEmpty() }
            .getOrDefault(emptyArray())
        if (names.isEmpty()) return
        if (!destination.exists() && !destination.mkdirs()) return

        names.filter { it.isNotBlank() && !it.contains('/') && !it.contains(92.toChar()) }
            .forEach { name ->
                runCatching {
                    val bytes = context.assets.open("branding/$name").use { it.readBytes() }
                    val target = File(destination, name)
                    if (target.isFile && target.readBytes().contentEquals(bytes)) return@runCatching

                    val temporary = File.createTempFile("branding-", ".tmp", destination)
                    try {
                        temporary.outputStream().use { it.write(bytes) }
                        try {
                            Files.move(
                                temporary.toPath(),
                                target.toPath(),
                                StandardCopyOption.REPLACE_EXISTING,
                                StandardCopyOption.ATOMIC_MOVE
                            )
                        } catch (_: Exception) {
                            Files.move(
                                temporary.toPath(),
                                target.toPath(),
                                StandardCopyOption.REPLACE_EXISTING
                            )
                        }
                    } finally {
                        if (temporary.exists()) temporary.delete()
                    }
                }
            }
    }

    fun localAsset(name: String): File? {
        if (name.isBlank() || name.contains('/') || name.contains(92.toChar())) return null
        return File(destination, name).takeIf { it.isFile }
    }
}
