package com.superate.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.ContentResolver
import java.io.ByteArrayOutputStream
import com.superate.app.data.remote.SupabaseWebContract

/**
 * Reads a selected document once, decodes it with sampling, and normalizes it
 * to a JPEG no larger than 1200px on its longest side for profile-photo upload.
 */
internal fun readProfilePhotoBytes(contentResolver: ContentResolver, uri: android.net.Uri): ByteArray {
    val sourceBytes = contentResolver.openInputStream(uri)?.use { input ->
        input.readBytes()
    } ?: throw IllegalStateException("No se pudo abrir la imagen seleccionada. Elige otra imagen.")

    if (sourceBytes.isEmpty()) {
        throw IllegalStateException("El archivo seleccionado está vacío.")
    }
    if (sourceBytes.size > 30 * 1024 * 1024) {
        throw IllegalStateException("La imagen original supera 30 MB. Elige una imagen más pequeña.")
    }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, bounds)
    val sourceWidth = bounds.outWidth
    val sourceHeight = bounds.outHeight
    if (sourceWidth <= 0 || sourceHeight <= 0) {
        throw IllegalStateException("Android no pudo decodificar este archivo como imagen. Prueba con JPG o PNG.")
    }

    val maxDecodedSide = 2400
    var sampleSize = 1
    val longestSide = maxOf(sourceWidth, sourceHeight)
    while (longestSide / sampleSize > maxDecodedSide && sampleSize <= (1 shl 29)) {
        sampleSize *= 2
    }

    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, options)
        ?: throw IllegalStateException("No se pudo procesar la imagen seleccionada. Prueba con JPG o PNG.")

    var scaled: Bitmap? = null
    return try {
        val ratio = minOf(1f, 1200f / maxOf(decoded.width, decoded.height))
        val outputBitmap = if (ratio < 1f) {
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).toInt().coerceAtLeast(1),
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true
            ).also { if (it !== decoded) scaled = it }
        } else decoded

        fun encodeJpeg(quality: Int): ByteArray =
            ByteArrayOutputStream().use { output ->
                if (!outputBitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)) {
                    throw IllegalStateException("No se pudo convertir la imagen a JPEG.")
                }
                output.toByteArray()
            }

        val normalized = encodeJpeg(86).let { first ->
            if (first.size <= SupabaseWebContract.Storage.PROFILE_PHOTO_MAX_BYTES) first else encodeJpeg(70)
        }
        if (normalized.size > SupabaseWebContract.Storage.PROFILE_PHOTO_MAX_BYTES) {
            throw IllegalStateException("La imagen no pudo reducirse a menos de 3 MiB. Elige otra fotografía.")
        }
        normalized
    } finally {
        scaled?.recycle()
        decoded.recycle()
    }
}
