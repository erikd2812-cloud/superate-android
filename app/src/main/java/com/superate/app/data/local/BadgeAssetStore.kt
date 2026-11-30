package com.superate.app.data.local

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import com.superate.app.domain.catalog.VerifiedBadgeManifest

/**
 * Persistent, code-addressed local badge cache.
 * The expected hash must come from a server-signed manifest verified before this method is called.
 */
class BadgeAssetStore(context: Context) {
    private val appContext = context.applicationContext
    private val badgeDirectory = File(appContext.filesDir, "specialty-badges")

    fun readBadge(code: String): ByteArray? {
        if (!CODE_PATTERN.matches(code)) return null
        val file = File(badgeDirectory, "$code.jpg")
        if (!file.isFile || file.length() > MAX_BADGE_BYTES) return null
        val bytes = file.readBytes()
        return bytes.takeIf(::isJpeg)
    }

    fun installBadge(code: String, bytes: ByteArray, manifest: VerifiedBadgeManifest) {
        require(CODE_PATTERN.matches(code)) { "Código de insignia inválido." }
        require(bytes.size in MIN_JPEG_BYTES..MAX_BADGE_BYTES) { "Tamaño de insignia no permitido." }
        require(isJpeg(bytes)) { "El archivo de insignia no es un JPEG válido." }

        val expectedHash = manifest.expectedSha256(code)
            ?: error("El manifiesto firmado no incluye el código $code.")
        val actualHash = sha256(bytes)
        require(actualHash.equals(expectedHash, ignoreCase = true)) {
            "La integridad de la insignia $code no coincide con el manifiesto."
        }

        check(badgeDirectory.exists() || badgeDirectory.mkdirs()) {
            "No se pudo crear el almacenamiento local de insignias."
        }
        val target = File(badgeDirectory, "$code.jpg")
        val temporary = File(badgeDirectory, ".$code.tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            try {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                check(temporary.renameTo(target)) { "No se pudo guardar la insignia $code." }
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    fun installBundledBadges(manifest: VerifiedBadgeManifest): Set<String> {
        val missing = linkedSetOf<String>()
        for (code in manifest.specialtyCodes()) {
            try {
                val bytes = appContext.assets.open("badges/$code.jpg").use { it.readBytes() }
                installBadge(code, bytes, manifest)
            } catch (_: java.io.IOException) {
                missing += code
            }
        }
        return missing
    }

    private fun isJpeg(bytes: ByteArray): Boolean =
        bytes.size >= MIN_JPEG_BYTES &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() &&
            bytes[bytes.lastIndex - 1] == 0xFF.toByte() && bytes.last() == 0xD9.toByte()

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        val CODE_PATTERN = Regex("[A-Z]{2}[0-9]{3}")
        const val MIN_JPEG_BYTES = 4
        const val MAX_BADGE_BYTES = 2 * 1024 * 1024
    }
}
