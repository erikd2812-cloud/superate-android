package com.superate.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.content.ContentResolver
import java.io.ByteArrayOutputStream

/**
 * Decodes large gallery images with sampling before allocating the full bitmap,
 * then scales to the server's 1200px profile-photo limit and encodes JPEG.
 */
internal fun readProfilePhotoBytes(contentResolver: ContentResolver, uri: Uri): ByteArray {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        ?: throw IllegalStateException("No se pudo leer la imagen seleccionada.")

    val sourceWidth = bounds.outWidth
    val sourceHeight = bounds.outHeight
    if (sourceWidth <= 0 || sourceHeight <= 0) {
        throw IllegalStateException("El archivo seleccionado no es una imagen válida.")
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
    val decoded = contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, options)
    } ?: throw IllegalStateException("No se pudo procesar la imagen seleccionada.")

    var scaled: Bitmap? = null
    try {
        val ratio = minOf(1f, 1200f / maxOf(decoded.width, decoded.height))
        val outputBitmap = if (ratio < 1f) {
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).toInt().coerceAtLeast(1),
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true
            ).also { if (it !== decoded) scaled = it }
        } else {
            decoded
        }

        return ByteArrayOutputStream().use { output ->
            if (!outputBitmap.compress(Bitmap.CompressFormat.JPEG, 86, output)) {
                throw IllegalStateException("No se pudo procesar la imagen.")
            }
            output.toByteArray()
        }
    } finally {
        scaled?.recycle()
        decoded.recycle()
    }
}
