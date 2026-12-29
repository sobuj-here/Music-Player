package com.musicplayer.app.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.musicplayer.app.MusicPlayerApplication
import com.musicplayer.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

class MusicService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var playerA: ExoPlayer
    private lateinit var playerB: ExoPlayer
    private var activePlayer: ExoPlayer? = null
    private var standbyPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null

    private var crossfadeEnabled = false
    private var crossfadeDurationSec = 5
    private var gaplessEnabled = true
    private var skipSilenceEnabled = false
    private var pauseOnDisconnect = true

    private var crossfadeMonitorJob: Job? = null
    private var crossfadeTransitionJob: Job? = null
    private var gapPauseJob: Job? = null
    private var isCrossfading = false
    private var isGapPausing = false

    private val activePlayerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val current = activePlayer ?: return
            val sid = current.audioSessionId
            if (sid != C.AUDIO_SESSION_ID_UNSET && sid > 0) {
                notifyAudioSessionCreated(sid)
            }

            // If user explicitly turned Gapless OFF and Crossfade is OFF, apply a brief pause between tracks
            if (!gaplessEnabled && !crossfadeEnabled &&
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                current.playWhenReady && !isGapPausing && !isCrossfading
            ) {
                isGapPausing = true
                gapPauseJob?.cancel()
                gapPauseJob = serviceScope.launch {
                    try {
                        current.pause()
                        delay(350)
                        if (isActive && activePlayer == current) {
                            current.play()
                        }
                    } finally {
                        isGapPausing = false
                    }
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val current = activePlayer ?: return
            if (playbackState == Player.STATE_READY) {
                val sid = current.audioSessionId
                if (sid != C.AUDIO_SESSION_ID_UNSET && sid > 0) {
                    notifyAudioSessionCreated(sid)
                }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && isCrossfading) {
                abortCrossfade(keepCurrentSession = true)
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (isCrossfading && reason == Player.DISCONTINUITY_REASON_SEEK) {
                abortCrossfade(keepCurrentSession = true)
            }
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (isCrossfading && reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                abortCrossfade(keepCurrentSession = true)
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getActivity(this, 0, intent, flags)

        val sharedSessionId = try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val id = audioManager.generateAudioSessionId()
            if (id != AudioManager.ERROR && id > 0) id else C.AUDIO_SESSION_ID_UNSET
        } catch (e: Exception) {
            C.AUDIO_SESSION_ID_UNSET
        }

        playerA = createExoPlayer(sharedSessionId)
        playerB = createExoPlayer(sharedSessionId)
        activePlayer = playerA
        standbyPlayer = playerB

        attachAnalyticsAndListeners(playerA)
        attachAnalyticsAndListeners(playerB)
        playerA.addListener(activePlayerListener)

        val initialSessionId = playerA.audioSessionId
        if (initialSessionId != C.AUDIO_SESSION_ID_UNSET && initialSessionId > 0) {
            notifyAudioSessionCreated(initialSessionId)
        }

        mediaSession = MediaSession.Builder(this, playerA)
            .setSessionActivity(pendingIntent)
            .build()

        observePreferences()
        startCrossfadeMonitor()
    }

    @OptIn(UnstableApi::class)
    private fun createExoPlayer(sharedSessionId: Int): ExoPlayer {
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000,
                50_000,
                500,
                1_000
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        return ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setLoadControl(loadControl)
            .setHandleAudioBecomingNoisy(pauseOnDisconnect)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .apply {
                if (sharedSessionId != C.AUDIO_SESSION_ID_UNSET) {
                    try {
                        audioSessionId = sharedSessionId
                    } catch (_: Exception) {
                        // Fallback to default session allocation
                    }
                }
            }
    }

    @OptIn(UnstableApi::class)
    private fun attachAnalyticsAndListeners(exoPlayer: ExoPlayer) {
        exoPlayer.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioSessionIdChanged(
                eventTime: AnalyticsListener.EventTime,
                audioSessionId: Int
            ) {
                if (exoPlayer == activePlayer &&
                    audioSessionId != C.AUDIO_SESSION_ID_UNSET &&
                    audioSessionId > 0
                ) {
                    notifyAudioSessionCreated(audioSessionId)
                }
            }
        })
    }

    @OptIn(UnstableApi::class)
    private fun observePreferences() {
        val prefs = (applicationContext as? MusicPlayerApplication)?.preferencesRepository ?: return

        serviceScope.launch {
            prefs.crossfadeEnabledFlow.collect { enabled ->
                crossfadeEnabled = enabled
                if (!enabled && isCrossfading) {
                    abortCrossfade(keepCurrentSession = true)
                }
            }
        }

        serviceScope.launch {
            prefs.crossfadeDurationFlow.collect { sec ->
                crossfadeDurationSec = sec.coerceIn(1, 12)
            }
        }

        serviceScope.launch {
            prefs.gaplessPlaybackFlow.collect { enabled ->
                gaplessEnabled = enabled
            }
        }

        serviceScope.launch {
            prefs.skipSilenceFlow.collect { enabled ->
                skipSilenceEnabled = enabled
                playerA.skipSilenceEnabled = enabled
                playerB.skipSilenceEnabled = enabled
            }
        }

        serviceScope.launch {
            prefs.pauseOnDisconnectFlow.collect { enabled ->
                pauseOnDisconnect = enabled
                playerA.setHandleAudioBecomingNoisy(enabled)
                playerB.setHandleAudioBecomingNoisy(enabled)
            }
        }
    }

    private fun startCrossfadeMonitor() {
        crossfadeMonitorJob?.cancel()
        crossfadeMonitorJob = serviceScope.launch {
            while (isActive) {
                val current = activePlayer
                if (current != null &&
                    crossfadeEnabled &&
                    crossfadeDurationSec > 0 &&
                    !isCrossfading &&
                    current.isPlaying &&
                    current.repeatMode != Player.REPEAT_MODE_ONE &&
                    current.hasNextMediaItem()
                ) {
                    val duration = current.duration
                    val position = current.currentPosition
                    val fadeMs = crossfadeDurationSec * 1000L

                    if (duration != C.TIME_UNSET && duration > fadeMs * 2L + 1000L) {
                        val remaining = duration - position
                        if (remaining in 300L..fadeMs) {
                            beginCrossfade(current, remaining)
                        }
                    }
                }
                delay(150)
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun beginCrossfade(outgoing: ExoPlayer, remainingMs: Long) {
        val incoming = standbyPlayer ?: return
        val nextIndex = outgoing.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex == outgoing.currentMediaItemIndex) return
        val itemCount = outgoing.mediaItemCount
        if (nextIndex !in 0 until itemCount) return

        val items = (0 until itemCount).map { outgoing.getMediaItemAt(it) }
        val targetRepeatMode = outgoing.repeatMode
        val targetShuffleMode = outgoing.shuffleModeEnabled
        val targetParams = outgoing.playbackParameters

        isCrossfading = true
        crossfadeTransitionJob?.cancel()
        crossfadeTransitionJob = serviceScope.launch {
            var swappedSession = false
            try {
                incoming.stop()
                incoming.clearMediaItems()
                incoming.setMediaItems(items, nextIndex, 0L)
                incoming.repeatMode = targetRepeatMode
                incoming.shuffleModeEnabled = targetShuffleMode
                incoming.playbackParameters = targetParams
                incoming.skipSilenceEnabled = skipSilenceEnabled
                incoming.setHandleAudioBecomingNoisy(pauseOnDisconnect)
                incoming.volume = 0f
                incoming.prepare()
                incoming.play()

                // Wait briefly for incoming player to become ready
                val readyDeadline = SystemClock.elapsedRealtime() + 800L
                while (isActive && isCrossfading &&
                    incoming.playbackState != Player.STATE_READY &&
                    SystemClock.elapsedRealtime() < readyDeadline
                ) {
                    delay(25)
                }

                val fadeDuration = remainingMs.coerceIn(500L, crossfadeDurationSec * 1000L)
                val fadeStart = SystemClock.elapsedRealtime()

                while (isActive && isCrossfading) {
                    val elapsed = SystemClock.elapsedRealtime() - fadeStart
                    val progress = (elapsed.toFloat() / fadeDuration.toFloat()).coerceIn(0f, 1f)
                    val angle = progress * (Math.PI / 2.0)

                    outgoing.volume = cos(angle).toFloat().coerceIn(0f, 1f)
                    incoming.volume = sin(angle).toFloat().coerceIn(0f, 1f)

                    if (!swappedSession && progress >= 0.45f) {
                        swapMediaSessionTo(incoming, outgoing)
                        swappedSession = true
                    }

                    if (progress >= 1f) break
                    delay(40)
                }

                if (isCrossfading) {
                    if (!swappedSession) {
                        swapMediaSessionTo(incoming, outgoing)
                    }
                    incoming.volume = 1f
                    outgoing.pause()
                    outgoing.stop()
                    outgoing.clearMediaItems()
                    outgoing.volume = 1f
                    activePlayer = incoming
                    standbyPlayer = outgoing
                    val sid = incoming.audioSessionId
                    if (sid != C.AUDIO_SESSION_ID_UNSET && sid > 0) {
                        notifyAudioSessionCreated(sid)
                    }
                }
            } finally {
                isCrossfading = false
            }
        }
    }

    private fun swapMediaSessionTo(newActive: ExoPlayer, oldActive: ExoPlayer) {
        oldActive.removeListener(activePlayerListener)
        newActive.addListener(activePlayerListener)
        activePlayer = newActive
        standbyPlayer = oldActive
        mediaSession?.player = newActive
    }

    private fun abortCrossfade(keepCurrentSession: Boolean) {
        isCrossfading = false
        crossfadeTransitionJob?.cancel()
        crossfadeTransitionJob = null

        val sessionPlayer = mediaSession?.player as? ExoPlayer ?: activePlayer ?: playerA
        val otherPlayer = if (sessionPlayer == playerA) playerB else playerA

        if (keepCurrentSession) {
            otherPlayer.pause()
            otherPlayer.stop()
            otherPlayer.clearMediaItems()
            otherPlayer.volume = 1f

            sessionPlayer.volume = 1f
            activePlayer = sessionPlayer
            standbyPlayer = otherPlayer
        }
    }

    private fun notifyAudioSessionCreated(audioSessionId: Int) {
        try {
            val app = applicationContext as? MusicPlayerApplication
            app?.playerConnection?.onAudioSessionCreated(audioSessionId)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val current = activePlayer
        if (current != null && !current.isPlaying) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        crossfadeMonitorJob?.cancel()
        crossfadeTransitionJob?.cancel()
        gapPauseJob?.cancel()
        serviceScope.cancel()

        try {
            val app = applicationContext as? MusicPlayerApplication
            app?.playerConnection?.onAudioSessionReleased()
        } catch (e: Exception) {
            e.printStackTrace()
        }

        playerA.removeListener(activePlayerListener)
        playerB.removeListener(activePlayerListener)

        mediaSession?.release()
        mediaSession = null

        playerA.release()
        playerB.release()
        activePlayer = null
        standbyPlayer = null
        super.onDestroy()
    }
}
