package com.musicplayer.app.util

import android.content.Context
import com.musicplayer.app.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.math.abs

enum class DuplicateMatchType {
    EXACT_FILE,
    SIMILAR_TRACK
}

data class DuplicateGroup(
    val id: String,
    val displayTitle: String,
    val artist: String,
    val durationMs: Long,
    val matchType: DuplicateMatchType,
    val songs: List<Song>
) {
    val reclaimableBytes: Long
        get() = if (songs.size <= 1) 0L else songs.drop(1).sumOf { it.size }
}

object DuplicateDetector {

    private val COPY_SUFFIX_REGEX = Regex("""\s*\(\d+\)\s*$|\s*-\s*copy\s*$""", RegexOption.IGNORE_CASE)

    suspend fun findDuplicates(context: Context, songs: List<Song>): List<DuplicateGroup> = withContext(Dispatchers.IO) {
        if (songs.size < 2) return@withContext emptyList()

        val groups = mutableListOf<DuplicateGroup>()
        val claimedIds = mutableSetOf<Long>()

        // 1. Exact file size + partial hash detection across different file paths
        val bySize = songs.filter { it.size > 0L }.groupBy { it.size }.filter { it.value.size >= 2 }
        for ((size, candidates) in bySize) {
            val hashed = candidates.groupBy { song ->
                computePartialHash(context, song, size) ?: "unreadable_${song.id}"
            }
            for ((hash, matches) in hashed) {
                if (hash.startsWith("unreadable_")) continue
                val distinctFiles = matches.distinctBy { it.data.ifBlank { it.contentUri.toString() } }
                if (distinctFiles.size >= 2) {
                    val sorted = distinctFiles.sortedBy { it.dateAdded }
                    val rep = sorted.first()
                    groups.add(
                        DuplicateGroup(
                            id = "exact_$hash",
                            displayTitle = rep.title,
                            artist = rep.artist,
                            durationMs = rep.duration,
                            matchType = DuplicateMatchType.EXACT_FILE,
                            songs = sorted
                        )
                    )
                    sorted.forEach { claimedIds.add(it.id) }
                }
            }
        }

        // 2. Same normalized title + artist + close duration across different folders
        val remaining = songs.filter { it.id !in claimedIds }
        val byMeta = remaining.groupBy { song ->
            val cleanTitle = normalizeTitle(song.title)
            val cleanArtist = song.artist.trim().lowercase()
            "$cleanTitle|$cleanArtist"
        }.filter { it.value.size >= 2 }

        for ((key, candidates) in byMeta) {
            val clusters = clusterByDuration(candidates, toleranceMs = 2500L)
            clusters.forEachIndexed { idx, cluster ->
                val distinctFiles = cluster.distinctBy { it.data.ifBlank { it.contentUri.toString() } }
                if (distinctFiles.size >= 2) {
                    val sorted = distinctFiles.sortedBy { it.dateAdded }
                    val rep = sorted.first()
                    groups.add(
                        DuplicateGroup(
                            id = "meta_${key}_$idx",
                            displayTitle = rep.title,
                            artist = rep.artist,
                            durationMs = rep.duration,
                            matchType = DuplicateMatchType.SIMILAR_TRACK,
                            songs = sorted
                        )
                    )
                }
            }
        }

        groups.sortedByDescending { it.reclaimableBytes }
    }

    private fun normalizeTitle(raw: String): String {
        return raw.trim()
            .replace(COPY_SUFFIX_REGEX, "")
            .replace(Regex("""\s+"""), " ")
            .lowercase()
    }

    private fun clusterByDuration(songs: List<Song>, toleranceMs: Long): List<List<Song>> {
        val sorted = songs.sortedBy { it.duration }
        val result = mutableListOf<MutableList<Song>>()
        for (song in sorted) {
            val existing = result.lastOrNull()
            if (existing == null || abs(existing.first().duration - song.duration) > toleranceMs) {
                result.add(mutableListOf(song))
            } else {
                existing.add(song)
            }
        }
        return result.filter { it.size >= 2 }
    }

    private fun computePartialHash(context: Context, song: Song, size: Long): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(size.toString().toByteArray())

            val chunkSize = 32 * 1024
            val directFile = if (song.data.isNotBlank()) File(song.data) else null
            if (directFile != null && directFile.exists() && directFile.canRead()) {
                RandomAccessFile(directFile, "r").use { raf ->
                    val len = raf.length()
                    val buf = ByteArray(chunkSize)

                    val headRead = raf.read(buf, 0, chunkSize.coerceAtMost(len.toInt()))
                    if (headRead > 0) digest.update(buf, 0, headRead)

                    if (len > chunkSize * 2L) {
                        raf.seek(len / 2L)
                        val midRead = raf.read(buf, 0, chunkSize)
                        if (midRead > 0) digest.update(buf, 0, midRead)
                    }

                    if (len > chunkSize) {
                        raf.seek((len - chunkSize).coerceAtLeast(0L))
                        val tailRead = raf.read(buf, 0, chunkSize)
                        if (tailRead > 0) digest.update(buf, 0, tailRead)
                    }
                }
            } else {
                context.contentResolver.openInputStream(song.contentUri)?.use { stream ->
                    val buf = ByteArray(chunkSize)
                    val read = stream.read(buf)
                    if (read > 0) digest.update(buf, 0, read)
                } ?: return null
            }

            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            null
        }
    }
}
