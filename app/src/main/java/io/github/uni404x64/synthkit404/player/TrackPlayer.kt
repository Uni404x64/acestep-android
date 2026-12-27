package io.github.uni404x64.synthkit404.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import io.github.uni404x64.synthkit404.engine.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PlayerUi(
    val track: Track? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
)

/**
 * In-app playback. The waveform scrubber reads [Peaks]; a background media
 * session notification is still to come.
 * All ExoPlayer calls happen on the main thread.
 */
class TrackPlayer(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui.asStateFlow()

    private val ticker = object : Runnable {
        override fun run() {
            val p = player ?: return
            _ui.value = _ui.value.copy(
                playing = p.isPlaying,
                positionMs = p.currentPosition.coerceAtLeast(0),
                durationMs = p.duration.takeIf { it > 0 } ?: _ui.value.durationMs,
            )
            if (p.isPlaying) main.postDelayed(this, 200)
        }
    }

    private fun ensure(): ExoPlayer = player ?: ExoPlayer.Builder(context).build().also { p ->
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _ui.value = _ui.value.copy(playing = isPlaying)
                main.removeCallbacks(ticker)
                main.post(ticker)
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    p.seekTo(0)
                    p.pause()
                }
                main.post(ticker)
            }
        })
        player = p
    }

    fun play(track: Track) = main.post {
        val p = ensure()
        if (_ui.value.track?.audio != track.audio) {
            p.setMediaItem(MediaItem.fromUri(Uri.fromFile(track.audio)))
            p.prepare()
            _ui.value = PlayerUi(track = track)
        }
        p.play()
    }

    /** Load a track paused, so the now-playing bar can offer it without auto-play. */
    fun load(track: Track) = main.post {
        if (_ui.value.track?.audio == track.audio) return@post
        val p = ensure()
        p.setMediaItem(MediaItem.fromUri(Uri.fromFile(track.audio)))
        p.prepare()
        p.pause()
        _ui.value = PlayerUi(track = track, durationMs = (track.seconds * 1000).toLong())
    }

    fun toggle() = main.post {
        val p = player ?: return@post
        if (p.isPlaying) p.pause() else p.play()
    }

    fun seekTo(ms: Long) = main.post { player?.seekTo(ms); main.post(ticker) }

    /** Stop and forget the current track (e.g. it was just deleted). */
    fun stop() = main.post {
        player?.run { stop(); clearMediaItems() }
        main.removeCallbacks(ticker)
        _ui.value = PlayerUi()
    }
}
