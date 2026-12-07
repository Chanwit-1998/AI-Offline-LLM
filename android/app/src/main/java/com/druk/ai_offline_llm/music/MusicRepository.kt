package com.druk.ai_offline_llm.music

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat

data class LocalTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val contentUri: Uri,
)

data class MusicIntent(
    val wantsTable: Boolean,
    val query: String,
)

object MusicRepository {

    const val MARKER_PREFIX = "[[CHATLLM_MUSIC:"
    const val MARKER_SUFFIX = "]]"
    private val MARKER_REGEX = Regex("""\[\[CHATLLM_MUSIC:(.*?)]]""")

    fun requiredAudioPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    fun hasAudioPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            requiredAudioPermission(),
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun getAllTracks(context: Context): List<LocalTrack> {
        if (!hasAudioPermission(context)) return emptyList()
        val tracks = mutableListOf<LocalTrack>()
        val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
        )
        val selection = "(${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.MIME_TYPE} LIKE 'audio/%') AND ${MediaStore.Audio.Media.DURATION} >= 5000"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        context.contentResolver.query(uri, projection, selection, null, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val title = cursor.getString(titleCol).orEmpty().ifBlank { "ไม่ทราบชื่อเพลง" }
                val artist = cursor.getString(artistCol).orEmpty().let {
                    if (it.isBlank() || it == "<unknown>") "ไม่ทราบศิลปิน" else it
                }
                val album = cursor.getString(albumCol).orEmpty().let {
                    if (it.isBlank() || it == "<unknown>") "-" else it
                }
                val durationMs = cursor.getLong(durationCol).coerceAtLeast(0L)
                val contentUri = ContentUris.withAppendedId(uri, id)
                tracks.add(LocalTrack(id, title, artist, album, durationMs, contentUri))
            }
        }
        return tracks
    }

    fun searchTracks(context: Context, query: String): List<LocalTrack> {
        val all = getAllTracks(context)
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all
        return all.filter {
            it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                it.album.lowercase().contains(q)
        }
    }

    fun formatDuration(durationMs: Long): String {
        val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return "%02d:%02d".format(min, sec)
    }

    fun parseMusicIntent(userText: String): MusicIntent? {
        val trimmed = userText.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()

        val hasMusicWord = listOf("เพลง", "อัลบั้ม", "music", "song", "mp3").any { lower.contains(it) }
        if (!hasMusicWord) return null

        val hasDeviceActionWord = listOf(
            "ในเครื่อง", "กี่เพลง", "จำนวน", "เช็ก", "เช็ค", "แสดง", "รายชื่อ",
            "รายการ", "ตาราง", "ทั้งหมด", "ค้นหา", "หา", "มี", "list", "show", "count"
        ).any { lower.contains(it) }
        if (!hasDeviceActionWord) return null

        val wantsTable = listOf(
            "แสดง", "รายชื่อ", "รายการ", "ตาราง", "ค้นหา", "หา", "อัลบั้ม", "list", "show"
        ).any { lower.contains(it) }

        val query = extractQuery(trimmed)
        return MusicIntent(wantsTable = wantsTable || query.isNotEmpty(), query = query)
    }

    private fun extractQuery(raw: String): String {
        val stopPhrases = listOf(
            "ช่วยเช็กให้หน่อย", "ช่วยเช็คให้หน่อย", "ช่วย", "เช็กให้หน่อย", "เช็คให้หน่อย",
            "แสดงรายชื่อเพลงในอัลบั้ม", "แสดงรายชื่อเพลงใน", "แสดงรายชื่อเพลง",
            "แสดงรายการเพลง", "แสดงเพลงในอัลบั้ม", "แสดงเพลง",
            "รายชื่อเพลงในอัลบั้ม", "รายชื่อเพลง", "รายการเพลง",
            "ค้นหาเพลง", "หาเพลง", "ในเครื่อง", "มีเพลงทั้งหมดกี่เพลง",
            "เพลงทั้งหมดกี่เพลง", "ทั้งหมดกี่เพลง", "กี่เพลง", "ทั้งหมด",
            "ของศิลปิน", "ของวง", "อัลบั้ม", "ของ", "เพลง", "ให้หน่อย", "หน่อย", "ครับ", "ค่ะ", "ใน"
        )
        var cleaned = raw
        for (phrase in stopPhrases) {
            cleaned = cleaned.replace(phrase, " ", ignoreCase = true)
        }
        return cleaned.replace(Regex("\\s+"), " ").trim()
    }

    fun buildMarker(query: String): String = "$MARKER_PREFIX$query$MARKER_SUFFIX"

    fun extractMarkerQuery(content: String): String? {
        val match = MARKER_REGEX.find(content) ?: return null
        return match.groupValues[1]
    }

    fun stripMarkers(content: String): String {
        return content.replace(MARKER_REGEX, "").trimEnd()
    }
}
