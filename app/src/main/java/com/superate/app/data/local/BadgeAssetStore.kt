package com.superate.app.data.local

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import com.superate.app.domain.catalog.BadgeCache
import com.superate.app.domain.catalog.BadgeManifestEntry
import com.superate.app.domain.catalog.VerifiedBadgeManifest
import java.util.Base64

/** Persistent private cache. Updates are staged and swapped as a complete verified directory. */
class BadgeAssetStore(context: Context) : BadgeCache {
    private val appContext = context.applicationContext
    private val badgeDirectory = File(appContext.filesDir, "specialty-badges")
    private val stagingDirectory = File(appContext.filesDir, "specialty-badges.staging")
    private val backupDirectory = File(appContext.filesDir, "specialty-badges.previous")

    init {
        recoverInterruptedSwap()
    }

    @Synchronized
    fun readBadge(code: String): ByteArray? {
        if (!CODE_PATTERN.matches(code)) return null
        val file = File(badgeDirectory, "$code.jpg")
        if (!file.isFile || file.length() !in MIN_JPEG_BYTES.toLong()..MAX_BADGE_BYTES.toLong()) return null
        return file.readBytes().takeIf(::isJpeg)
    }

    @Synchronized
    override fun containsValidBadge(code: String, manifest: VerifiedBadgeManifest): Boolean {
        if (!CODE_PATTERN.matches(code)) return false
        val expected = manifest.expectedSha256(code) ?: return false
        val bytes = readBadge(code) ?: return false
        return sha256(bytes).equals(expected, ignoreCase = true)
    }

    @Synchronized
    override fun installBadgesAtomically(
        badges: Map<String, ByteArray>,
        manifest: VerifiedBadgeManifest
    ) {
        if (badges.isEmpty()) return
        require(badges.keys.all(manifest.specialtyCodes()::contains)) {
            "El lote contiene insignias que no están en el manifiesto."
        }
        deleteRecursively(stagingDirectory)
        check(stagingDirectory.mkdirs()) { "No se pudo crear el área temporal de insignias." }

        try {
            for (code in manifest.specialtyCodes().sorted()) {
                require(CODE_PATTERN.matches(code)) { "Código de insignia inválido." }
                val bytes = badges[code] ?: readBadge(code)
                    ?: error("No existe una copia válida de la insignia $code.")
                validateBytes(code, bytes, manifest)
                writeSynced(File(stagingDirectory, "$code.jpg"), bytes)
            }

            deleteRecursively(backupDirectory)
            if (badgeDirectory.exists()) {
                check(badgeDirectory.renameTo(backupDirectory)) {
                    "No se pudo conservar la versión anterior de las insignias."
                }
            }
            if (!stagingDirectory.renameTo(badgeDirectory)) {
                if (backupDirectory.exists()) backupDirectory.renameTo(badgeDirectory)
                error("No se pudo activar el conjunto nuevo de insignias.")
            }
            deleteRecursively(backupDirectory)
        } catch (error: Exception) {
            if (!badgeDirectory.exists() && backupDirectory.exists()) {
                backupDirectory.renameTo(badgeDirectory)
            }
            throw error
        } finally {
            deleteRecursively(stagingDirectory)
        }
    }

    /** Installs all 519 packaged JPEGs from the APK's base64 bundles for first-launch offline use. */
    @Synchronized
    fun installBundledBadgeBundles(catalogVersion: Long, expectedCodes: Set<String>) {
        val bundleFiles = appContext.assets.list("badge-bundles")
            ?.filter { it.endsWith(".json") }
            ?.sorted()
            ?: emptyList()
        require(bundleFiles.isNotEmpty()) { "La APK no contiene paquetes iniciales de insignias." }

        val imageBytes = linkedMapOf<String, ByteArray>()
        val entries = mutableListOf<BadgeManifestEntry>()
        for (bundleFile in bundleFiles) {
            val root = appContext.assets.open("badge-bundles/$bundleFile").bufferedReader(Charsets.UTF_8).use {
                org.json.JSONObject(it.readText())
            }
            val images = root.getJSONArray("images")
            for (index in 0 until images.length()) {
                val image = images.getJSONObject(index)
                val code = image.getString("code")
                val hash = image.getString("sha256").lowercase()
                require(CODE_PATTERN.matches(code)) { "Código de insignia inválido en $bundleFile." }
                require(hash.matches(Regex("[a-f0-9]{64}"))) { "Hash inválido para $code." }
                require(!imageBytes.containsKey(code)) { "La insignia $code está duplicada en los paquetes." }
                val bytes = Base64.getDecoder().decode(image.getString("base64"))
                require(bytes.size in MIN_JPEG_BYTES..MAX_BADGE_BYTES && isJpeg(bytes)) {
                    "La insignia $code no es un JPEG válido."
                }
                require(sha256(bytes).equals(hash, ignoreCase = true)) {
                    "La integridad de la insignia empaquetada $code no coincide."
                }
                imageBytes[code] = bytes
                entries += BadgeManifestEntry(code, hash)
            }
        }

        require(imageBytes.keys == expectedCodes) {
            "Los paquetes iniciales no coinciden con el catálogo: faltan ${(expectedCodes - imageBytes.keys).size} y sobran ${(imageBytes.keys - expectedCodes).size}."
        }
        val bundledManifest = VerifiedBadgeManifest(catalogVersion, entries)
        val missing = imageBytes.filter { (code, _) -> !containsValidBadge(code, bundledManifest) }
        if (missing.isNotEmpty()) installBadgesAtomically(missing, bundledManifest)
    }

    /** Copies packaged images into the private cache only after validating every hash. */
    @Synchronized
    fun installBundledBadges(manifest: VerifiedBadgeManifest): Set<String> {
        val bundled = linkedMapOf<String, ByteArray>()
        val missing = linkedSetOf<String>()
        for (code in manifest.specialtyCodes()) {
            try {
                bundled[code] = appContext.assets.open("badges/$code.jpg").use { it.readBytes() }
            } catch (_: java.io.IOException) {
                missing += code
            }
        }
        if (missing.isEmpty()) installBadgesAtomically(bundled, manifest)
        return missing
    }

    private fun validateBytes(code: String, bytes: ByteArray, manifest: VerifiedBadgeManifest) {
        require(bytes.size in MIN_JPEG_BYTES..MAX_BADGE_BYTES) { "Tamaño de insignia no permitido." }
        require(isJpeg(bytes)) { "El archivo de insignia $code no es un JPEG válido." }
        val expectedHash = manifest.expectedSha256(code)
            ?: error("El manifiesto firmado no incluye el código $code.")
        require(sha256(bytes).equals(expectedHash, ignoreCase = true)) {
            "La integridad de la insignia $code no coincide con el manifiesto."
        }
    }

    private fun recoverInterruptedSwap() {
        if (!badgeDirectory.exists() && backupDirectory.exists()) {
            backupDirectory.renameTo(badgeDirectory)
        }
        if (badgeDirectory.exists()) deleteRecursively(backupDirectory)
        deleteRecursively(stagingDirectory)
    }

    private fun writeSynced(file: File, bytes: ByteArray) {
        FileOutputStream(file).use { output ->
            output.write(bytes)
            output.flush()
            output.fd.sync()
        }
    }

    private fun deleteRecursively(file: File) {
        if (file.exists()) file.walkBottomUp().forEach { it.delete() }
    }

    private fun isJpeg(bytes: ByteArray): Boolean =
        bytes.size >= MIN_JPEG_BYTES && bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() &&
            bytes[bytes.lastIndex - 1] == 0xFF.toByte() && bytes.last() == 0xD9.toByte()

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private companion object {
        val CODE_PATTERN = Regex("[A-Z]{2}[0-9]{3}")
        const val MIN_JPEG_BYTES = 4
        const val MAX_BADGE_BYTES = 2 * 1024 * 1024
    }
}
