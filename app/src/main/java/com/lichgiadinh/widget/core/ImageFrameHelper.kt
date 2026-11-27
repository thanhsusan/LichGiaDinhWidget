package com.lichgiadinh.widget.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

object ImageFrameHelper {

    private const val DIR_SLIDESHOW = "slideshow"
    private const val DIR_FEATURED = "featured"
    private const val FEATURED_FILENAME = "qr_default.png"

    fun getSlideshowDir(context: Context): File =
        File(context.filesDir, DIR_SLIDESHOW).apply { mkdirs() }

    fun getFeaturedFile(context: Context): File =
        File(File(context.filesDir, DIR_FEATURED).apply { mkdirs() }, FEATURED_FILENAME)

    fun listSlideshowPhotos(context: Context): List<File> {
        return getSlideshowDir(context)
            .listFiles { f -> f.isFile && (f.name.endsWith(".jpg", true) || f.name.endsWith(".png", true)) }
            ?.sortedBy { it.name }
            ?: emptyList()
    }

    fun hasFeaturedPhoto(context: Context): Boolean {
        val f = getFeaturedFile(context)
        return f.exists() && f.length() > 0
    }

    fun addSlideshowPhoto(context: Context, uri: Uri): File? {
        val bitmap = decodeAndOrient(context, uri, maxDimension = 720) ?: return null
        val cropped = centerCropSquare(bitmap, 720)
        if (cropped !== bitmap) bitmap.recycle()
        val outFile = File(getSlideshowDir(context), "slide_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
        FileOutputStream(outFile).use { fos ->
            cropped.compress(Bitmap.CompressFormat.JPEG, 88, fos)
        }
        cropped.recycle()
        return outFile
    }

    fun saveFeaturedPhoto(context: Context, uri: Uri): File? {
        // Preserve entire image without cropping so QR codes remain 100% scannable
        val bitmap = decodeAndOrient(context, uri, maxDimension = 1200) ?: return null
        val outFile = getFeaturedFile(context)
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        bitmap.recycle()
        return outFile
    }

    fun deleteSlideshowPhoto(file: File) {
        if (file.exists()) file.delete()
    }

    fun clearFeaturedPhoto(context: Context) {
        val f = getFeaturedFile(context)
        if (f.exists()) f.delete()
    }

    fun renderWidgetSquareBitmap(
        file: File?,
        isQrMode: Boolean,
        sizePx: Int = 360,
        cornerRadiusPx: Float = 54f
    ): Bitmap {
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())

        val source = if (file != null && file.exists()) {
            BitmapFactory.decodeFile(file.absolutePath)
        } else {
            null
        }

        if (source == null) {
            drawPlaceholder(canvas, rect, cornerRadiusPx, isQrMode)
            return output
        }

        if (isQrMode) {
            // Crisp white rounded card + fitCenter with safe padding so QR corners are never clipped
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, bgPaint)

            val pad = sizePx * 0.055f
            val avail = sizePx - 2 * pad
            val scale = min(avail / source.width, avail / source.height)
            val drawW = source.width * scale
            val drawH = source.height * scale
            val left = (sizePx - drawW) / 2f
            val top = (sizePx - drawH) / 2f
            val dst = RectF(left, top, left + drawW, top + drawH)
            val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(source, null, dst, imgPaint)
            source.recycle()

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f
                color = Color.argb(140, 255, 167, 59)
            }
            canvas.drawRoundRect(
                RectF(1.5f, 1.5f, sizePx - 1.5f, sizePx - 1.5f),
                cornerRadiusPx,
                cornerRadiusPx,
                borderPaint
            )
        } else {
            val cropped = centerCropSquare(source, sizePx)
            if (cropped !== source) source.recycle()

            val shader = BitmapShader(cropped, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                this.shader = shader
            }
            canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, paint)
            cropped.recycle()

            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                color = Color.argb(110, 255, 255, 255)
            }
            canvas.drawRoundRect(
                RectF(1.25f, 1.25f, sizePx - 1.25f, sizePx - 1.25f),
                cornerRadiusPx,
                cornerRadiusPx,
                strokePaint
            )
        }

        return output
    }

    private fun drawPlaceholder(canvas: Canvas, rect: RectF, radius: Float, isQrMode: Boolean) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 255, 255, 255)
        }
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.argb(120, 255, 255, 255)
        }
        canvas.drawRoundRect(
            RectF(1.5f, 1.5f, rect.right - 1.5f, rect.bottom - 1.5f),
            radius,
            radius,
            borderPaint
        )

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = rect.width() * 0.13f
            isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 255, 255, 255)
            textAlign = Paint.Align.CENTER
            textSize = rect.width() * 0.085f
        }
        val cx = rect.centerX()
        val cy = rect.centerY()
        canvas.drawText(if (isQrMode) "QR" else "ẢNH", cx, cy - 4f, textPaint)
        canvas.drawText("Bấm để chọn", cx, cy + rect.width() * 0.14f, subPaint)
    }

    private fun decodeAndOrient(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

            var sampleSize = 1
            while (max(boundsOpts.outWidth / sampleSize, boundsOpts.outHeight / sampleSize) > maxDimension * 2) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null

            val rotation = readExifRotation(context, uri)
            val rotated = if (rotation != 0) {
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                val r = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                if (r !== decoded) decoded.recycle()
                r
            } else {
                decoded
            }

            val maxSide = max(rotated.width, rotated.height)
            if (maxSide > maxDimension) {
                val scale = maxDimension.toFloat() / maxSide
                val scaled = Bitmap.createScaledBitmap(
                    rotated,
                    (rotated.width * scale).toInt().coerceAtLeast(1),
                    (rotated.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                if (scaled !== rotated) rotated.recycle()
                scaled
            } else {
                rotated
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readExifRotation(context: Context, uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        } catch (_: Exception) {
            0
        }
    }

    private fun centerCropSquare(src: Bitmap, targetSize: Int): Bitmap {
        val side = min(src.width, src.height)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        val square = if (src.width == src.height) src else Bitmap.createBitmap(src, x, y, side, side)
        if (square.width == targetSize) return square
        val scaled = Bitmap.createScaledBitmap(square, targetSize, targetSize, true)
        if (square !== src && scaled !== square) square.recycle()
        return scaled
    }
}
