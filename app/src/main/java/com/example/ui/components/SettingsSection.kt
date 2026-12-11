package com.example.ui.components

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.ads.EpisodeAdCadence
import com.example.ads.InterstitialAdStatus
import com.example.ads.LocalInterstitialAdManager
import com.example.data.AppWallpaperStorage
import com.example.model.AnimeProvider
import com.example.model.AppColorTheme
import com.example.model.CloudSyncState
import com.example.model.UserPreferences
import com.example.model.UserProfile
import com.example.notifications.DeepLinkIntentHelper
import com.example.notifications.PremiereAlertScheduler
import com.example.tvcast.LocalTvCastController
import com.example.tvcast.TvCastUiState
import com.example.widget.KitsuneHomeWidgetProvider
import com.example.widget.WidgetSnapshotStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsSectionContent(
    preferences: UserPreferences,
    cloudSyncState: CloudSyncState,
    activeProfile: UserProfile,
    selectedProvider: AnimeProvider,
    onSelectProvider: (AnimeProvider) -> Unit,
    onToggleAutoPlayNext: (Boolean) -> Unit,
    onToggleAutoSkipOpening: (Boolean) -> Unit,
    onTogglePremiereAlerts: (Boolean) -> Unit,
    onToggleDownloadsWifiOnly: (Boolean) -> Unit,
    onSelectColorTheme: (AppColorTheme) -> Unit,
    onToggleAmoledBlack: (Boolean) -> Unit,
    onSetAppWallpaper: (String) -> Unit,
    onSetAppWallpaperDimAlpha: (Float) -> Unit,
    onSyncCloudNow: () -> Unit,
    onOpenTvCast: () -> Unit,
    onOpenProfileSwitcher: () -> Unit,
    onOpenConnectionConfig: () -> Unit,
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val tvCastController = LocalTvCastController.current
    val tvCastState by (tvCastController?.uiState ?: remember { MutableStateFlow(TvCastUiState()) })
        .collectAsStateWithLifecycle()
    var authBusy by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    var expandedCategory by rememberSaveable { mutableStateOf<String?>("servers") }
    var isImportingWallpaper by remember { mutableStateOf(false) }
    val wallpaperImportError = stringResource(R.string.settings_wallpaper_import_error)

    val wallpaperPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            isImportingWallpaper = true
            val importedPath = AppWallpaperStorage.importFromUri(context, uri)
            isImportingWallpaper = false
            if (importedPath != null) {
                onSetAppWallpaper(importedPath)
            } else {
                Toast.makeText(context, wallpaperImportError, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onTogglePremiereAlerts(true)
            PremiereAlertScheduler.schedulePeriodic(context)
        } else {
            onTogglePremiereAlerts(false)
            Toast.makeText(
                context,
                context.getString(R.string.settings_premiere_permission_denied),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val activity = context as? android.app.Activity
    val bottomDockPadding = LocalBottomDockPadding.current

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .padding(bottom = bottomDockPadding + 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Quick-Access Action Tiles (Cast TV, Solo Wi-Fi, AMOLED)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SettingsQuickTile(
                    label = if (tvCastState.isPresentationShowing) "TV activa" else "Enviar TV",
                    icon = if (tvCastState.isPresentationShowing) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                    active = tvCastState.isPresentationShowing,
                    accentColor = MaterialTheme.colorScheme.secondary,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenTvCast()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_quick_cast")
                )
                SettingsQuickTile(
                    label = "Solo Wi-Fi",
                    icon = Icons.Rounded.Wifi,
                    active = preferences.downloadsWifiOnly,
                    accentColor = MaterialTheme.colorScheme.primary,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleDownloadsWifiOnly(!preferences.downloadsWifiOnly)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_quick_wifi")
                )
                SettingsQuickTile(
                    label = "AMOLED",
                    icon = Icons.Rounded.DarkMode,
                    active = preferences.amoledBlack,
                    accentColor = Color(preferences.colorTheme.primaryHex),
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleAmoledBlack(!preferences.amoledBlack)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("settings_quick_amoled")
                )
            }

            // Category quick-jump pill bar
            val categoryTabs = remember {
                listOf(
                    "servers" to R.string.settings_servers_title,
                    "appearance" to R.string.settings_category_appearance,
                    "playback" to R.string.settings_category_playback,
                    "downloads" to R.string.settings_category_downloads,
                    "account" to R.string.settings_category_account
                )
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(categoryTabs, key = { it.first }) { (key, labelRes) ->
                    val isSelected = expandedCategory == key
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            expandedCategory = if (isSelected) null else key
                        },
                        label = {
                            Text(
                                text = stringResource(labelRes),
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("settings_tab_$key")
                    )
                }
            }

            // 0. Servidores y proveedores (Principal + Secundarios JKAnime & LatAnime)
            SettingsCategoryCard(
                title = stringResource(R.string.settings_servers_title),
                summary = "${selectedProvider.displayName} · ${selectedProvider.audioTypeLabel()}",
                icon = Icons.Rounded.Dns,
                accentColor = MaterialTheme.colorScheme.primary,
                expanded = expandedCategory == "servers",
                onToggle = {
                    expandedCategory = if (expandedCategory == "servers") null else "servers"
                },
                testTag = "settings_category_servers"
            ) {
                Text(
                    text = stringResource(R.string.settings_servers_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val providerRows = remember {
                    listOf(
                        Triple(
                            AnimeProvider.ANIMEGRATIS,
                            R.string.settings_server_primary_badge,
                            R.string.provider_animegratis_desc
                        ),
                        Triple(
                            AnimeProvider.JKANIME,
                            R.string.settings_server_secondary_badge,
                            R.string.provider_jkanime_desc
                        ),
                        Triple(
                            AnimeProvider.LATANIME,
                            R.string.settings_server_secondary_badge,
                            R.string.provider_latanime_desc
                        )
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    providerRows.forEach { (provider, roleBadgeRes, descRes) ->
                        val isSelected = selectedProvider == provider
                        val isPrimary = provider == AnimeProvider.ANIMEGRATIS
                        val itemAccent = when (provider) {
                            AnimeProvider.ANIMEGRATIS -> MaterialTheme.colorScheme.primary
                            AnimeProvider.JKANIME -> MaterialTheme.colorScheme.secondary
                            AnimeProvider.LATANIME -> Color(0xFFF59E0B)
                        }
                        val icon = when (provider) {
                            AnimeProvider.ANIMEGRATIS -> Icons.Rounded.AutoAwesome
                            AnimeProvider.JKANIME -> Icons.Rounded.Subtitles
                            AnimeProvider.LATANIME -> Icons.Rounded.Translate
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) {
                                itemAccent.copy(alpha = 0.16f)
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
                            },
                            border = BorderStroke(
                                width = if (isSelected) 1.4.dp else 1.dp,
                                color = if (isSelected) itemAccent else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectProvider(provider)
                                }
                                .testTag("settings_server_${provider.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = itemAccent.copy(alpha = 0.20f),
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = provider.displayName,
                                            tint = itemAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = provider.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = if (isPrimary) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            }
                                        ) {
                                            Text(
                                                text = stringResource(roleBadgeRes),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isPrimary) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = stringResource(descRes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Activo",
                                        tint = itemAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 1. Reproducción
            val playbackSummary = remember(
                preferences.autoPlayNext,
                preferences.autoSkipOpening,
                tvCastState.isPresentationShowing,
                selectedProvider
            ) {
                buildList {
                    add(if (preferences.autoPlayNext) "Auto-siguiente" else "Manual")
                    if (preferences.autoSkipOpening) add("Saltar intro")
                    if (tvCastState.isPresentationShowing) add("TV conectada")
                    add(selectedProvider.shortLabel)
                }.joinToString(" · ")
            }
            SettingsCategoryCard(
                title = stringResource(R.string.settings_category_playback),
                summary = playbackSummary,
                icon = Icons.Rounded.PlayArrow,
                accentColor = MaterialTheme.colorScheme.primary,
                expanded = expandedCategory == "playback",
                onToggle = {
                    expandedCategory = if (expandedCategory == "playback") null else "playback"
                },
                testTag = "settings_category_playback"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_auto_next_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.settings_auto_next_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = preferences.autoPlayNext,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleAutoPlayNext(it)
                        },
                        modifier = Modifier.testTag("settings_auto_next_switch")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_auto_skip_op_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.settings_auto_skip_op_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = preferences.autoSkipOpening,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleAutoSkipOpening(it)
                        },
                        modifier = Modifier.testTag("settings_auto_skip_switch")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (tvCastState.isPresentationShowing) {
                            Icons.Rounded.CastConnected
                        } else {
                            Icons.Rounded.Cast
                        },
                        contentDescription = null,
                        tint = if (tvCastState.isPresentationShowing) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.cast_tv_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (tvCastState.isPresentationShowing) {
                                stringResource(R.string.cast_tv_connected_logo)
                            } else {
                                stringResource(R.string.cast_tv_not_connected_title)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (tvCastState.isPresentationShowing) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    if (tvCastState.activeDisplay != null && tvCastController != null) {
                        Switch(
                            checked = tvCastState.isSharingEnabled,
                            onCheckedChange = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                tvCastController.setSharingEnabled(it)
                            },
                            modifier = Modifier.testTag("settings_tv_cast_switch")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenTvCast,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("settings_tv_cast_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tv,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.cast_tv_connect_button),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenConnectionConfig,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("settings_connection_button")
                    ) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Conexión de red",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 2. Descargas
            val downloadsSummary = remember(preferences.downloadsWifiOnly, preferences.premiereAlertsEnabled) {
                buildString {
                    append(if (preferences.downloadsWifiOnly) "Solo Wi-Fi" else "Wi-Fi y datos")
                    append(" · ")
                    append(if (preferences.premiereAlertsEnabled) "Alertas activas" else "Alertas desactivadas")
                }
            }
            SettingsCategoryCard(
                title = stringResource(R.string.settings_category_downloads),
                summary = downloadsSummary,
                icon = Icons.Rounded.Download,
                accentColor = MaterialTheme.colorScheme.secondary,
                expanded = expandedCategory == "downloads",
                onToggle = {
                    expandedCategory = if (expandedCategory == "downloads") null else "downloads"
                },
                testTag = "settings_category_downloads"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_wifi_downloads_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.settings_wifi_downloads_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = preferences.downloadsWifiOnly,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleDownloadsWifiOnly(it)
                        },
                        modifier = Modifier.testTag("settings_wifi_downloads_switch")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_premiere_alerts_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.settings_premiere_alerts_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = preferences.premiereAlertsEnabled,
                        onCheckedChange = { wantEnabled ->
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (!wantEnabled) {
                                onTogglePremiereAlerts(false)
                                PremiereAlertScheduler.cancelPeriodic(context)
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                onTogglePremiereAlerts(true)
                                PremiereAlertScheduler.schedulePeriodic(context)
                            }
                        },
                        modifier = Modifier.testTag("settings_premiere_alerts_switch")
                    )
                }

                OutlinedButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            PremiereAlertScheduler.triggerImmediateCheck(context)
                            Toast.makeText(
                                context,
                                context.getString(R.string.settings_premiere_check_queued),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_check_premieres_now")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.settings_check_premieres_now))
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                var cacheBytes by remember { mutableStateOf<Long?>(null) }
                var offlineBytes by remember { mutableStateOf<Long?>(null) }
                var isClearingCache by remember { mutableStateOf(false) }

                LaunchedEffect(expandedCategory) {
                    if (expandedCategory == "downloads") {
                        val (cSize, oSize) = withContext(Dispatchers.IO) {
                            val dirSize = context.cacheDir?.walkTopDown()
                                ?.filter { it.isFile }
                                ?.sumOf { it.length() } ?: 0L
                            val offlineDir = File(context.applicationContext.filesDir, "kitsune_offline_media")
                            val offSize = if (offlineDir.exists()) {
                                offlineDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                            } else 0L
                            dirSize to offSize
                        }
                        cacheBytes = cSize
                        offlineBytes = oSize
                    }
                }

                fun formatStorageSize(bytes: Long): String {
                    return when {
                        bytes < 1024L -> "$bytes B"
                        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
                        bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
                        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Almacenamiento y caché",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = buildString {
                                    append("Caché: ")
                                    append(cacheBytes?.let { formatStorageSize(it) } ?: "Calculando…")
                                    offlineBytes?.takeIf { it > 0L }?.let {
                                        append(" · Descargas: ")
                                        append(formatStorageSize(it))
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedButton(
                        enabled = !isClearingCache,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            coroutineScope.launch {
                                isClearingCache = true
                                val before = cacheBytes ?: 0L
                                val after = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val loader = coil.Coil.imageLoader(context)
                                        loader.memoryCache?.clear()
                                        loader.diskCache?.clear()
                                    }
                                    runCatching {
                                        context.cacheDir?.listFiles()?.forEach { child ->
                                            child.deleteRecursively()
                                        }
                                    }
                                    onClearCache()
                                    context.cacheDir?.walkTopDown()
                                        ?.filter { it.isFile }
                                        ?.sumOf { it.length() } ?: 0L
                                }
                                cacheBytes = after
                                isClearingCache = false
                                val freed = (before - after).coerceAtLeast(0L)
                                Toast.makeText(
                                    context,
                                    if (freed > 1024L) {
                                        "Caché limpiada (${formatStorageSize(freed)} liberados)"
                                    } else {
                                        "Caché limpiada"
                                    },
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_clear_cache_button")
                    ) {
                        if (isClearingCache) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = if (isClearingCache) "Limpiando caché…" else "Limpiar caché")
                    }
                }
            }

            // 3. Apariencia
            val appearanceSummary = remember(
                preferences.colorTheme,
                preferences.amoledBlack,
                preferences.appWallpaperUri
            ) {
                buildList {
                    add(preferences.colorTheme.label)
                    add(if (preferences.amoledBlack) "AMOLED negro" else "Oscuro")
                    if (preferences.appWallpaperUri.isNotBlank()) add("Con fondo")
                }.joinToString(" · ")
            }
            SettingsCategoryCard(
                title = stringResource(R.string.settings_category_appearance),
                summary = appearanceSummary,
                icon = Icons.Rounded.Palette,
                accentColor = Color(preferences.colorTheme.primaryHex),
                expanded = expandedCategory == "appearance",
                onToggle = {
                    expandedCategory = if (expandedCategory == "appearance") null else "appearance"
                },
                testTag = "settings_category_appearance"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DarkMode,
                            contentDescription = null,
                            tint = if (preferences.amoledBlack) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.settings_amoled_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.settings_amoled_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = preferences.amoledBlack,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleAmoledBlack(it)
                        },
                        modifier = Modifier.testTag("settings_amoled_switch")
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text(
                    text = stringResource(R.string.settings_color_theme_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(AppColorTheme.entries) { theme ->
                        val selected = preferences.colorTheme == theme
                        val primarySwatch = Color(theme.primaryHex)
                        val secondarySwatch = Color(theme.secondaryHex)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectColorTheme(theme)
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                .testTag("settings_theme_${theme.name.lowercase()}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(listOf(primarySwatch, secondarySwatch))
                                    )
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = theme.label,
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Text(
                                text = theme.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) primarySwatch else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                val activeWallpaper = preferences.appWallpaperUri
                val wallpaperOptions = remember {
                    listOf(
                        "" to R.string.settings_wallpaper_preset_none,
                        AppWallpaperStorage.PRESET_SAKURA_SKY to R.string.settings_wallpaper_preset_sakura,
                        AppWallpaperStorage.PRESET_CINEMA_SHRINE to R.string.settings_wallpaper_preset_shrine
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Wallpaper,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.settings_wallpaper_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = stringResource(R.string.settings_wallpaper_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(wallpaperOptions, key = { it.first }) { (sourceKey, labelRes) ->
                        val selected = activeWallpaper == sourceKey
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSetAppWallpaper(sourceKey)
                                }
                                .padding(4.dp)
                                .testTag(
                                    "settings_wallpaper_preset_${sourceKey.ifBlank { "none" }.replace(":", "_")}"
                                )
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 76.dp, height = 52.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .border(
                                        width = if (selected) 2.2.dp else 1.dp,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                        shape = RoundedCornerShape(10.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                when (sourceKey) {
                                    "" -> Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(labelRes),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    AppWallpaperStorage.PRESET_SAKURA_SKY -> AnimeSakuraTwilightBackdrop(
                                        modifier = Modifier.fillMaxSize(),
                                        animatePetals = false
                                    )
                                    AppWallpaperStorage.PRESET_CINEMA_SHRINE -> Image(
                                        painter = painterResource(id = R.drawable.img_cinema_backdrop_1795549224193),
                                        contentDescription = stringResource(labelRes),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1
                            )
                        }
                    }

                    if (AppWallpaperStorage.isCustomFile(activeWallpaper)) {
                        item(key = "custom_wallpaper_preview") {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 76.dp, height = 52.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(
                                            width = 2.2.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                ) {
                                    val customFile = remember(activeWallpaper) { File(activeWallpaper) }
                                    val isAnimatedPreview = remember(activeWallpaper) {
                                        AppWallpaperStorage.isAnimatedWallpaperFile(activeWallpaper)
                                    }
                                    if (isAnimatedPreview) {
                                        AnimatedWallpaperImage(
                                            file = customFile,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        AsyncImage(
                                            model = customFile,
                                            contentDescription = stringResource(R.string.settings_wallpaper_custom_label),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(R.string.settings_wallpaper_custom_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = {
                            wallpaperPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !isImportingWallpaper,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("settings_wallpaper_pick_button")
                    ) {
                        if (isImportingWallpaper) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AddPhotoAlternate,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.settings_wallpaper_pick),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (activeWallpaper.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSetAppWallpaper("")
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_wallpaper_clear_button")
                        ) {
                            Text(
                                text = stringResource(R.string.settings_wallpaper_clear),
                                maxLines = 1
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = activeWallpaper.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val dimPercent = (preferences.appWallpaperDimAlpha * 100f).roundToInt()
                        Text(
                            text = stringResource(R.string.settings_wallpaper_dim_label, dimPercent),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = preferences.appWallpaperDimAlpha.coerceIn(0.20f, 0.90f),
                            onValueChange = { onSetAppWallpaperDimAlpha(it) },
                            valueRange = 0.20f..0.90f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_wallpaper_dim_slider")
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                val widgetSnapshot = remember(context, preferences.colorTheme, preferences.amoledBlack) {
                    WidgetSnapshotStore.load(context)
                }
                val previewRootBg = if (preferences.amoledBlack) Color.Black else Color(0xFF0E1320)
                val previewCardBg = if (preferences.amoledBlack) Color(0xFF0A0D14) else Color(0xFF182034)
                val previewPrimary = Color(preferences.colorTheme.primaryHex)
                val previewSecondary = Color(preferences.colorTheme.secondaryHex)
                val previewTertiary = Color(preferences.colorTheme.tertiaryHex)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Widgets,
                        contentDescription = null,
                        tint = previewSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.settings_widget_section_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = stringResource(R.string.settings_widget_pin_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    color = previewRootBg,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_stat_kitsune),
                                    contentDescription = null,
                                    tint = previewPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "KitsuneStream · ${activeProfile.name}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Surface(color = Color.White.copy(alpha = 0.12f), shape = CircleShape) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.padding(4.dp).size(12.dp)
                                    )
                                }
                                Surface(color = Color.White.copy(alpha = 0.12f), shape = CircleShape) {
                                    Icon(
                                        imageVector = Icons.Rounded.CalendarMonth,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.padding(4.dp).size(12.dp)
                                    )
                                }
                                Surface(color = Color.White.copy(alpha = 0.12f), shape = CircleShape) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        tint = previewTertiary,
                                        modifier = Modifier.padding(4.dp).size(12.dp)
                                    )
                                }
                            }
                        }

                        Surface(
                            color = previewCardBg,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (widgetSnapshot.continueCoverUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = widgetSnapshot.continueCoverUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 30.dp, height = 42.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                    )
                                } else {
                                    Surface(
                                        color = Color(0xFF232B40),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.size(width = 30.dp, height = 42.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = null,
                                                tint = previewPrimary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (widgetSnapshot.continueEpisodeNumber > 0) {
                                            "CONTINUAR VIENDO · ${widgetSnapshot.continueProgressPercent.coerceIn(5, 100)}%"
                                        } else {
                                            "CONTINUAR VIENDO"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = previewPrimary,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = widgetSnapshot.continueTitle.ifBlank {
                                            stringResource(R.string.widget_no_history)
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (widgetSnapshot.continueEpisodeNumber > 0) {
                                    Surface(color = previewPrimary, shape = CircleShape) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.widget_resume),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val manager = AppWidgetManager.getInstance(context)
                            val provider = ComponentName(context, KitsuneHomeWidgetProvider::class.java)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                                manager.isRequestPinAppWidgetSupported
                            ) {
                                manager.requestPinAppWidget(provider, null, null)
                            } else {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.settings_widget_pin_unsupported),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("settings_pin_widget_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Widgets,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.settings_widget_pin_button),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    FilledTonalButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            KitsuneHomeWidgetProvider.triggerLiveRefresh(context)
                            Toast.makeText(
                                context,
                                context.getString(R.string.settings_widget_refreshed),
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("settings_refresh_widget_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.settings_widget_refresh_button),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.settings_widget_refresh_button),
                            maxLines = 1
                        )
                    }
                }
            }

            // 4. Cuenta
            val accountSummary = remember(
                activeProfile.name,
                cloudSyncState.isSignedIn,
                cloudSyncState.userEmail
            ) {
                buildString {
                    append("Perfil: ${activeProfile.name}")
                    append(" · ")
                    append(
                        if (cloudSyncState.isSignedIn) {
                            cloudSyncState.userEmail.ifBlank { "Google activo" }
                        } else {
                            "Sin respaldo"
                        }
                    )
                }
            }
            SettingsCategoryCard(
                title = stringResource(R.string.settings_category_account),
                summary = accountSummary,
                icon = Icons.Rounded.AccountCircle,
                accentColor = if (cloudSyncState.isSignedIn) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.tertiary
                },
                expanded = expandedCategory == "account",
                onToggle = {
                    expandedCategory = if (expandedCategory == "account") null else "account"
                },
                testTag = "settings_category_account"
            ) {
                OutlinedButton(
                    onClick = onOpenProfileSwitcher,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_switch_profile_button")
                ) {
                    Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Perfil activo: ${activeProfile.name}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = when {
                            cloudSyncState.isSyncing -> Icons.Rounded.CloudSync
                            cloudSyncState.isSignedIn -> Icons.Rounded.CloudDone
                            else -> Icons.Rounded.CloudOff
                        },
                        contentDescription = null,
                        tint = if (cloudSyncState.isSignedIn) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.cloud_sync_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (!cloudSyncState.isSignedIn) {
                    Text(
                        text = stringResource(R.string.cloud_sync_desc_signed_out),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (authError != null) {
                        Text(
                            text = authError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Button(
                        onClick = {
                            if (!authBusy) {
                                authBusy = true
                                authError = null
                                coroutineScope.launch {
                                    when (val outcome = GoogleAuthUiHelper.signInInteractive(context, credentialManager)) {
                                        is GoogleSignInOutcome.Success -> onSyncCloudNow()
                                        is GoogleSignInOutcome.Error -> authError = outcome.message
                                        GoogleSignInOutcome.Cancelled -> Unit
                                    }
                                    authBusy = false
                                }
                            }
                        },
                        enabled = !authBusy,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("settings_cloud_signin_button")
                    ) {
                        if (authBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(text = stringResource(R.string.comments_signin_button))
                    }
                } else {
                    Text(
                        text = cloudSyncState.userEmail.ifBlank { cloudSyncState.userName },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            cloudSyncState.isSyncing -> stringResource(R.string.cloud_sync_syncing)
                            cloudSyncState.errorMessage != null -> cloudSyncState.errorMessage.orEmpty()
                            else -> stringResource(
                                R.string.cloud_sync_synced_counts,
                                cloudSyncState.syncedProfilesCount,
                                cloudSyncState.syncedFavoritesCount,
                                cloudSyncState.syncedHistoryCount
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (cloudSyncState.errorMessage != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.secondary
                        }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSyncCloudNow()
                            },
                            enabled = !cloudSyncState.isSyncing,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_cloud_sync_now")
                        ) {
                            if (cloudSyncState.isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CloudSync,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.cloud_sync_now),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                coroutineScope.launch {
                                    GoogleAuthUiHelper.signOut(credentialManager)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_cloud_signout")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = stringResource(R.string.comments_signout_button),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                run {
                    val adManager = LocalInterstitialAdManager.current
                    val adStatus by (adManager?.adStatus ?: remember { MutableStateFlow<InterstitialAdStatus>(InterstitialAdStatus.Idle) })
                        .collectAsStateWithLifecycle()
                    val cadenceInfo = remember(preferences.episodesWatchedForAds) {
                        EpisodeAdCadence.evaluate(preferences.episodesWatchedForAds)
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.testTag("settings_ads_card")
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_ads_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = if (cadenceInfo.totalEpisodesCount == 0) {
                                            "1er ep."
                                        } else {
                                            "${cadenceInfo.episodesInCycle}/${EpisodeAdCadence.EPISODES_PER_AD}"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(
                                text = stringResource(R.string.settings_ads_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LinearProgressIndicator(
                                progress = {
                                    if (cadenceInfo.totalEpisodesCount == 0) {
                                        0f
                                    } else {
                                        cadenceInfo.episodesInCycle / EpisodeAdCadence.EPISODES_PER_AD.toFloat()
                                    }
                                },
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                            )
                            Text(
                                text = if (cadenceInfo.totalEpisodesCount == 0) {
                                    stringResource(R.string.settings_ads_progress_first)
                                } else {
                                    stringResource(R.string.settings_ads_progress, cadenceInfo.episodesInCycle)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            val adStatusText = when (val s = adStatus) {
                                InterstitialAdStatus.Idle -> stringResource(R.string.settings_ads_status_idle)
                                InterstitialAdStatus.Loading -> stringResource(R.string.settings_ads_status_loading)
                                InterstitialAdStatus.Ready -> stringResource(R.string.settings_ads_status_ready)
                                is InterstitialAdStatus.Failed -> stringResource(R.string.settings_ads_status_failed, s.code, s.message)
                            }
                            Text(
                                text = adStatusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = when (adStatus) {
                                    is InterstitialAdStatus.Failed -> MaterialTheme.colorScheme.error
                                    InterstitialAdStatus.Ready -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            if (adStatus is InterstitialAdStatus.Failed) {
                                OutlinedButton(
                                    onClick = {
                                        adManager?.preload(preferredContext = activity ?: context, forceResetRetries = true)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("settings_ads_reload_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_ads_reload),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                val whatsappGreen = Color(0xFF25D366)
                val whatsappUrl = stringResource(R.string.whatsapp_updates_url)
                Surface(
                    color = whatsappGreen.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, whatsappGreen.copy(alpha = 0.45f)),
                    modifier = Modifier.testTag("settings_whatsapp_channel_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = whatsappGreen.copy(alpha = 0.20f),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Campaign,
                                    contentDescription = null,
                                    tint = whatsappGreen,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.whatsapp_channel_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.whatsapp_channel_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(whatsappUrl)).apply {
                                            if (activity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_whatsapp_open_button")
                        ) {
                            Text(
                                text = stringResource(R.string.whatsapp_channel_action),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }

                val linksApproved = remember {
                    DeepLinkIntentHelper.isSupportedLinksApproved(context)
                }
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.testTag("settings_supported_links_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.settings_supported_links_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.settings_supported_links_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                DeepLinkIntentHelper.openSupportedLinksSettings(context)
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_supported_links_button")
                        ) {
                            Text(
                                text = stringResource(
                                    if (linksApproved) {
                                        R.string.settings_supported_links_active
                                    } else {
                                        R.string.settings_supported_links_configure
                                    }
                                ),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsQuickTile(
    label: String,
    icon: ImageVector,
    active: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tileShape = RoundedCornerShape(14.dp)
    Surface(
        shape = tileShape,
        color = if (active) {
            accentColor.copy(alpha = 0.18f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            width = if (active) 1.3.dp else 1.dp,
            color = if (active) accentColor.copy(alpha = 0.72f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        ),
        modifier = modifier
            .heightIn(min = 66.dp)
            .clip(tileShape)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (active) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
                if (active) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                color = if (active) accentColor else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SettingsCategoryCard(
    title: String,
    summary: String,
    icon: ImageVector,
    accentColor: Color,
    expanded: Boolean,
    onToggle: () -> Unit,
    testTag: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "settings_chevron_$testTag"
    )
    Surface(
        color = if (expanded) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f)
        },
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            width = if (expanded) 1.3.dp else 1.dp,
            color = if (expanded) {
                accentColor.copy(alpha = 0.62f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            }
        ),
        tonalElevation = if (expanded) 3.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 68.dp)
                    .background(
                        if (expanded) {
                            Brush.horizontalGradient(
                                listOf(
                                    accentColor.copy(alpha = 0.14f),
                                    Color.Transparent
                                )
                            )
                        } else {
                            Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                        }
                    )
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag(testTag),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(34.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (expanded) accentColor else accentColor.copy(alpha = 0.35f)
                        )
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = accentColor.copy(alpha = if (expanded) 0.22f else 0.14f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = if (expanded) 0.55f else 0.25f)),
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (expanded) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = if (expanded) {
                        accentColor.copy(alpha = 0.18f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    },
                    modifier = Modifier.size(30.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (expanded) "Contraer $title" else "Expandir $title",
                            tint = if (expanded) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = chevronRotation }
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HorizontalDivider(color = accentColor.copy(alpha = 0.22f))
                    content()
                }
            }
        }
    }
}
