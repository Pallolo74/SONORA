package com.sonora.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Timer di spegnimento. Vive nel processo del servizio di riproduzione,
 * quindi continua anche con lo schermo spento.
 * Modalità: 0 = spento, -1 = a fine brano, altrimenti i minuti scelti.
 */
object SleepTimer {
    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var endAt = 0L

    private val _mode = MutableStateFlow(0)
    val mode: StateFlow<Int> = _mode.asStateFlow()

    private val _remainingMs = MutableStateFlow(0L)
    val remainingMs: StateFlow<Long> = _remainingMs.asStateFlow()

    private val tick = object : Runnable {
        override fun run() {
            val left = endAt - SystemClock.elapsedRealtime()
            if (left <= 0) {
                fadeOutAndPause()
            } else {
                _remainingMs.value = left
                main.postDelayed(this, 500)
            }
        }
    }

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady &&
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                _mode.value == -1
            ) {
                cancel()
            }
        }
    }

    fun attach(p: ExoPlayer) {
        player = p
        p.addListener(listener)
    }

    fun detach() {
        cancel()
        player?.removeListener(listener)
        player = null
    }

    fun setMinutes(minutes: Int) {
        cancel()
        _mode.value = minutes
        endAt = SystemClock.elapsedRealtime() + minutes * 60_000L
        _remainingMs.value = minutes * 60_000L
        main.post(tick)
    }

    fun setEndOfTrack() {
        cancel()
        _mode.value = -1
        player?.pauseAtEndOfMediaItems = true
    }

    fun cancel() {
        main.removeCallbacks(tick)
        main.removeCallbacksAndMessages(FADE)
        player?.let {
            it.pauseAtEndOfMediaItems = false
            it.volume = 1f
        }
        _mode.value = 0
        _remainingMs.value = 0L
    }

    private val FADE = Any()

    private fun fadeOutAndPause() {
        main.removeCallbacks(tick)
        val p = player
        if (p == null) {
            cancel()
            return
        }
        _remainingMs.value = 0L
        var step = 0
        val steps = 10
        val fade = object : Runnable {
            override fun run() {
                step++
                if (step >= steps) {
                    p.pause()
                    cancel()
                } else {
                    p.volume = 1f - step.toFloat() / steps
                    main.postAtTime(this, FADE, SystemClock.uptimeMillis() + 400)
                }
            }
        }
        main.postAtTime(fade, FADE, SystemClock.uptimeMillis() + 400)
    }
}
