package com.niki914.uikit.ambient

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val SAMPLE_SIZE = 32
private const val AMBIENT_COLOR_COUNT = 4
private const val HUE_BUCKET_COUNT = 24
private const val BUCKET_DEGREES = 360f / HUE_BUCKET_COUNT
private const val MIN_HUE_SEPARATION = 24f

private class HueBucket {
    var scoreSum = 0f
    var weightSum = 0f
    var sinSum = 0.0
    var cosSum = 0.0
    var satSum = 0f
    var lightSum = 0f
}

object AmbientColorExtractor {

    fun extractFromBitmap(
        bitmap: Bitmap,
        isDarkTheme: Boolean,
        fallbackColor: Color,
    ): List<Color> {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return fromSeedColor(fallbackColor, isDarkTheme)
        }
        val scaled = if (bitmap.width > SAMPLE_SIZE || bitmap.height > SAMPLE_SIZE) {
            bitmap.scale(SAMPLE_SIZE, SAMPLE_SIZE)
        } else {
            bitmap
        }
        val pixels = IntArray(scaled.width * scaled.height)
        scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        if (scaled !== bitmap) {
            scaled.recycle()
        }

        val buckets = Array(HUE_BUCKET_COUNT) { HueBucket() }
        val hsl = FloatArray(3)
        var hasOpaque = false
        for (argb in pixels) {
            if ((argb ushr 24) < 128) continue
            hasOpaque = true
            ColorUtils.colorToHSL(argb, hsl)
            val hue = hsl[0]
            val sat = hsl[1]
            val light = hsl[2]
            val midToneWeight = (1f - abs(light * 2f - 1f)).coerceAtLeast(0.05f)
            val weight = (sat * 1.4f + 0.1f) * midToneWeight
            val bucketIndex = ((hue / BUCKET_DEGREES).toInt()).coerceIn(0, HUE_BUCKET_COUNT - 1)
            val bucket = buckets[bucketIndex]
            val rad = Math.toRadians(hue.toDouble())
            bucket.scoreSum += weight * (1f + sat * 2f)
            bucket.weightSum += weight
            bucket.sinSum += sin(rad) * weight
            bucket.cosSum += cos(rad) * weight
            bucket.satSum += sat * weight
            bucket.lightSum += light * weight
        }

        if (!hasOpaque) {
            return fromSeedColor(fallbackColor, isDarkTheme)
        }

        val rankedSeeds = buckets
            .filter { it.weightSum > 0f }
            .sortedByDescending { it.scoreSum }
            .map { bucket ->
                val avgHue = ((Math.toDegrees(atan2(bucket.sinSum, bucket.cosSum)).toFloat() + 360f) % 360f)
                floatArrayOf(avgHue, bucket.satSum / bucket.weightSum, bucket.lightSum / bucket.weightSum)
            }

        val distinctSeeds = ArrayList<FloatArray>(AMBIENT_COLOR_COUNT)
        for (candidate in rankedSeeds) {
            if (distinctSeeds.none { hueDistance(it[0], candidate[0]) < MIN_HUE_SEPARATION }) {
                distinctSeeds.add(candidate)
                if (distinctSeeds.size >= AMBIENT_COLOR_COUNT) break
            }
        }

        if (distinctSeeds.isEmpty()) {
            return fromSeedColor(fallbackColor, isDarkTheme)
        }
        return buildHarmonizedPalette(distinctSeeds, isDarkTheme)
    }

    fun fromSeedColor(
        seedColor: Color,
        isDarkTheme: Boolean,
    ): List<Color> {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(seedColor.toArgb(), hsl)
        return buildHarmonizedPalette(listOf(hsl), isDarkTheme)
    }

    private fun buildHarmonizedPalette(
        seeds: List<FloatArray>,
        isDarkTheme: Boolean,
    ): List<Color> {
        val primary = seeds.first()
        val lightnessTargets = if (isDarkTheme) {
            floatArrayOf(0.24f, 0.34f, 0.28f, 0.38f)
        } else {
            floatArrayOf(0.84f, 0.78f, 0.88f, 0.82f)
        }
        val hueOffsets = floatArrayOf(0f, 24f, -24f, 44f)

        return List(AMBIENT_COLOR_COUNT) { index ->
            val source = seeds.getOrNull(index)
            val hue = if (source != null) {
                source[0]
            } else {
                (primary[0] + hueOffsets[index] + 360f) % 360f
            }
            val rawSat = source?.get(1) ?: primary[1]
            val targetSat = if (rawSat < 0.10f) {
                rawSat.coerceIn(0.06f, 0.16f)
            } else if (isDarkTheme) {
                rawSat.coerceIn(0.42f, 0.72f)
            } else {
                rawSat.coerceIn(0.32f, 0.60f)
            }
            Color(ColorUtils.HSLToColor(floatArrayOf(hue, targetSat, lightnessTargets[index])))
        }
    }

    private fun hueDistance(a: Float, b: Float): Float {
        val diff = abs(a - b)
        return min(diff, 360f - diff)
    }
}
