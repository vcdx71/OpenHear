package com.openhear.wear.complication

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.drawable.Icon
import androidx.core.graphics.PathParser

/**
 * Renders crisp 96×96 anti-aliased colored circular scene badges (for Watch Face `SmallImage` slots)
 * and monochrome ambient icons (for Always-On Display & `MonochromaticImage` slots) from Material
 * 24×24 vector paths matching the phone app's `AvailableIconKeys` and `OpenHearColors.ScenePalette`.
 */
object SceneIconRenderer {

    private const val SIZE_PX = 96

    val DEFAULT_PALETTE = longArrayOf(
        0xFF26D0CEL, // Teal
        0xFF38BDF8L, // Sky
        0xFFF59E0BL, // Amber
        0xFF34D399L, // Mint
        0xFFA78BFAL, // Violet
        0xFFF472B6L, // Pink
    )

    const val COLOR_IDLE = 0xFF475569L
    const val COLOR_MUTED = 0xFFF87171L

    fun pathDataFor(key: String?): String = when (key) {
        "home" -> "M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z"
        "work" -> "M20,6h-4V4c0,-1.11 -0.89,-2 -2,-2h-4c-1.11,0 -2,0.89 -2,2v2H4c-1.11,0 -1.99,0.89 -1.99,2L2,19c0,1.11 0.89,2 2,2h16c1.11,0 2,-0.89 2,-2V8c0,-1.11 -0.89,-2 -2,-2zm-6,0h-4V4h4v2z"
        "restaurant" -> "M11,9H9V2H7v7H5V2H3v7c0,2.12 1.66,3.84 3.75,3.97V22h2.5v-9.03C11.34,12.84 13,11.12 13,9V2h-2v7zm5,-3v8h2.5v8H21V2c-2.76,0 -5,2.24 -5,4z"
        "music" -> "M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55 -2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4V7h4V3h-6z"
        "outdoor" -> "M17,12h2L12,2 5.05,12H7l-3.9,6h6.92v4h3.96v-4H21l-4,-6z"
        "noise" -> "M7,18h2V6H7v12zm4,4h2V2h-2v20zm-8,-8h2v-4H3v4zm12,4h2V6h-2v12zm4,-8v4h2v-4h-2z"
        "car" -> "M18.92,6.01C18.72,5.42 18.16,5 17.5,5h-11c-0.66,0 -1.21,0.42 -1.42,1.01L3,12v8c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1v-1h12v1c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1v-8l-2.08,-5.99zM6.5,16c-0.83,0 -1.5,-0.67 -1.5,-1.5S5.67,13 6.5,13s1.5,0.67 1.5,1.5S7.33,16 6.5,16zm11,0c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5zM5,11l1.5,-4.5h11L19,11H5z"
        "lecture" -> "M5,13.18v4L12,21l7,-3.82v-4L12,17l-7,-3.82zM12,3L1,9l11,6 9,-4.91V17h2V9L12,3z"
        "tv" -> "M21,3H3c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h5v2h8v-2h5c1.1,0 1.99,-0.9 1.99,-2L23,5c0,-1.1 -0.9,-2 -2,-2zm0,14H3V5h18v12z"
        "phone" -> "M20,15.5c-1.25,0 -2.45,-0.2 -3.57,-0.57 -0.35,-0.11 -0.74,-0.03 -1.02,0.24l-2.2,2.2c-2.83,-1.44 -5.15,-3.75 -6.59,-6.59l2.2,-2.21c0.28,-0.26 0.36,-0.65 0.25,-1C8.7,6.45 8.5,5.25 8.5,4c0,-0.55 -0.45,-1 -1,-1H4c-0.55,0 -1,0.45 -1,1 0,9.39 7.61,17 17,17 0.55,0 1,-0.45 1,-1v-3.5c0,-0.55 -0.45,-1 -1,-1z"
        "waves" -> "M17,16.99c-1.35,0 -2.2,0.42 -2.95,0.8 -0.65,0.33 -1.18,0.6 -2.05,0.6 -0.9,0 -1.4,-0.25 -2.05,-0.6 -0.75,-0.38 -1.57,-0.8 -2.95,-0.8s-2.2,0.42 -2.95,0.8c-0.65,0.33 -1.17,0.6 -2.05,0.6v1.95c1.35,0 2.2,-0.42 2.95,-0.8 0.65,-0.33 1.17,-0.6 2.05,-0.6s1.4,0.25 2.05,0.6c0.75,0.38 1.57,0.8 2.95,0.8s2.2,-0.42 2.95,-0.8c0.65,-0.33 1.18,-0.6 2.05,-0.6 0.9,0 1.4,0.25 2.05,0.6 0.75,0.38 1.58,0.8 2.95,0.8v-1.95c-0.9,0 -1.4,-0.25 -2.05,-0.6 -0.75,-0.38 -1.6,-0.8 -2.95,-0.8zm0,-6c-1.35,0 -2.2,0.42 -2.95,0.8 -0.65,0.33 -1.18,0.6 -2.05,0.6 -0.9,0 -1.4,-0.25 -2.05,-0.6 -0.75,-0.38 -1.57,-0.8 -2.95,-0.8s-2.2,0.42 -2.95,0.8c-0.65,0.33 -1.17,0.6 -2.05,0.6v1.95c1.35,0 2.2,-0.42 2.95,-0.8 0.65,-0.33 1.17,-0.6 2.05,-0.6s1.4,0.25 2.05,0.6c0.75,0.38 1.57,0.8 2.95,0.8s2.2,-0.42 2.95,-0.8c0.65,-0.33 1.18,-0.6 2.05,-0.6 0.9,0 1.4,0.25 2.05,0.6 0.75,0.38 1.58,0.8 2.95,0.8v-1.95c-0.9,0 -1.4,-0.25 -2.05,-0.6 -0.75,-0.38 -1.6,-0.8 -2.95,-0.8z"
        "telecoil", "auto" -> "M19,9l1.25,-2.75L23,5l-2.75,-1.25L19,1l-1.25,2.75L15,5l2.75,1.25L19,9zm-7.5,0.5L9,4 6.5,9.5 1,12l5.5,2.5L9,20l2.5,-5.5L17,12l-5.5,-2.5z"
        "star" -> "M12,17.27L18.18,21l-1.64,-7.03L22,9.24l-7.19,-0.61L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21z"
        "muted" -> "M16.5,12c0,-1.77 -1.02,-3.29 -2.5,-4.03v2.21l2.45,2.45c0.03,-0.2 0.05,-0.41 0.05,-0.63zM4.27,3L3,4.27 7.73,9H3v6h4l5,5v-6.73l4.25,4.25c-0.67,0.52 -1.42,0.93 -2.25,1.18v2.06c1.38,-0.31 2.63,-0.95 3.69,-1.81L19.73,21 21,19.73l-9,-9L4.27,3zM12,4L9.91,6.09 12,8.18V4z"
        "media_on" -> "M12,3c-4.97,0 -9,4.03 -9,9v7c0,1.1 0.9,2 2,2h4v-8H5v-1c0,-3.87 3.13,-7 7,-7s7,3.13 7,7v1h-4v8h4c1.1,0 2,-0.9 2,-2v-7c0,-4.97 -4.03,-9 -9,-9z"
        "media_off" -> "M3,9v6h4l5,5V4L7,9H3zm13.5,3c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02zM14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77s-2.99,-7.86 -7,-8.77z"
        "calls_off" -> "M15.5,1h-8C6.12,1 5,2.12 5,3.5v17C5,21.88 6.12,23 7.5,23h8c1.38,0 2.5,-1.12 2.5,-2.5v-17C18,2.12 16.88,1 15.5,1zm-4,21c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5zm4.5,-4H7V4h9v14z"
        "cycle" -> "M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z"
        else -> "M4,10h2v4H4v-4zM8,6h2v12H8V6zM12,3h2v18h-2V3zM16,7h2v10h-2V7zM20,10h2v4h-2v-4z"
    }

    fun resolveColor(colorArgb: Long?, colorIndex: Int): Int {
        val raw = colorArgb ?: DEFAULT_PALETTE[colorIndex.mod(DEFAULT_PALETTE.size)]
        return (raw or 0xFF00_0000L).toInt()
    }

    /** Vibrant colored circular badge with crisp high-contrast dark glyph for watch face & widget slots. */
    fun coloredBadgeBitmap(iconKey: String?, bgColorInt: Int, sizePx: Int = SIZE_PX): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val radius = sizePx * 0.47f

        // Solid vibrant scene circle
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColorInt
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, radius, bgPaint)

        // Subtle inner highlight ring for definition against dark watch faces
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(48, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = (sizePx * 0.026f).coerceAtLeast(1.25f)
        }
        canvas.drawCircle(cx, cy, radius - ringPaint.strokeWidth * 0.6f, ringPaint)

        val luminance = (0.299f * Color.red(bgColorInt) +
            0.587f * Color.green(bgColorInt) +
            0.114f * Color.blue(bgColorInt)) / 255f
        val fgColor = if (luminance > 0.42f) 0xFF071117.toInt() else Color.WHITE
        drawGlyph(canvas, iconKey, fgColor, insetFraction = 0.24f, sizePx = sizePx)
        return bmp
    }

    /** Crisp tinted monochrome vector glyph bitmap for Remote Compose widget buttons. */
    fun tintedGlyphBitmap(iconKey: String?, colorInt: Int, sizePx: Int = 48): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawGlyph(canvas, iconKey, colorInt, insetFraction = 0.08f, sizePx = sizePx)
        return bmp
    }

    /** Clean monochrome white glyph for Always-On Display (`ambientImage`) & `MonochromaticImage` slots. */
    fun monochromeGlyphBitmap(iconKey: String?): Bitmap {
        val bmp = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawGlyph(canvas, iconKey, Color.WHITE, insetFraction = 0.12f, sizePx = SIZE_PX)
        return bmp
    }

    fun coloredBadgeIcon(iconKey: String?, bgColorInt: Int): Icon =
        Icon.createWithBitmap(coloredBadgeBitmap(iconKey, bgColorInt))

    fun monochromeGlyphIcon(iconKey: String?): Icon =
        Icon.createWithBitmap(monochromeGlyphBitmap(iconKey))

    private fun drawGlyph(canvas: Canvas, iconKey: String?, colorInt: Int, insetFraction: Float, sizePx: Int = SIZE_PX) {
        val path = runCatching { PathParser.createPathFromPathData(pathDataFor(iconKey)) }.getOrNull() ?: return
        val usable = sizePx * (1f - 2f * insetFraction)
        val scale = usable / 24f
        val offset = sizePx * insetFraction
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(offset, offset)
        }
        path.transform(matrix)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorInt
            style = Paint.Style.FILL
        }
        canvas.drawPath(path, paint)
    }
}
