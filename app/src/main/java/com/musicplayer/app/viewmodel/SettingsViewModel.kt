package com.musicplayer.app.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.musicplayer.app.BuildConfig
import com.musicplayer.app.MusicPlayerApplication
import com.musicplayer.app.data.repository.LibraryStats
import com.musicplayer.app.player.SleepTimerState
import com.musicplayer.app.settings.BackupManager
import com.musicplayer.app.settings.GitHubUpdateChecker
import com.musicplayer.app.settings.ReleaseUpdateInfo
import com.musicplayer.app.settings.UpdateCheckResult
import com.musicplayer.app.util.PermissionUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as MusicPlayerApplication
    private val preferences = app.preferencesRepository
    private val repository = app.musicRepository
    val sleepTimerManager = app.playerConnection.sleepTimerManager

    private val _messageEvents = MutableSharedFlow<String>()
    val messageEvents: SharedFlow<String> = _messageEvents.asSharedFlow()

    private val _availableUpdate = MutableStateFlow<ReleaseUpdateInfo?>(null)
    val availableUpdate: StateFlow<ReleaseUpdateInfo?> = _availableUpdate.asStateFlow()

    private val _isCheckingUpdate = MutableStateFlow(false)
    val isCheckingUpdate: StateFlow<Boolean> = _isCheckingUpdate.asStateFlow()

    private var hasDismissedUpdateThisSession = false

    val themeMode: StateFlow<String> = preferences.themeModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "SYSTEM")

    val accentColorIndex: StateFlow<Int> = preferences.accentColorFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val dynamicThemeEnabled: StateFlow<Boolean> = preferences.dynamicThemeEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val resumePlayback: StateFlow<Boolean> = preferences.resumePlaybackFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val gaplessPlayback: StateFlow<Boolean> = preferences.gaplessPlaybackFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val crossfadeEnabled: StateFlow<Boolean> = preferences.crossfadeEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val crossfadeDuration: StateFlow<Int> = preferences.crossfadeDurationFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 5)

    val skipSilence: StateFlow<Boolean> = preferences.skipSilenceFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val pauseOnDisconnect: StateFlow<Boolean> = preferences.pauseOnDisconnectFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val rememberPosition: StateFlow<Boolean> = preferences.rememberPositionFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val hideShortAudio: StateFlow<Boolean> = preferences.hideShortAudioFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val notificationArtwork: StateFlow<Boolean> = preferences.notificationArtworkFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val autoUpdateCheckEnabled: StateFlow<Boolean> = preferences.autoUpdateCheckFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val batteryPromptShown: StateFlow<Boolean> = preferences.batteryPromptShownFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val excludedFolders: StateFlow<Set<String>> = preferences.excludedFoldersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val libraryStats: StateFlow<LibraryStats> = repository.libraryStats

    val sleepTimerState: StateFlow<SleepTimerState> = sleepTimerManager.state

    fun setThemeMode(mode: String) {
        viewModelScope.launch { preferences.setThemeMode(mode) }
    }

    fun setAccentColorIndex(index: Int) {
        viewModelScope.launch { preferences.setAccentColorIndex(index) }
    }

    fun setDynamicThemeEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setDynamicThemeEnabled(enabled) }
    }

    fun setResumePlayback(enabled: Boolean) {
        viewModelScope.launch { preferences.setResumePlayback(enabled) }
    }

    fun setGaplessPlayback(enabled: Boolean) {
        viewModelScope.launch { preferences.setGaplessPlayback(enabled) }
    }

    fun setCrossfadeEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setCrossfadeEnabled(enabled) }
    }

    fun setCrossfadeDuration(seconds: Int) {
        viewModelScope.launch { preferences.setCrossfadeDuration(seconds.coerceIn(1, 12)) }
    }

    fun setSkipSilence(enabled: Boolean) {
        viewModelScope.launch { preferences.setSkipSilence(enabled) }
    }

    fun setPauseOnDisconnect(enabled: Boolean) {
        viewModelScope.launch { preferences.setPauseOnDisconnect(enabled) }
    }

    fun setRememberPosition(enabled: Boolean) {
        viewModelScope.launch { preferences.setRememberPosition(enabled) }
    }

    fun setHideShortAudio(enabled: Boolean) {
        viewModelScope.launch { preferences.setHideShortAudio(enabled) }
    }

    fun setNotificationArtwork(enabled: Boolean) {
        viewModelScope.launch { preferences.setNotificationArtwork(enabled) }
    }

    fun setAutoUpdateCheckEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoUpdateCheckEnabled(enabled) }
    }

    fun markBatteryPromptShown() {
        viewModelScope.launch { preferences.setBatteryPromptShown(true) }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            repository.refreshLibrary()
            _messageEvents.emit("Music library refreshed.")
        }
    }

    fun clearListeningHistory() {
        viewModelScope.launch {
            repository.clearHistory()
            _messageEvents.emit("Listening history cleared.")
        }
    }

    fun exportPlaylists(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val file = BackupManager.exportPlaylists(context, app.database)
                _messageEvents.emit("Playlists exported to ${file.name}")
            } catch (e: Exception) {
                _messageEvents.emit("Failed to export playlists: ${e.message}")
            }
        }
    }

    fun requestBatteryUnrestricted(context: Context) {
        if (PermissionUtil.isIgnoringBatteryOptimizations(context)) {
            viewModelScope.launch {
                _messageEvents.emit("Unrestricted battery access is already enabled.")
            }
            return
        }
        val launched = PermissionUtil.requestIgnoreBatteryOptimizations(context)
        if (!launched) {
            viewModelScope.launch {
                _messageEvents.emit("Unable to open battery optimization settings.")
            }
        }
    }

    fun checkForUpdates(context: Context, isManual: Boolean) {
        if (_isCheckingUpdate.value) return
        if (!isManual && hasDismissedUpdateThisSession) return
        viewModelScope.launch {
            if (!isManual) {
                val enabled = preferences.autoUpdateCheckFlow.first()
                if (!enabled) return@launch
            }
            _isCheckingUpdate.value = true
            try {
                when (val result = GitHubUpdateChecker.checkForUpdates(context)) {
                    is UpdateCheckResult.UpdateAvailable -> {
                        _availableUpdate.value = result.info
                    }
                    is UpdateCheckResult.UpToDate -> {
                        if (isManual) {
                            _messageEvents.emit("You are using the latest version (v${BuildConfig.VERSION_NAME}).")
                        }
                    }
                    is UpdateCheckResult.NoNetwork -> {
                        if (isManual) {
                            _messageEvents.emit("No internet connection available.")
                        }
                    }
                    is UpdateCheckResult.Error -> {
                        if (isManual) {
                            _messageEvents.emit(result.message)
                        }
                    }
                }
            } finally {
                _isCheckingUpdate.value = false
            }
        }
    }

    fun dismissUpdateForSession() {
        hasDismissedUpdateThisSession = true
        _availableUpdate.value = null
    }

    fun openUpdateLink(context: Context, info: ReleaseUpdateInfo) {
        _availableUpdate.value = null
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(info.releasePageUrl)).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(fallback)
            } catch (_: Exception) {
                viewModelScope.launch {
                    _messageEvents.emit("Could not open browser.")
                }
            }
        }
    }

    fun startSleepTimer(minutes: Int) {
        sleepTimerManager.startTimer(minutes)
    }

    fun startEndOfTrackTimer() {
        sleepTimerManager.startEndOfTrackTimer()
    }

    fun cancelSleepTimer() {
        sleepTimerManager.cancelTimer()
    }
}
