package com.musicplayer.app.util

import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.musicplayer.app.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.images.ArtworkFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class EditableTags(
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val year: String,
    val coverArtBytes: ByteArray?
)

sealed interface TagSaveResult {
    data class Success(val updatedSong: Song) : TagSaveResult
    data class NeedsPermission(val intentSender: IntentSender) : TagSaveResult
    data class Error(val message: String) : TagSaveResult
}

object TagEditorManager {

    suspend fun loadEditableTags(context: Context, song: Song): EditableTags = withContext(Dispatchers.IO) {
        var title = song.title
        var artist = song.artist
        var album = song.album
        var genre = song.genre
        var year = if (song.year > 0) song.year.toString() else ""
        var coverBytes: ByteArray? = null

        var tempFile: File? = null
        try {
            TagOptionSingleton.getInstance().isAndroid = true
            val target = resolveReadableFile(context, song)?.also {
                if (it.second) tempFile = it.first
            }?.first

            if (target != null && target.exists()) {
                val audioFile = AudioFileIO.read(target)
                val tag = audioFile.tag
                if (tag != null) {
                    runCatching { tag.getFirst(FieldKey.TITLE) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { title = it }
                    runCatching { tag.getFirst(FieldKey.ARTIST) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { artist = it }
                    runCatching { tag.getFirst(FieldKey.ALBUM) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { album = it }
                    runCatching { tag.getFirst(FieldKey.GENRE) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { genre = it }
                    runCatching { tag.getFirst(FieldKey.YEAR) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { year = it }
                    runCatching { tag.firstArtwork?.binaryData }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { coverBytes = it }
                }
            }
        } catch (_: Exception) {
        } finally {
            tempFile?.delete()
        }

        // Fallback cover read via MediaMetadataRetriever or AlbumArt URI
        if (coverBytes == null) {
            coverBytes = readFallbackArtworkBytes(context, song)
        }

        EditableTags(
            title = title,
            artist = artist,
            album = album,
            genre = genre,
            year = year,
            coverArtBytes = coverBytes
        )
    }

    @OptIn(ExperimentalCoilApi::class)
    suspend fun saveTags(
        context: Context,
        song: Song,
        title: String,
        artist: String,
        album: String,
        genre: String,
        year: String,
        newCoverUri: Uri?,
        removeCover: Boolean
    ): TagSaveResult = withContext(Dispatchers.IO) {
        // 1. Check write access on Android 10+ before mutating
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                context.contentResolver.openFileDescriptor(song.contentUri, "rw")?.close()
                    ?: return@withContext TagSaveResult.Error("Cannot open audio file for writing.")
            } catch (sec: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val pi = MediaStore.createWriteRequest(context.contentResolver, listOf(song.contentUri))
                    return@withContext TagSaveResult.NeedsPermission(pi.intentSender)
                } else if (sec is RecoverableSecurityException) {
                    return@withContext TagSaveResult.NeedsPermission(sec.userAction.actionIntent.intentSender)
                }
                return@withContext TagSaveResult.Error("Write permission denied by system.")
            } catch (e: Exception) {
                return@withContext TagSaveResult.Error(e.message ?: "Unable to access file.")
            }
        }

        var tempAudioFile: File? = null
        try {
            TagOptionSingleton.getInstance().isAndroid = true
            val ext = song.data.substringAfterLast('.', "mp3").ifBlank { "mp3" }
            tempAudioFile = File.createTempFile("tag_edit_", ".$ext", context.cacheDir)

            // Copy original audio content into temp cache file
            val copied = context.contentResolver.openInputStream(song.contentUri)?.use { input ->
                FileOutputStream(tempAudioFile).use { output ->
                    input.copyTo(output)
                }
                true
            } ?: false

            if (!copied || tempAudioFile.length() == 0L) {
                return@withContext TagSaveResult.Error("Failed to read audio file.")
            }

            // Prepare resized JPEG bytes if user picked a new cover image
            val processedCover: Triple<ByteArray, Int, Int>? = if (newCoverUri != null && !removeCover) {
                loadAndResizeCoverImage(context, newCoverUri)
            } else null

            // Edit metadata using JAudioTagger
            val audioFile = AudioFileIO.read(tempAudioFile)
            val tag = audioFile.tagOrCreateAndSetDefault

            val cleanTitle = title.trim().ifBlank { song.title }
            val cleanArtist = artist.trim().ifBlank { "Unknown Artist" }
            val cleanAlbum = album.trim().ifBlank { "Unknown Album" }
            val cleanGenre = genre.trim()
            val cleanYear = year.trim()

            tag.setField(FieldKey.TITLE, cleanTitle)
            tag.setField(FieldKey.ARTIST, cleanArtist)
            tag.setField(FieldKey.ALBUM, cleanAlbum)
            runCatching {
                if (cleanGenre.isNotEmpty()) tag.setField(FieldKey.GENRE, cleanGenre)
                else tag.deleteField(FieldKey.GENRE)
            }
            runCatching {
                if (cleanYear.isNotEmpty()) tag.setField(FieldKey.YEAR, cleanYear)
                else tag.deleteField(FieldKey.YEAR)
            }

            if (removeCover) {
                runCatching { tag.deleteArtworkField() }
            } else if (processedCover != null) {
                val (jpegBytes, w, h) = processedCover
                runCatching {
                    tag.deleteArtworkField()
                    val artwork = ArtworkFactory.getNew().apply {
                        binaryData = jpegBytes
                        mimeType = "image/jpeg"
                        pictureType = 3 // Front Cover
                        isLinked = false
                        width = w
                        height = h
                    }
                    tag.setField(artwork)
                }
            }

            audioFile.commit()

            // Write updated temp audio file back to original ContentUri
            var writtenBack = false
            try {
                context.contentResolver.openFileDescriptor(song.contentUri, "rwt")?.use { pfd ->
                    FileInputStream(tempAudioFile).use { input ->
                        FileOutputStream(pfd.fileDescriptor).use { output ->
                            input.copyTo(output)
                            output.flush()
                        }
                    }
                    writtenBack = true
                }
            } catch (_: Exception) {
                // Retry with "rw" + explicit channel truncation
                context.contentResolver.openFileDescriptor(song.contentUri, "rw")?.use { pfd ->
                    FileOutputStream(pfd.fileDescriptor).use { output ->
                        output.channel.truncate(0L)
                        FileInputStream(tempAudioFile).use { input ->
                            input.copyTo(output)
                        }
                        output.flush()
                    }
                    writtenBack = true
                }
            }

            if (!writtenBack && song.data.isNotBlank()) {
                val dest = File(song.data)
                if (dest.canWrite()) {
                    tempAudioFile.copyTo(dest, overwrite = true)
                    writtenBack = true
                }
            }

            if (!writtenBack) {
                return@withContext TagSaveResult.Error("Unable to write changes back to storage.")
            }

            // Update MediaStore columns where permitted and rescan
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.TITLE, cleanTitle)
                    put(MediaStore.Audio.Media.ARTIST, cleanArtist)
                    put(MediaStore.Audio.Media.ALBUM, cleanAlbum)
                    cleanYear.toIntOrNull()?.let { put(MediaStore.Audio.Media.YEAR, it) }
                }
                context.contentResolver.update(song.contentUri, values, null, null)
            }

            if (song.data.isNotBlank()) {
                MediaScannerConnection.scanFile(context, arrayOf(song.data), null, null)
            }

            // Clear caches so updated cover art & palette reload immediately
            ArtworkPaletteUtil.invalidateSong(song.id)
            runCatching {
                context.imageLoader.memoryCache?.clear()
                context.imageLoader.diskCache?.clear()
            }

            val updatedSong = song.copy(
                title = cleanTitle,
                artist = cleanArtist,
                album = cleanAlbum,
                genre = cleanGenre,
                year = cleanYear.toIntOrNull() ?: song.year
            )
            TagSaveResult.Success(updatedSong)
        } catch (sec: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val pi = MediaStore.createWriteRequest(context.contentResolver, listOf(song.contentUri))
                TagSaveResult.NeedsPermission(pi.intentSender)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                TagSaveResult.NeedsPermission(sec.userAction.actionIntent.intentSender)
            } else {
                TagSaveResult.Error("Permission denied to modify this file.")
            }
        } catch (e: Exception) {
            TagSaveResult.Error(e.message ?: "Failed to save tags. Format may be read-only.")
        } finally {
            tempAudioFile?.delete()
        }
    }

    private fun resolveReadableFile(context: Context, song: Song): Pair<File, Boolean>? {
        if (song.data.isNotBlank()) {
            val file = File(song.data)
            if (file.exists() && file.canRead()) {
                return Pair(file, false)
            }
        }
        return try {
            val ext = song.data.substringAfterLast('.', "mp3").ifBlank { "mp3" }
            val temp = File.createTempFile("tag_read_", ".$ext", context.cacheDir)
            context.contentResolver.openInputStream(song.contentUri)?.use { input ->
                FileOutputStream(temp).use { output -> input.copyTo(output) }
            }
            Pair(temp, true)
        } catch (_: Exception) {
            null
        }
    }

    private fun readFallbackArtworkBytes(context: Context, song: Song): ByteArray? {
        try {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, song.contentUri)
                retriever.embeddedPicture?.let { return it }
            } finally {
                retriever.release()
            }
        } catch (_: Exception) {
        }

        return try {
            context.contentResolver.openInputStream(song.artworkUri)?.use { it.readBytes() }
        } catch (_: Exception) {
            null
        }
    }

    private fun loadAndResizeCoverImage(context: Context, uri: Uri): Triple<ByteArray, Int, Int>? {
        return try {
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val original = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null

            val maxDim = 1000
            val w = original.width
            val h = original.height
            val scale = if (w > maxDim || h > maxDim) {
                maxDim.toFloat() / maxOf(w, h).toFloat()
            } else 1f

            val targetW = (w * scale).toInt().coerceAtLeast(1)
            val targetH = (h * scale).toInt().coerceAtLeast(1)
            val finalBitmap = if (scale < 1f) {
                Bitmap.createScaledBitmap(original, targetW, targetH, true).also {
                    if (it !== original) original.recycle()
                }
            } else {
                original
            }

            val baos = ByteArrayOutputStream()
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, 90, baos)
            finalBitmap.recycle()
            Triple(baos.toByteArray(), targetW, targetH)
        } catch (_: Exception) {
            null
        }
    }
}
