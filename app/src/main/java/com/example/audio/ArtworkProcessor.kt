package com.example.audio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import java.io.ByteArrayOutputStream
import kotlin.math.min

object ArtworkProcessor {

    data class ArtworkDimensions(val width: Int, val height: Int)

    fun inspectDimensions(bytes: ByteArray?): ArtworkDimensions? {
        if (bytes == null || bytes.isEmpty()) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        return ArtworkDimensions(opts.outWidth, opts.outHeight)
    }

    /**
     * Loads an image from a Uri (e.g. Photo Picker) and converts it to a square,
     * baseline (non-progressive) JPEG at [targetPx] x [targetPx] optimized for iPod displays.
     */
    fun processFromUri(context: Context, uri: Uri, targetPx: Int = 800): ByteArray? {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return null
        return processBytes(rawBytes, targetPx)
    }

    /**
     * Decodes [rawBytes], center-crops to a 1:1 square if rectangular, scales to [targetPx],
     * and encodes as a baseline JPEG (93% quality) compatible with iPod Classic, Nano, and Touch.
     */
    fun processBytes(rawBytes: ByteArray, targetPx: Int = 800): ByteArray? {
        if (rawBytes.isEmpty()) return null
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        val minDim = min(boundsOpts.outWidth, boundsOpts.outHeight)
        var inSampleSize = 1
        while ((minDim / inSampleSize) > targetPx * 2) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
            ?: return null

        val squareSize = min(decoded.width, decoded.height)
        val finalSize = min(targetPx, squareSize).coerceAtLeast(300)
        val left = (decoded.width - squareSize) / 2
        val top = (decoded.height - squareSize) / 2

        val outputBitmap = Bitmap.createBitmap(finalSize, finalSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outputBitmap)
        val srcRect = Rect(left, top, left + squareSize, top + squareSize)
        val dstRect = Rect(0, 0, finalSize, finalSize)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(decoded, srcRect, dstRect, paint)

        if (decoded != outputBitmap) {
            decoded.recycle()
        }

        val outStream = ByteArrayOutputStream()
        outputBitmap.compress(Bitmap.CompressFormat.JPEG, 93, outStream)
        outputBitmap.recycle()
        return outStream.toByteArray()
    }
}
