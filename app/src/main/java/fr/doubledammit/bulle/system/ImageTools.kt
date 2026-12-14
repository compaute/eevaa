package fr.doubledammit.bulle.system

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import kotlin.math.max

/** Préparation des images envoyées à la vision : JPEG ≤ 1280 px dans le cache. */
object ImageTools {
    private const val MAX_SIDE = 1280

    fun scaled(bitmap: Bitmap): Bitmap {
        val side = max(bitmap.width, bitmap.height)
        if (side <= MAX_SIDE) return bitmap
        val f = MAX_SIDE.toFloat() / side
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).toInt(), (bitmap.height * f).toInt(), true)
    }

    fun saveJpeg(context: Context, bitmap: Bitmap, name: String): File {
        val dir = File(context.cacheDir, "images").apply { mkdirs() }
        val file = File(dir, name)
        file.outputStream().use { scaled(bitmap).compress(Bitmap.CompressFormat.JPEG, 85, it) }
        return file
    }

    /** Image choisie dans la galerie → JPEG redimensionné dans le cache. */
    fun fromUri(context: Context, uri: Uri): File? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        return saveJpeg(context, bmp, "image_${System.currentTimeMillis()}.jpg")
    }
}
