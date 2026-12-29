package com.musicplayer.app.player

import android.content.Context
import android.net.Uri
import com.musicplayer.app.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.id3.AbstractID3v2Tag
import org.jaudiotagger.tag.id3.framebody.FrameBodySYLT
import java.io.File
import java.nio.charset.Charset

data class LyricLine(
    val timestampMs: Long,
    val text: String
)

sealed interface LyricsResult {
    data object NotFound : LyricsResult
    data class Synced(val lines: List<LyricLine>, val source: String) : LyricsResult
    data class Unsynced(val lines: List<String>, val source: String) : LyricsResult
}

object LyricsManager {

    private val TIME_TAG_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val OFFSET_REGEX = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val METADATA_TAG_REGEX = Regex("""^\[(ar|ti|al|by|re|ve|length|au):.*]$""", RegexOption.IGNORE_CASE)

    suspend fun loadLyrics(context: Context, song: Song): LyricsResult = withContext(Dispatchers.IO) {
        // 1. Check user-imported saved .lrc in app internal storage
        val importedFile = getImportedLrcFile(context, song.id)
        if (importedFile.exists()) {
            val content = runCatching { importedFile.readText() }.getOrNull()
            if (!content.isNullOrBlank()) {
                return@withContext parseLyricsText(content, "Imported .lrc")
            }
        }

        // 2. Check sidecar .lrc file next to audio file or in Lyrics subfolder
        val sidecar = findSidecarLrc(song)
        if (sidecar != null) {
            val content = runCatching { readTextWithCharsetDetection(sidecar) }.getOrNull()
            if (!content.isNullOrBlank()) {
                return@withContext parseLyricsText(content, ".lrc file")
            }
        }

        // 3. Check embedded lyrics inside audio metadata tags (SYLT / USLT / LYRICS / ©lyr)
        val embedded = readEmbeddedLyrics(context, song)
        if (embedded != null) {
            return@withContext embedded
        }

        LyricsResult.NotFound
    }

    suspend fun saveImportedLrc(context: Context, songId: Long, uri: Uri): LyricsResult = withContext(Dispatchers.IO) {
        val text = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.readBytes().toString(Charsets.UTF_8)
        } ?: return@withContext LyricsResult.NotFound

        if (text.isBlank()) return@withContext LyricsResult.NotFound

        val dest = getImportedLrcFile(context, songId)
        dest.parentFile?.mkdirs()
        dest.writeText(text)
        parseLyricsText(text, "Imported .lrc")
    }

    suspend fun clearImportedLrc(context: Context, songId: Long) = withContext(Dispatchers.IO) {
        val file = getImportedLrcFile(context, songId)
        if (file.exists()) file.delete()
    }

    private fun getImportedLrcFile(context: Context, songId: Long): File {
        return File(File(context.filesDir, "lyrics"), "$songId.lrc")
    }

    private fun findSidecarLrc(song: Song): File? {
        if (song.data.isBlank()) return null
        val audioFile = File(song.data)
        val parent = audioFile.parentFile ?: return null
        if (!parent.exists()) return null

        val baseName = audioFile.nameWithoutExtension
        val candidates = mutableListOf(
            File(parent, "$baseName.lrc"),
            File(parent, "${song.artist} - ${song.title}.lrc"),
            File(parent, "${song.title}.lrc"),
            File(File(parent, "Lyrics"), "$baseName.lrc"),
            File(File(parent.parentFile, "Lyrics"), "$baseName.lrc")
        )

        candidates.firstOrNull { it.exists() && it.isFile }?.let { return it }

        // Case-insensitive search in the same directory
        val targetLower = "$baseName.lrc".lowercase()
        return parent.listFiles()?.firstOrNull {
            it.isFile && it.name.lowercase() == targetLower
        }
    }

    private fun readEmbeddedLyrics(context: Context, song: Song): LyricsResult? {
        var tempCopy: File? = null
        return try {
            TagOptionSingleton.getInstance().isAndroid = true
            val directFile = if (song.data.isNotBlank()) File(song.data) else null
            val targetFile = if (directFile != null && directFile.exists() && directFile.canRead()) {
                directFile
            } else {
                val ext = song.data.substringAfterLast('.', "mp3").ifBlank { "mp3" }
                val cacheFile = File.createTempFile("lyr_", ".$ext", context.cacheDir)
                context.contentResolver.openInputStream(song.contentUri)?.use { input ->
                    cacheFile.outputStream().use { output -> input.copyTo(output) }
                }
                tempCopy = cacheFile
                cacheFile
            }

            val audioFile = AudioFileIO.read(targetFile)
            val tag = audioFile.tag ?: return null

            // Check ID3v2 SYLT (Synchronized Lyrics binary frame) first
            if (tag is AbstractID3v2Tag) {
                val syltLines = extractId3SyltLyrics(tag)
                if (syltLines.isNotEmpty()) {
                    return LyricsResult.Synced(syltLines, "Embedded SYLT")
                }
            }

            // Standard FieldKey.LYRICS (USLT, Vorbis LYRICS, MP4 ©lyr)
            val rawLyrics = runCatching { tag.getFirst(FieldKey.LYRICS) }.getOrNull()
            if (!rawLyrics.isNullOrBlank()) {
                return parseLyricsText(rawLyrics, "Embedded Tags")
            }

            null
        } catch (e: Exception) {
            null
        } finally {
            tempCopy?.delete()
        }
    }

    private fun extractId3SyltLyrics(tag: AbstractID3v2Tag): List<LyricLine> {
        val result = mutableListOf<LyricLine>()
        try {
            val frames = tag.getFields("SYLT") ?: return emptyList()
            for (field in frames) {
                val frame = field as? org.jaudiotagger.tag.id3.AbstractID3v2Frame ?: continue
                val body = frame.body as? FrameBodySYLT ?: continue
                // FrameBodySYLT stores raw binary lyrics data after header bytes
                val rawBytes = body.lyrics ?: continue
                val encodingId = body.textEncoding.toInt()
                val charset = when (encodingId) {
                    1 -> Charsets.UTF_16
                    2 -> Charsets.UTF_16BE
                    3 -> Charsets.UTF_8
                    else -> Charsets.ISO_8859_1
                }
                val parsed = parseRawSyltBytes(rawBytes, charset)
                if (parsed.isNotEmpty()) {
                    result.addAll(parsed)
                    break
                }
            }
        } catch (_: Exception) {
        }
        return result.sortedBy { it.timestampMs }
    }

    private fun parseRawSyltBytes(data: ByteArray, charset: Charset): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        val isTwoByteNull = (charset == Charsets.UTF_16 || charset == Charsets.UTF_16BE)
        var i = 0
        val currentText = StringBuilder()

        while (i < data.size) {
            // Look for null terminator followed by 4-byte big-endian timestamp
            val foundNull = if (isTwoByteNull) {
                i + 5 < data.size && data[i] == 0.toByte() && data[i + 1] == 0.toByte()
            } else {
                i + 4 < data.size && data[i] == 0.toByte()
            }

            if (foundNull) {
                val nullLen = if (isTwoByteNull) 2 else 1
                val tsIndex = i + nullLen
                if (tsIndex + 4 <= data.size) {
                    val ms = ((data[tsIndex].toLong() and 0xFF) shl 24) or
                        ((data[tsIndex + 1].toLong() and 0xFF) shl 16) or
                        ((data[tsIndex + 2].toLong() and 0xFF) shl 8) or
                        (data[tsIndex + 3].toLong() and 0xFF)
                    val clean = currentText.toString().trim()
                    if (clean.isNotEmpty()) {
                        lines.add(LyricLine(ms, clean))
                    }
                    currentText.clear()
                    i = tsIndex + 4
                    continue
                }
            }

            if (isTwoByteNull && i + 1 < data.size) {
                currentText.append(String(byteArrayOf(data[i], data[i + 1]), charset))
                i += 2
            } else {
                currentText.append(data[i].toInt().toChar())
                i++
            }
        }
        return lines
    }

    fun parseLyricsText(rawContent: String, source: String): LyricsResult {
        var offsetMs = 0L
        val syncedLines = mutableListOf<LyricLine>()
        val plainLines = mutableListOf<String>()

        val rawLines = rawContent.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        for (raw in rawLines) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue

            val offsetMatch = OFFSET_REGEX.find(trimmed)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }

            if (METADATA_TAG_REGEX.matches(trimmed)) continue

            val matches = TIME_TAG_REGEX.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val lyricText = trimmed.replace(TIME_TAG_REGEX, "").trim()
                for (m in matches) {
                    val minutes = m.groupValues[1].toLongOrNull() ?: 0L
                    val seconds = m.groupValues[2].toLongOrNull() ?: 0L
                    val fracStr = m.groupValues[3]
                    val millis = when (fracStr.length) {
                        0 -> 0L
                        1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                        else -> fracStr.take(3).toLongOrNull() ?: 0L
                    }
                    val totalMs = ((minutes * 60L + seconds) * 1000L + millis - offsetMs).coerceAtLeast(0L)
                    if (lyricText.isNotEmpty()) {
                        syncedLines.add(LyricLine(totalMs, lyricText))
                    }
                }
            } else {
                plainLines.add(trimmed)
            }
        }

        return when {
            syncedLines.isNotEmpty() -> LyricsResult.Synced(syncedLines.sortedBy { it.timestampMs }, source)
            plainLines.isNotEmpty() -> LyricsResult.Unsynced(plainLines, source)
            else -> LyricsResult.NotFound
        }
    }

    private fun readTextWithCharsetDetection(file: File): String {
        val bytes = file.readBytes()
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, Charsets.UTF_16BE)
        }
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        return String(bytes, Charsets.UTF_8)
    }
}
