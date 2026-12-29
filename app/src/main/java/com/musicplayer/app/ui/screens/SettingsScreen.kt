package com.musicplayer.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.musicplayer.app.BuildConfig
import com.musicplayer.app.settings.UpdateConfig
import com.musicplayer.app.ui.theme.AccentPalettes
import com.musicplayer.app.util.FileUtil
import com.musicplayer.app.util.PermissionUtil
import com.musicplayer.app.util.TimeFormatter
import com.musicplayer.app.viewmodel.SettingsViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settingsViewModel: SettingsViewModel,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenDuplicateDetector: () -> Unit,
    onOpenMusicStats: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val themeMode by settingsViewModel.themeMode.collectAsState()
    val accentColorIndex by settingsViewModel.accentColorIndex.collectAsState()
    val dynamicThemeEnabled by settingsViewModel.dynamicThemeEnabled.collectAsState()
    val resumePlayback by settingsViewModel.resumePlayback.collectAsState()
    val gaplessPlayback by settingsViewModel.gaplessPlayback.collectAsState()
    val crossfadeEnabled by settingsViewModel.crossfadeEnabled.collectAsState()
    val crossfadeDuration by settingsViewModel.crossfadeDuration.collectAsState()
    val skipSilence by settingsViewModel.skipSilence.collectAsState()
    val pauseOnDisconnect by settingsViewModel.pauseOnDisconnect.collectAsState()
    val rememberPosition by settingsViewModel.rememberPosition.collectAsState()
    val hideShortAudio by settingsViewModel.hideShortAudio.collectAsState()
    val notificationArtwork by settingsViewModel.notificationArtwork.collectAsState()
    val autoUpdateCheckEnabled by settingsViewModel.autoUpdateCheckEnabled.collectAsState()
    val isCheckingUpdate by settingsViewModel.isCheckingUpdate.collectAsState()
    val libraryStats by settingsViewModel.libraryStats.collectAsState()

    var isBatteryUnrestricted by remember {
        mutableStateOf(PermissionUtil.isIgnoringBatteryOptimizations(context))
    }

    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isBatteryUnrestricted = PermissionUtil.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        settingsViewModel.messageEvents.collect { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // 1. APPEARANCE
            SettingsSectionHeader("Appearance")

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Theme Mode",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("SYSTEM" to "System", "DARK" to "Dark", "LIGHT" to "Light").forEach { (mode, label) ->
                            FilterChip(
                                selected = themeMode == mode,
                                onClick = { settingsViewModel.setThemeMode(mode) },
                                label = { Text(label) },
                                leadingIcon = if (themeMode == mode) {
                                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else null
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "Accent Color",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        AccentPalettes.forEachIndexed { index, palette ->
                            val isSelected = accentColorIndex == index
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(palette.primary)
                                    .clickable { settingsViewModel.setAccentColorIndex(index) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.background,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                    }

                    SettingsDivider()

                    SettingsToggleRow(
                        title = "Dynamic Player Colors",
                        subtitle = "Match Now Playing background and controls to album artwork",
                        checked = dynamicThemeEnabled,
                        onCheckedChange = { settingsViewModel.setDynamicThemeEnabled(it) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 2. PLAYBACK
            SettingsSectionHeader("Playback")

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SettingsToggleRow(
                        title = "Resume Playback",
                        subtitle = "Restore last played track and queue when opening the app",
                        checked = resumePlayback,
                        onCheckedChange = { settingsViewModel.setResumePlayback(it) }
                    )

                    SettingsDivider()

                    SettingsToggleRow(
                        title = "Remember Playback Position",
                        subtitle = "Continue paused songs from the last saved position",
                        checked = rememberPosition,
                        onCheckedChange = { settingsViewModel.setRememberPosition(it) }
                    )

                    SettingsDivider()

                    SettingsToggleRow(
                        title = "Pause on Headphone Disconnect",
                        subtitle = "Pause audio automatically when headphones or Bluetooth disconnect",
                        checked = pauseOnDisconnect,
                        onCheckedChange = { settingsViewModel.setPauseOnDisconnect(it) }
                    )

                    SettingsDivider()

                    SettingsToggleRow(
                        title = "Gapless Playback",
                        subtitle = "Play consecutive tracks without silent pauses between them",
                        checked = gaplessPlayback,
                        onCheckedChange = { settingsViewModel.setGaplessPlayback(it) }
                    )

                    SettingsDivider()

                    SettingsToggleRow(
                        title = "Crossfade",
                        subtitle = "Fade out the current song as the next song fades in",
                        checked = crossfadeEnabled,
                        onCheckedChange = { settingsViewModel.setCrossfadeEnabled(it) }
                    )

                    if (crossfadeEnabled) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Crossfade Duration",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${crossfadeDuration}s",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = crossfadeDuration.toFloat(),
                            onValueChange = { settingsViewModel.setCrossfadeDuration(it.roundToInt()) },
                            valueRange = 1f..12f,
                            steps = 10
                        )
                    }

                    SettingsDivider()

                    SettingsToggleRow(
                        title = "Skip Silence",
                        subtitle = "Detect and skip silent sections during playback",
                        checked = skipSilence,
                        onCheckedChange = { settingsViewModel.setSkipSilence(it) }
                    )

                    SettingsDivider()

                    SettingsClickableRow(
                        title = "Equalizer",
                        subtitle = "Adjust frequency bands, presets, bass boost, and virtualizer",
                        icon = Icons.Default.GraphicEq,
                        onClick = onOpenEqualizer
                    )

                    SettingsDivider()

                    SettingsClickableRow(
                        title = "Sleep Timer",
                        subtitle = "Stop playback automatically after a set duration",
                        icon = Icons.Default.Timer,
                        onClick = onOpenSleepTimer
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 3. BACKGROUND PLAYBACK
            SettingsSectionHeader("Background Playback")

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Background Service",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Runs as a foreground media service when the screen is off",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    SettingsDivider()

                    SettingsClickableRow(
                        title = if (isBatteryUnrestricted) "Battery Usage: Unrestricted" else "Allow Unrestricted Battery",
                        subtitle = if (isBatteryUnrestricted) {
                            "Background playback is exempt from battery optimization"
                        } else {
                            "Tap to grant unrestricted battery permission directly so playback is not stopped"
                        },
                        icon = Icons.Default.BatteryChargingFull,
                        onClick = { settingsViewModel.requestBatteryUnrestricted(context) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 4. MUSIC LIBRARY
            SettingsSectionHeader("Music Library")

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SettingsClickableRow(
                        title = "Scan & Refresh Library",
                        subtitle = "Scan device storage for new or updated audio files",
                        icon = Icons.Default.Refresh,
                        onClick = { settingsViewModel.refreshLibrary() }
                    )

                    SettingsDivider()

                    SettingsClickableRow(
                        title = "Duplicate Music Detector",
                        subtitle = "Find and clean duplicate songs across folders",
                        icon = Icons.Default.ContentCopy,
                        onClick = onOpenDuplicateDetector
                    )

                    SettingsDivider()

                    SettingsClickableRow(
                        title = "Music Statistics",
                        subtitle = "View most played songs, play counts, and listening time",
                        icon = Icons.Default.BarChart,
                        onClick = onOpenMusicStats
                    )

                    SettingsDivider()

                    SettingsToggleRow(
                        title = "Hide Short Audio Files",
                        subtitle = "Exclude recordings and alerts shorter than 30 seconds",
                        checked = hideShortAudio,
                        onCheckedChange = { settingsViewModel.setHideShortAudio(it) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 5. NOTIFICATIONS
            SettingsSectionHeader("Notifications")

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SettingsToggleRow(
                        title = "Show Album Artwork",
                        subtitle = "Display album cover on the media notification and lock screen",
                        checked = notificationArtwork,
                        onCheckedChange = { settingsViewModel.setNotificationArtwork(it) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 6. STORAGE & BACKUP
            SettingsSectionHeader("Storage & Backup")

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Storage,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Library Summary",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${libraryStats.totalSongs} songs • ${FileUtil.formatFileSize(libraryStats.totalSizeBytes)} • ${TimeFormatter.formatDuration(libraryStats.totalDurationMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    SettingsDivider()

                    SettingsClickableRow(
                        title = "Export Playlists",
                        subtitle = "Save playlists as a JSON file in app storage",
                        icon = Icons.Default.Download,
                        onClick = { settingsViewModel.exportPlaylists(context) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 7. PRIVACY
            SettingsSectionHeader("Privacy")

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Local Storage",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Music files, playlists, and listening data remain on your device. Network access is used only to check for app updates on GitHub.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    SettingsDivider()

                    SettingsClickableRow(
                        title = "Clear Listening History",
                        subtitle = "Remove all tracks from the Recently Played list",
                        icon = Icons.Default.Delete,
                        onClick = { showClearHistoryDialog = true }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 8. ABOUT
            SettingsSectionHeader("About")

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Music Player",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Version ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Local audio player for Android.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    SettingsDivider()

                    SettingsClickableRow(
                        title = "Check for Updates",
                        subtitle = if (isCheckingUpdate) {
                            "Checking GitHub releases..."
                        } else {
                            "Check for a newer version on GitHub"
                        },
                        icon = Icons.Default.SystemUpdate,
                        onClick = { settingsViewModel.checkForUpdates(context, isManual = true) }
                    )

                    SettingsDivider()

                    SettingsToggleRow(
                        title = "Auto-Check Updates",
                        subtitle = "Check for new releases automatically when online",
                        checked = autoUpdateCheckEnabled,
                        onCheckedChange = { settingsViewModel.setAutoUpdateCheckEnabled(it) }
                    )

                    SettingsDivider()

                    SettingsClickableRow(
                        title = "Source Code Repository",
                        subtitle = "github.com/${UpdateConfig.GITHUB_OWNER}/${UpdateConfig.GITHUB_REPO}",
                        icon = Icons.Default.Public,
                        onClick = {
                            try {
                                val repoIntent = Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(UpdateConfig.REPOSITORY_URL)
                                ).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                }
                                context.startActivity(repoIntent)
                            } catch (_: Exception) {
                                Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )

                    SettingsDivider()

                    SettingsClickableRow(
                        title = "Open Source Licenses",
                        subtitle = "Third-party libraries and licenses",
                        icon = Icons.Default.Info,
                        onClick = { showLicensesDialog = true }
                    )

                    SettingsDivider()

                    SettingsClickableRow(
                        title = "Privacy Policy",
                        subtitle = "How app data is stored on your device",
                        icon = Icons.Default.Security,
                        onClick = { showPrivacyDialog = true }
                    )
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }

        if (showClearHistoryDialog) {
            AlertDialog(
                onDismissRequest = { showClearHistoryDialog = false },
                title = { Text("Clear Listening History") },
                text = { Text("Remove all items from your recently played history? This cannot be undone.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            settingsViewModel.clearListeningHistory()
                            showClearHistoryDialog = false
                        }
                    ) {
                        Text("Clear", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showClearHistoryDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        if (showLicensesDialog) {
            AlertDialog(
                onDismissRequest = { showLicensesDialog = false },
                title = { Text("Open Source Licenses") },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            text = "Music Player is licensed under the MIT License.\n\n" +
                                    "Libraries used:\n" +
                                    "• AndroidX Media3 (Apache 2.0)\n" +
                                    "• Jetpack Compose (Apache 2.0)\n" +
                                    "• AndroidX Room & DataStore (Apache 2.0)\n" +
                                    "• AndroidX Palette (Apache 2.0)\n" +
                                    "• Coil (Apache 2.0)\n" +
                                    "• JAudioTagger (LGPL)\n" +
                                    "• Kotlin Standard Library (Apache 2.0)",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showLicensesDialog = false }) {
                        Text("Close")
                    }
                }
            )
        }

        if (showPrivacyDialog) {
            AlertDialog(
                onDismissRequest = { showPrivacyDialog = false },
                title = { Text("Privacy Policy") },
                text = {
                    Text(
                        text = "Music Player stores all audio metadata, playlists, favorites, and listening statistics locally on your device. " +
                                "It contains no ads, analytics, or tracking SDKs.\n\n" +
                                "Network access is used only to query the configured GitHub repository for newer release versions when update checking is enabled.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                confirmButton = {
                    TextButton(onClick = { showPrivacyDialog = false }) {
                        Text("Close")
                    }
                }
            )
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
    )
}

@Composable
private fun SettingsDivider() {
    Spacer(modifier = Modifier.height(12.dp))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    )
    Spacer(modifier = Modifier.height(12.dp))
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun SettingsClickableRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
