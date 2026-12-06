package com.superate.app.data.local

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import com.superate.app.domain.catalog.BadgeCache
import com.superate.app.domain.catalog.BadgeManifestEntry
import com.superate.app.domain.catalog.VerifiedBadgeManifest
import java.util.Base64

/**
 * Persistent private cache partitioned by catalog version.
 *
 * A new badge set is fully staged and activated under its own version directory before
 * Room switches catalog rows to that version. Old catalog rows therefore continue to
 * resolve against their matching badge directory if the process stops between the two
 * stores; an unreferenced new directory is harmless and can be reused on the next sync.
 */
class BadgeAssetStore(context: Context) : BadgeCache {
    private val appContext = context.applicationContext
    private val badgeRootDirectory = File(appContext.filesDir, "specialty-badges")

    init {
        recoverInterruptedSwaps()
    }

    @Synchronized
    fun readBadge(code: String, catalogVersion: Long): ByteArray? {
        if (!CODE_PATTERN.matches(code) || catalogVersion <= 0L) return null
        val versionedFile = File(versionDirectory(catalogVersion), "$code.jpg")
        val file = versionedFile
        if (!file.isFile || file.length() !in MIN_JPEG_BYTES.toLong()..MAX_BADGE_BYTES.toLong()) return null
        return file.readBytes().takeIf(::isJpeg)
    }

    /** Compatibility helper for callers that do not yet have a catalog row/version. */
    @Synchronized
    fun readBadge(code: String): ByteArray? {
        val newest = listVersionDirectories().maxByOrNull { it.name.removePrefix("v").toLongOrNull() ?: 0L }
            ?: return null
        return readBadge(code, newest.name.removePrefix("v").toLongOrNull() ?: return null)
    }

    @Synchronized
    override fun containsValidBadge(code: String, manifest: VerifiedBadgeManifest): Boolean {
        if (!CODE_PATTERN.matches(code)) return false
        val expected = manifest.expectedSha256(code) ?: return false
        return findValidBadgeBytes(code, expected) != null
    }

    @Synchronized
    override fun installBadgesAtomically(
        badges: Map<String, ByteArray>,
        manifest: VerifiedBadgeManifest
    ) {
        require(badges.keys.all(manifest.specialtyCodes()::contains)) {
            "El lote contiene insignias que no están en el manifiesto."
        }
        val targetDirectory = versionDirectory(manifest.catalogVersion)
        if (manifest.specialtyCodes().all { code ->
                isValidFile(File(targetDirectory, "$code.jpg"), manifest.expectedSha256(code)!!)
            }) return

        val stagingDirectory = stagingDirectory(manifest.catalogVersion)
        val backupDirectory = backupDirectory(manifest.catalogVersion)
        deleteRecursively(stagingDirectory)
        check(stagingDirectory.mkdirs()) { "No se pudo crear el área temporal de insignias." }

        try {
            for (code in manifest.specialtyCodes().sorted()) {
                require(CODE_PATTERN.matches(code)) { "Código de insignia inválido." }
                val expectedHash = manifest.expectedSha256(code)
                    ?: error("El manifiesto firmado no incluye el código $code.")
                val bytes = badges[code] ?: findValidBadgeBytes(code, expectedHash)
                    ?: error("No existe una copia válida de la insignia $code.")
                validateBytes(code, bytes, manifest)
                writeSynced(File(stagingDirectory, "$code.jpg"), bytes)
            }

            deleteRecursively(backupDirectory)
            if (targetDirectory.exists()) {
                check(targetDirectory.renameTo(backupDirectory)) {
                    "No se pudo conservar la versión anterior de las insignias."
                }
            }
            if (!stagingDirectory.renameTo(targetDirectory)) {
                if (backupDirectory.exists()) backupDirectory.renameTo(targetDirectory)
                error("No se pudo activar el conjunto de insignias de esta versión.")
            }
            deleteRecursively(backupDirectory)
        } catch (error: Exception) {
            if (!targetDirectory.exists() && backupDirectory.exists()) {
                backupDirectory.renameTo(targetDirectory)
            }
            throw error
        } finally {
            deleteRecursively(stagingDirectory)
        }
    }

    @Synchronized
    fun installBundledBadges(catalogVersion: Long, expectedCodes: Set<String>): Int {
        installBundledBadgeBundles(catalogVersion, expectedCodes)
        return expectedCodes.size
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
        installBadgesAtomically(imageBytes, VerifiedBadgeManifest(catalogVersion, entries))
    }

    /** Copies packaged images into the private versioned cache only after validating every hash. */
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

    private fun findValidBadgeBytes(code: String, expectedHash: String): ByteArray? {
        val directories = listVersionDirectories().sortedByDescending {
            it.name.removePrefix("v").toLongOrNull() ?: 0L
        }
        for (directory in directories) {
            val file = File(directory, "$code.jpg")
            if (!file.isFile || file.length() !in MIN_JPEG_BYTES.toLong()..MAX_BADGE_BYTES.toLong()) continue
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: continue
            if (isJpeg(bytes) && sha256(bytes).equals(expectedHash, ignoreCase = true)) return bytes
        }
        // Migrate forward from the pre-versioned flat cache only when its bytes match
        // the currently verified manifest hash.
        val legacyFile = File(badgeRootDirectory, "$code.jpg")
        if (legacyFile.isFile && legacyFile.length() in MIN_JPEG_BYTES.toLong()..MAX_BADGE_BYTES.toLong()) {
            val legacyBytes = runCatching { legacyFile.readBytes() }.getOrNull()
            if (legacyBytes != null && isJpeg(legacyBytes) &&
                sha256(legacyBytes).equals(expectedHash, ignoreCase = true)
            ) return legacyBytes
        }
        return null
    }

    private fun isValidFile(file: File, expectedHash: String): Boolean {
        if (!file.isFile || file.length() !in MIN_JPEG_BYTES.toLong()..MAX_BADGE_BYTES.toLong()) return false
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return false
        return isJpeg(bytes) && sha256(bytes).equals(expectedHash, ignoreCase = true)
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

    private fun recoverInterruptedSwaps() {
        if (!badgeRootDirectory.exists()) return
        badgeRootDirectory.listFiles()?.forEach { file ->
            when {
                file.isDirectory && file.name.startsWith(".staging-v") ->
                    deleteRecursively(file)
                file.isDirectory && file.name.startsWith(".previous-v") -> {
                    val version = file.name.removePrefix(".previous-v").toLongOrNull()
                    val target = version?.let(::versionDirectory)
                    if (target != null && !target.exists()) file.renameTo(target)
                    else deleteRecursively(file)
                }
            }
        }
    }

    private fun listVersionDirectories(): List<File> =
        badgeRootDirectory.listFiles()
            ?.filter { it.isDirectory && VERSION_PATTERN.matches(it.name) }
            .orEmpty()

    private fun versionDirectory(version: Long): File {
        check(badgeRootDirectory.exists() || badgeRootDirectory.mkdirs()) {
            "No se pudo crear el almacenamiento privado de insignias."
        }
        return File(badgeRootDirectory, "v$version")
    }

    private fun stagingDirectory(version: Long) = File(badgeRootDirectory, ".staging-v$version")
    private fun backupDirectory(version: Long) = File(badgeRootDirectory, ".previous-v$version")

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
        val VERSION_PATTERN = Regex("v[0-9]+")
        const val MIN_JPEG_BYTES = 4
        const val MAX_BADGE_BYTES = 2 * 1024 * 1024
    }
}
