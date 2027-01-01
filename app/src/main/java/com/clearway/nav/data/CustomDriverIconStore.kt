package com.clearway.nav.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

/**
 * Safely imports a gallery image into a crisp circular 192×192 PNG badge stored in app-private files
 * for use as the custom MapLibre driver icon.
 */
object CustomDriverIconStore {
    private const val ICON_FILE_NAME = "custom_driver_icon.png"
    private const val TARGET_SIZE_PX = 192

    fun importFromUri(context: Context, sourceUri: Uri): String? = runCatching {
        val resolver = context.applicationContext.contentResolver

        // Pass 1: probe dimensions without allocating full bitmap.
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(sourceUri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        while ((rawW / sampleSize) > TARGET_SIZE_PX * 4 && (rawH / sampleSize) > TARGET_SIZE_PX * 4) {
            sampleSize *= 2
        }

        // Pass 2: decode downsampled bitmap.
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = resolver.openInputStream(sourceUri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val output = renderCircularBadge(decoded)
        if (decoded !== output) decoded.recycle()

        val targetFile = File(context.applicationContext.filesDir, ICON_FILE_NAME)
        FileOutputStream(targetFile).use { out ->
            output.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        output.recycle()
        targetFile.absolutePath
    }.getOrNull()

    fun clearCustomIcon(context: Context) {
        runCatching {
            val targetFile = File(context.applicationContext.filesDir, ICON_FILE_NAME)
            if (targetFile.exists()) targetFile.delete()
        }
    }

    private fun renderCircularBadge(source: Bitmap): Bitmap {
        val side = min(source.width, source.height)
        val xOffset = (source.width - side) / 2
        val yOffset = (source.height - side) / 2
        val square = Bitmap.createBitmap(source, xOffset, yOffset, side, side)
        val scaled = if (side != TARGET_SIZE_PX) {
            Bitmap.createScaledBitmap(square, TARGET_SIZE_PX, TARGET_SIZE_PX, true).also {
                if (square !== source) square.recycle()
            }
        } else {
            square
        }

        val out = Bitmap.createBitmap(TARGET_SIZE_PX, TARGET_SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val center = TARGET_SIZE_PX / 2f
        val rimWidth = 6f
        val innerBorderWidth = 8f
        val photoRadius = center - rimWidth - innerBorderWidth

        // Outer dark rim
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#181A1E")
            style = Paint.Style.FILL
        }
        canvas.drawCircle(center, center, center - 1f, rimPaint)

        // Crisp white ring
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5F7FA")
            style = Paint.Style.FILL
        }
        canvas.drawCircle(center, center, center - rimWidth, ringPaint)

        // Masked circular user photo
        val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(center, center, photoRadius, photoPaint)

        if (scaled !== source) scaled.recycle()
        return out
    }
}
