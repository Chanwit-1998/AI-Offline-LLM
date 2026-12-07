package com.druk.ai_offline_llm.music

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object MusicPlayerController {

    private var mediaPlayer: MediaPlayer? = null
    private val _playingTrackId = MutableStateFlow<Long?>(null)
    val playingTrackId: StateFlow<Long?> = _playingTrackId.asStateFlow()

    fun togglePlay(context: Context, track: LocalTrack) {
        if (_playingTrackId.value == track.id) {
            stop()
            return
        }
        stop()
        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(context.applicationContext, track.contentUri)
                setOnCompletionListener {
                    if (_playingTrackId.value == track.id) {
                        stop()
                    }
                }
                setOnErrorListener { _, _, _ ->
                    stop()
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = player
            _playingTrackId.value = track.id
        } catch (_: Throwable) {
            stop()
        }
    }

    fun stop() {
        try {
            mediaPlayer?.stop()
        } catch (_: Throwable) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Throwable) {
        }
        mediaPlayer = null
        _playingTrackId.value = null
    }
}
