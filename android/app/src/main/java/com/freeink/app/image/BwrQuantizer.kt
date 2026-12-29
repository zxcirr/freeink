package com.freeink.app.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import com.freeink.app.BoardType
import kotlin.math.max
import kotlin.math.min

object BwrQuantizer {
    private val bayer4 = arrayOf(
        intArrayOf(0, 8, 2, 10),
        intArrayOf(12, 4, 14, 6),
        intArrayOf(3, 11, 1, 9),
        intArrayOf(15, 7, 13, 5),
    )

    data class QuantizedResult(
        val blackPlane: ByteArray,
        val redPlane: ByteArray,
        val previewBitmap: Bitmap,
    ) {
        val wirePayload: ByteArray
            get() = blackPlane + redPlane
    }

    /**
     * Only map strongly saturated, near-pure red pixels to the red ink plane.
     * The old rule (r > g + 25 && r > b + 25) matched most skin tones and made
     * portraits come out red. Skin/peach/warm-light colours have low saturation
     * and/or a hue in the orange range; true red ink sits near 0° hue with high
     * saturation.
     */
    fun isRed(r: Int, g: Int, b: Int, redThreshold: Int = 110): Boolean {
        val maxChannel = maxOf(r, g, b)
        if (maxChannel < redThreshold || r != maxChannel) return false
        val minChannel = minOf(r, g, b)
        val chroma = r - minChannel
        if (chroma < 55) return false
        val saturation = chroma.toFloat() / r
        if (saturation < 0.60f) return false
        // Keep both green and blue channels well below red so warm skin
        // tones with one slightly higher channel do not slip through.
        if (maxOf(g, b) > r * 0.42f) return false
        // Hue in degrees relative to pure red (r is max): 60 * (g - b) / chroma.
        val hue = 60f * (g - b) / chroma
        return hue >= -14f && hue <= 14f
    }

    fun quantize(
        source: Bitmap,
        threshold: Int = 128,
        redThreshold: Int = 110,
        dither: Boolean = false,
    ): QuantizedResult {
        val bitmap = ensureArgb(source)
        val width = bitmap.width
        val height = bitmap.height
        require(width % 8 == 0) { "图像宽度必须是 8 的倍数" }
        val stride = width / 8
        val black = ByteArray(stride * height) { 0xFF.toByte() }
        val red = ByteArray(stride * height) { 0xFF.toByte() }
        val pixels = IntArray(width * height)
        val previewPixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        for (y in 0 until height) {
            val rowOffset = y * stride
            for (x in 0 until width) {
                val color = pixels[y * width + x]
                val r = Color.red(color)
                val g = Color.green(color)
                val b = Color.blue(color)
                val byteIndex = rowOffset + (x shr 3)
                val bitMask = 1 shl (7 - (x and 7))
                if (isRed(r, g, b, redThreshold)) {
                    red[byteIndex] = (red[byteIndex].toInt() and bitMask.inv()).toByte()
                    previewPixels[y * width + x] = Color.rgb(200, 0, 0)
                    continue
                }

                val isBlack = isBlack(r, g, b, threshold, dither, x, y)
                if (isBlack) {
                    black[byteIndex] =
                        (black[byteIndex].toInt() and bitMask.inv()).toByte()
                    previewPixels[y * width + x] = Color.BLACK
                } else {
                    previewPixels[y * width + x] = Color.WHITE
                }
            }
        }
        return QuantizedResult(
            blackPlane = black,
            redPlane = red,
            previewBitmap = Bitmap.createBitmap(
                previewPixels,
                width,
                height,
                Bitmap.Config.ARGB_8888,
            ),
        )
    }

    /** Quantize any preview width (e.g. ZKC21V 250x122 visible preview) without wire packing. */
    fun quantizePreview(
        source: Bitmap,
        threshold: Int = 128,
        redThreshold: Int = 110,
        dither: Boolean = false,
    ): Bitmap {
        val bitmap = ensureArgb(source)
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        val previewPixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                val color = pixels[index]
                val r = Color.red(color)
                val g = Color.green(color)
                val b = Color.blue(color)
                previewPixels[index] = when {
                    isRed(r, g, b, redThreshold) -> Color.rgb(200, 0, 0)
                    isBlack(r, g, b, threshold, dither, x, y) -> Color.BLACK
                    else -> Color.WHITE
                }
            }
        }
        return Bitmap.createBitmap(previewPixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun ensureArgb(source: Bitmap): Bitmap =
        if (source.config == Bitmap.Config.ARGB_8888) {
            source
        } else {
            source.copy(Bitmap.Config.ARGB_8888, false)
        }

    private fun isBlack(
        r: Int,
        g: Int,
        b: Int,
        threshold: Int,
        dither: Boolean,
        x: Int,
        y: Int,
    ): Boolean {
        val luminance = (r * 299 + g * 587 + b * 114) / 1000
        return if (dither) {
            val bias = (bayer4[y and 3][x and 3] - 7.5f) * 4f
            luminance + bias < threshold
        } else {
            luminance < threshold
        }
    }

    fun prepareForPreview(
        source: Bitmap,
        width: Int,
        height: Int,
        rotate: Int = 0,
        mirrorX: Boolean = false,
        mirrorY: Boolean = false,
        stretch: Boolean = false,
    ): Bitmap = centerCrop(
        transform(source, rotate, mirrorX, mirrorY),
        width,
        height,
        stretch,
    )

    fun forPanel(source: Bitmap, board: BoardType): QuantizedResult {
        val small = board == BoardType.ZKC21V
        val oriented = prepareForDevice(
            source, board.width, board.height, isZkc21 = small,
            rotate = if (small && source.width > source.height) 90 else 0,
            mirrorY = small,
        )
        return quantize(oriented)
    }

    fun prepareForDevice(
        source: Bitmap,
        width: Int,
        height: Int,
        isZkc21: Boolean,
        rotate: Int = 0,
        mirrorX: Boolean = false,
        mirrorY: Boolean = false,
        stretch: Boolean = false,
    ): Bitmap {
        val transformed = transform(source, rotate, mirrorX, mirrorY)
        val oriented = if (isZkc21) {
            centerCrop(transformed, 122, 250, stretch)
        } else {
            centerCrop(transformed, width, height, stretch)
        }
        if (!isZkc21 || width == 128) {
            return if (isZkc21 && oriented.width != width) {
                padRight(oriented, width, height)
            } else {
                oriented
            }
        }
        return padRight(oriented, width, height)
    }

    private fun transform(
        source: Bitmap,
        rotate: Int,
        mirrorX: Boolean,
        mirrorY: Boolean,
    ): Bitmap {
        if (rotate == 0 && !mirrorX && !mirrorY) return source
        val matrix = Matrix()
        if (rotate != 0) {
            matrix.postRotate(-rotate.toFloat())
        }
        if (mirrorX) {
            matrix.postScale(-1f, 1f)
        }
        if (mirrorY) {
            matrix.postScale(1f, -1f)
        }
        return Bitmap.createBitmap(
            source,
            0,
            0,
            source.width,
            source.height,
            matrix,
            true,
        )
    }

    private fun centerCrop(source: Bitmap, width: Int, height: Int, stretch: Boolean = false): Bitmap {
        if (source.width == width && source.height == height) {
            return source
        }
        if (stretch) {
            return Bitmap.createScaledBitmap(source, width, height, true)
        }
        val sourceRatio = source.width.toFloat() / source.height
        val targetRatio = width.toFloat() / height
        val crop = if (sourceRatio > targetRatio) {
            val cropWidth = (source.height * targetRatio).toInt().coerceAtLeast(1)
            val left = (source.width - cropWidth) / 2
            Rect(left, 0, left + cropWidth, source.height)
        } else {
            val cropHeight = (source.width / targetRatio).toInt().coerceAtLeast(1)
            val top = (source.height - cropHeight) / 2
            Rect(0, top, source.width, top + cropHeight)
        }
        return Bitmap.createBitmap(source, crop.left, crop.top, crop.width(), crop.height())
            .let { Bitmap.createScaledBitmap(it, width, height, true) }
    }

    private fun padRight(source: Bitmap, width: Int, height: Int): Bitmap {
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(source, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
        return output
    }

    fun decode(bytes: ByteArray): Bitmap? =
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}
