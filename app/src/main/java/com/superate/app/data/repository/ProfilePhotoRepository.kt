package com.superate.app.data.repository

import android.content.Context
import com.superate.app.core.security.ProfilePhotoCipher
import com.superate.app.data.remote.ProfilePhotoAccessDeniedException
import com.superate.app.data.remote.ProfilePhotoNetworkException
import com.superate.app.data.remote.ProfilePhotoRemoteDataSource
import com.superate.app.data.remote.ProfilePhotoRemoteDataSource.ProfilePhotoUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets

/** Encrypted local photo cache backed by the private, shared Supabase profile-photo service. */
class ProfilePhotoRepository(
    context: Context,
    private val remote: ProfilePhotoRemoteDataSource
) {
    private val appContext = context.applicationContext
    private val cipher = ProfilePhotoCipher()
    private val photoDirectory = File(appContext.filesDir, "profile_photos")

    suspend fun loadPhoto(userId: String): ByteArray? = withContext(Dispatchers.IO) {
        val localFile = photoFile(userId)
        val keyFile = keyFile(userId)
        val cachedKey = readEncryptedText(keyFile)

        try {
            var downloaded = remote.downloadWithKey(userId, cachedKey)
            if (downloaded?.notModified == true) {
                readCachedPhoto(localFile)?.let { return@withContext it }
                downloaded = remote.downloadWithKey(userId)
            }
            if (downloaded == null) {
                localFile.delete()
                keyFile.delete()
                return@withContext null
            }

            if (cachedKey == downloaded.photoKey && localFile.isFile) {
                runCatching { cipher.decrypt(localFile.readBytes()) }.getOrNull()?.let {
                    return@withContext it
                }
            }

            photoDirectory.mkdirs()
            writeEncryptedAtomically(localFile, downloaded.bytes)
            writeEncryptedAtomically(keyFile, downloaded.photoKey.toByteArray(StandardCharsets.UTF_8))
            downloaded.bytes
        } catch (denied: ProfilePhotoAccessDeniedException) {
            localFile.delete()
            keyFile.delete()
            throw denied
        } catch (network: ProfilePhotoNetworkException) {
            readCachedPhoto(localFile)
        }
    }

    /** Compatibility overload for the session snapshot; the server remains the source of truth. */
    suspend fun loadPhoto(userId: String, remoteKey: String?): ByteArray? = loadPhoto(userId)

    suspend fun updatePhoto(userId: String, bytes: ByteArray, mimeType: String): ProfilePhotoUpdate =
        withContext(Dispatchers.IO) {
            require(bytes.isNotEmpty() && bytes.size <= MAX_PHOTO_BYTES) {
                "La fotografía debe pesar como máximo 5 MB."
            }
            require(mimeType in ALLOWED_MIME_TYPES) { "Usa una imagen JPG, PNG o WebP." }
            val update = remote.upload(userId, bytes, mimeType)
            val key = update.photoKey ?: throw IllegalStateException("El servidor no confirmó la fotografía.")
            photoDirectory.mkdirs()
            writeEncryptedAtomically(photoFile(userId), bytes)
            writeEncryptedAtomically(keyFile(userId), key.toByteArray(StandardCharsets.UTF_8))
            update
        }

    suspend fun removePhoto(userId: String): ProfilePhotoUpdate = withContext(Dispatchers.IO) {
        val update = remote.delete(userId)
        photoFile(userId).delete()
        keyFile(userId).delete()
        update
    }

    suspend fun clearPhotoCache(userId: String) = withContext(Dispatchers.IO) {
        photoFile(userId).delete()
        keyFile(userId).delete()
    }

    private fun photoFile(userId: String) = File(photoDirectory, "$userId.photo.enc")
    private fun keyFile(userId: String) = File(photoDirectory, "$userId.key.enc")

    private fun readCachedPhoto(file: File): ByteArray? =
        if (file.isFile) runCatching { cipher.decrypt(file.readBytes()) }.getOrNull() else null

    private fun readEncryptedText(file: File): String? =
        if (file.isFile) runCatching { String(cipher.decrypt(file.readBytes()), StandardCharsets.UTF_8) }.getOrNull() else null

    private fun writeEncryptedAtomically(destination: File, plainBytes: ByteArray) {
        val temporary = File(destination.parentFile, destination.name + ".tmp")
        temporary.writeBytes(cipher.encrypt(plainBytes))
        if (destination.exists() && !destination.delete()) {
            temporary.delete()
            error("No se pudo sustituir la caché cifrada de la fotografía.")
        }
        if (!temporary.renameTo(destination)) {
            temporary.delete()
            error("No se pudo guardar la caché cifrada de la fotografía.")
        }
    }

    private companion object {
        const val MAX_PHOTO_BYTES = 5 * 1024 * 1024
        val ALLOWED_MIME_TYPES = setOf("image/jpeg", "image/png", "image/webp")
    }
}
