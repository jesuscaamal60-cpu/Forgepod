package com.example.data

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlaybackState(
    val songId: Long? = null,
    val title: String = "",
    val artist: String = "",
    val artworkUri: Uri? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

class AudioPreviewPlayer(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaPlayer: MediaPlayer? = null
    private var tickerJob: Job? = null

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    fun togglePlay(
        songId: Long,
        uri: Uri,
        title: String,
        artist: String,
        artworkUri: Uri?
    ) {
        val current = _state.value
        if (current.songId == songId && mediaPlayer != null) {
            if (current.isPlaying) {
                pause()
            } else {
                resume()
            }
            return
        }
        playNew(songId, uri, title, artist, artworkUri)
    }

    private fun playNew(
        songId: Long,
        uri: Uri,
        title: String,
        artist: String,
        artworkUri: Uri?
    ) {
        stopInternal()
        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(context, uri)
                setOnPreparedListener { mp ->
                    mp.start()
                    _state.value = PlaybackState(
                        songId = songId,
                        title = title,
                        artist = artist,
                        artworkUri = artworkUri,
                        isPlaying = true,
                        positionMs = 0L,
                        durationMs = mp.duration.toLong().coerceAtLeast(0L)
                    )
                    startTicker()
                }
                setOnCompletionListener {
                    tickerJob?.cancel()
                    _state.value = _state.value.copy(isPlaying = false, positionMs = 0L)
                }
                setOnErrorListener { _, _, _ ->
                    stopInternal()
                    true
                }
                prepareAsync()
            }
            mediaPlayer = player
        } catch (_: Exception) {
            stopInternal()
        }
    }

    fun pause() {
        val mp = mediaPlayer ?: return
        if (mp.isPlaying) {
            mp.pause()
        }
        tickerJob?.cancel()
        _state.value = _state.value.copy(isPlaying = false)
    }

    fun resume() {
        val mp = mediaPlayer ?: return
        if (!mp.isPlaying) {
            mp.start()
            _state.value = _state.value.copy(isPlaying = true)
            startTicker()
        }
    }

    fun seekTo(positionMs: Long) {
        val mp = mediaPlayer ?: return
        mp.seekTo(positionMs.toInt())
        _state.value = _state.value.copy(positionMs = positionMs)
    }

    fun stop() {
        stopInternal()
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val mp = mediaPlayer
                if (mp != null && mp.isPlaying) {
                    _state.value = _state.value.copy(
                        positionMs = mp.currentPosition.toLong().coerceAtLeast(0L),
                        durationMs = mp.duration.toLong().coerceAtLeast(0L)
                    )
                }
                delay(300L)
            }
        }
    }

    private fun stopInternal() {
        tickerJob?.cancel()
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        _state.value = PlaybackState()
    }

    fun release() {
        stopInternal()
    }
}
