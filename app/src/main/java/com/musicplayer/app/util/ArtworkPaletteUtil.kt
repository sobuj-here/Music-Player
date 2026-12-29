package com.musicplayer.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.musicplayer.app.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ArtworkThemeColors(
    val backgroundTop: Color,
    val backgroundBottom: Color,
    val accent: Color,
    val onAccent: Color,
    val secondaryAccent: Color
)

object ArtworkPaletteUtil {

    private val cache = LruCache<Long, ArtworkThemeColors>(30)

    fun invalidateSong(songId: Long) {
        cache.remove(songId)
    }

    fun invalidateAll() {
        cache.evictAll()
    }

    suspend fun extractColors(
        context: Context,
        song: Song,
        fallbackAccent: Color,
        defaultBackground: Color
    ): ArtworkThemeColors = withContext(Dispatchers.IO) {
        cache.get(song.id)?.let { return@withContext it }

        val bitmap = loadSmallArtworkBitmap(context, song)
        if (bitmap == null) {
            return@withContext ArtworkThemeColors(
                backgroundTop = defaultBackground,
                backgroundBottom = defaultBackground,
                accent = fallbackAccent,
                onAccent = if (fallbackAccent.luminance() > 0.5f) Color.Black else Color.White,
                secondaryAccent = fallbackAccent
            )
        }

        try {
            val palette = Palette.from(bitmap).maximumColorCount(16).generate()

            val rawBg = palette.getDarkVibrantColor(
                palette.getDarkMutedColor(
                    palette.getDominantColor(defaultBackground.toArgb())
                )
            )
            val blendedBgTop = Color(
                ColorUtils.blendARGB(defaultBackground.toArgb(), rawBg, 0.55f)
            )
            val blendedBgBottom = Color(
                ColorUtils.blendARGB(Color(0xFF090C12).toArgb(), rawBg, 0.20f)
            )

            val rawAccent = palette.getLightVibrantColor(
                palette.getVibrantColor(
                    palette.getLightMutedColor(fallbackAccent.toArgb())
                )
            )
            val accentColor = ensureReadableAccent(Color(rawAccent), fallbackAccent)
            val onAccentColor = if (accentColor.luminance() > 0.48f) Color.Black else Color.White

            val rawSecondary = palette.getVibrantColor(
                palette.getMutedColor(accentColor.toArgb())
            )
            val secondaryColor = ensureReadableAccent(Color(rawSecondary), accentColor)

            val result = ArtworkThemeColors(
                backgroundTop = blendedBgTop,
                backgroundBottom = blendedBgBottom,
                accent = accentColor,
                onAccent = onAccentColor,
                secondaryAccent = secondaryColor
            )
            cache.put(song.id, result)
            result
        } finally {
            bitmap.recycle()
        }
    }

    private fun ensureReadableAccent(candidate: Color, fallback: Color): Color {
        val lum = candidate.luminance()
        return if (lum < 0.18f) {
            // Lighten overly dark swatches so controls remain crisp on dark backgrounds
            val lightened = ColorUtils.blendARGB(candidate.toArgb(), Color.White.toArgb(), 0.45f)
            Color(lightened)
        } else {
            candidate
        }
    }

    private fun loadSmallArtworkBitmap(context: Context, song: Song): Bitmap? {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        }

        // Try embedded album art first for accuracy
        val embeddedBytes = try {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, song.contentUri)
                retriever.embeddedPicture
            } finally {
                retriever.release()
            }
        } catch (_: Exception) {
            null
        }

        if (embeddedBytes != null && embeddedBytes.isNotEmpty()) {
            options.inJustDecodeBounds = true
            BitmapFactory.decodeByteArray(embeddedBytes, 0, embeddedBytes.size, options)
            options.inSampleSize = calculateInSampleSize(options.outWidth, options.outHeight, 128, 128)
            options.inJustDecodeBounds = false
            BitmapFactory.decodeByteArray(embeddedBytes, 0, embeddedBytes.size, options)?.let { return it }
        }

        // Fallback to MediaStore album art URI
        return try {
            context.contentResolver.openInputStream(song.artworkUri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }?.let { full ->
                val scaled = Bitmap.createScaledBitmap(full, 120, 120, true)
                if (scaled !== full) full.recycle()
                scaled
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqW: Int, reqH: Int): Int {
        var inSampleSize = 1
        if (height > reqH || width > reqW) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while ((halfHeight / inSampleSize) >= reqH && (halfWidth / inSampleSize) >= reqW) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }
}
