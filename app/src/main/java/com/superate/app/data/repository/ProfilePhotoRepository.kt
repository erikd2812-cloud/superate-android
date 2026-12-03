package com.superate.app.data.repository

import android.content.Context
import com.superate.app.core.security.ProfilePhotoCipher
import com.superate.app.data.local.dao.AccountDao
import com.superate.app.data.remote.ProfilePhotoRemoteDataSource
import com.superate.app.data.remote.ProfilePhotoRemoteDataSource.ProfilePhotoUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Encrypted local photo cache backed by the private profile-photo Edge Function. */
class ProfilePhotoRepository(
    context: Context,
    private val accountDao: AccountDao,
    private val remote: ProfilePhotoRemoteDataSource
) {
    private val appContext = context.applicationContext
    private val cipher = ProfilePhotoCipher()
    private val photoDirectory = File(appContext.filesDir, "profile_photos")

    suspend fun loadPhoto(userId: String, remoteKey: String?): ByteArray? = withContext(Dispatchers.IO) {
        val account = accountDao.findById(userId) ?: return@withContext null
        val localFile = File(photoDirectory, "$userId.enc")

        if (remoteKey.isNullOrBlank()) {
            localFile.delete()
            accountDao.upsert(
                account.copy(
                    profilePhotoLocalPath = null,
                    profilePhotoRemoteKey = null,
                    updatedAtEpochMillis = System.currentTimeMillis()
                )
            )
            return@withContext null
        }

        if (account.profilePhotoRemoteKey == remoteKey && localFile.isFile) {
            runCatching { cipher.decrypt(localFile.readBytes()) }.getOrNull()?.let {
                return@withContext it
            }
        }

        val downloaded = remote.download(userId)
        if (downloaded.isEmpty()) {
            localFile.delete()
            accountDao.upsert(account.copy(profilePhotoLocalPath = null, profilePhotoRemoteKey = null))
            return@withContext null
        }

        photoDirectory.mkdirs()
        writeEncryptedAtomically(localFile, downloaded)
        accountDao.upsert(
            account.copy(
                profilePhotoLocalPath = localFile.absolutePath,
                profilePhotoRemoteKey = remoteKey,
                updatedAtEpochMillis = System.currentTimeMillis()
            )
        )
        downloaded
    }

    suspend fun updatePhoto(userId: String, bytes: ByteArray, mimeType: String): ProfilePhotoUpdate =
        withContext(Dispatchers.IO) {
            require(bytes.isNotEmpty() && bytes.size <= MAX_PHOTO_BYTES) {
                "La fotografía debe pesar como máximo 5 MB."
            }
            require(mimeType in ALLOWED_MIME_TYPES) { "Usa una imagen JPG, PNG o WebP." }
            val account = accountDao.findById(userId)
                ?: throw IllegalStateException("No se encontró la cuenta local para guardar la fotografía.")
            val update = remote.upload(userId, bytes, mimeType)
            val key = update.photoKey
                ?: throw IllegalStateException("El servidor no confirmó la fotografía.")
            photoDirectory.mkdirs()
            val localFile = File(photoDirectory, "$userId.enc")
            writeEncryptedAtomically(localFile, bytes)
            accountDao.upsert(
                account.copy(
                    profilePhotoLocalPath = localFile.absolutePath,
                    profilePhotoRemoteKey = key,
                    updatedAtEpochMillis = System.currentTimeMillis()
                )
            )
            update
        }

    suspend fun removePhoto(userId: String): ProfilePhotoUpdate = withContext(Dispatchers.IO) {
        val account = accountDao.findById(userId)
            ?: throw IllegalStateException("No se encontró la cuenta local.")
        val update = remote.delete(userId)
        File(photoDirectory, "$userId.enc").delete()
        accountDao.upsert(
            account.copy(
                profilePhotoLocalPath = null,
                profilePhotoRemoteKey = null,
                updatedAtEpochMillis = System.currentTimeMillis()
            )
        )
        update
    }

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
