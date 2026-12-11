package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.components.CreatorFramePrefs
import com.example.ui.components.CreatorStudioSection
import com.example.ui.components.GoogleAuthUiHelper
import com.example.ui.components.GoogleSignInOutcome
import com.example.ui.components.LocalAppWallpaperConfig
import com.example.ui.components.ProfileAvatarImage
import com.example.ui.components.ProfileSwitcherDialog
import com.example.ui.components.SettingsSectionContent
import com.example.ui.components.SlidingPillTabBar
import com.example.ui.components.SlidingTabItem
import com.example.ui.components.TvCastBottomSheet
import com.example.ui.components.TvCastIconButton
import com.example.ui.viewmodel.CommunityFeedState
import com.example.ui.viewmodel.CommunityViewModel
import com.example.ui.viewmodel.HistoryViewModel
import com.example.ui.viewmodel.HomeViewModel
import com.example.ui.viewmodel.ShortsFeedState
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(
    homeViewModel: HomeViewModel,
    communityViewModel: CommunityViewModel,
    historyViewModel: HistoryViewModel,
    onOpenAnimeDetail: (slug: String, providerId: String) -> Unit,
    onPlayEpisode: (slug: String, episodeNumber: Int, title: String, coverUrl: String, providerId: String, episodeUrl: String, audioMode: String) -> Unit,
    onUnlockCloudflare: (targetUrl: String, onUnlocked: () -> Unit) -> Unit,
    initialTab: String = "",
    modifier: Modifier = Modifier
) {
    val activeProfile by homeViewModel.activeProfile.collectAsStateWithLifecycle()
    val profiles by homeViewModel.profiles.collectAsStateWithLifecycle()
    val userPreferences by homeViewModel.userPreferences.collectAsStateWithLifecycle()
    val cloudSyncState by homeViewModel.cloudSyncState.collectAsStateWithLifecycle()
    val selectedProvider by homeViewModel.selectedProvider.collectAsStateWithLifecycle()

    val currentUser by communityViewModel.currentUser.collectAsStateWithLifecycle()
    val feedState by communityViewModel.feedState.collectAsStateWithLifecycle()
    val shortsState by communityViewModel.shortsState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var selectedTab by rememberSaveable {
        mutableIntStateOf(
            when (initialTab.trim().lowercase()) {
                "history", "historial" -> 1
                "settings", "ajustes" -> 2
                else -> 0
            }
        )
    }

    LaunchedEffect(initialTab) {
        when (initialTab.trim().lowercase()) {
            "history", "historial" -> selectedTab = 1
            "settings", "ajustes" -> selectedTab = 2
            "studio", "perfil" -> selectedTab = 0
        }
    }

    BackHandler(enabled = selectedTab != 0) {
        selectedTab = 0
    }

    var showProfileDialog by remember { mutableStateOf(false) }
    var showTvCastSheet by remember { mutableStateOf(false) }
    var isSigningIn by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }

    var ownSelectedFrame by remember(currentUser?.uid) {
        mutableStateOf(CreatorFramePrefs.getSelectedFrame(context, currentUser?.uid))
    }

    LaunchedEffect(
        currentUser?.uid,
        activeProfile.name,
        activeProfile.avatarKey,
        activeProfile.customAvatarPath,
        activeProfile.customAvatarData,
        ownSelectedFrame
    ) {
        val uid = currentUser?.uid
        if (!uid.isNullOrBlank()) {
            CreatorFramePrefs.setCachedAvatarPath(
                context = context,
                userId = uid,
                path = activeProfile.customAvatarPath
            )
            val savedBio = CreatorFramePrefs.getCreatorBio(context, uid)
            communityViewModel.syncPublicCreatorProfile(
                bio = savedBio,
                frameId = ownSelectedFrame?.id.orEmpty()
            )
        }
    }

    if (showTvCastSheet) {
        TvCastBottomSheet(onDismiss = { showTvCastSheet = false })
    }

    if (showProfileDialog) {
        ProfileSwitcherDialog(
            profiles = profiles,
            activeProfile = activeProfile,
            onSelectProfile = homeViewModel::switchProfile,
            onCreateProfile = homeViewModel::createProfile,
            onUpdateProfile = homeViewModel::updateProfile,
            onDeleteProfile = homeViewModel::deleteProfile,
            onOpenCloudflareConfig = {
                showProfileDialog = false
                onUnlockCloudflare("${selectedProvider.baseUrl}/") {
                    homeViewModel.loadHome(isRefresh = true, provider = selectedProvider)
                }
            },
            onDismiss = { showProfileDialog = false }
        )
    }

    val allShortsList = (shortsState as? ShortsFeedState.Ready)?.shorts.orEmpty()
    val allPostsList = (feedState as? CommunityFeedState.Ready)?.posts.orEmpty()
    val wallpaperEnabled = LocalAppWallpaperConfig.current.isEnabled

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(if (wallpaperEnabled) Color.Transparent else MaterialTheme.colorScheme.background)
    ) {
        // Atmospheric Profile Header + 3 Sub-Tabs (Mi perfil | Historial | Ajustes)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            if (wallpaperEnabled) Color.Transparent else MaterialTheme.colorScheme.background
                        )
                    )
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .border(
                            width = 2.dp,
                            brush = Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary,
                                    MaterialTheme.colorScheme.secondary
                                )
                            ),
                            shape = CircleShape
                        )
                ) {
                    ProfileAvatarImage(
                        avatarKey = activeProfile.avatarKey,
                        customAvatarPath = activeProfile.customAvatarPath,
                        customAvatarData = activeProfile.customAvatarData,
                        contentDescription = activeProfile.name,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = activeProfile.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (cloudSyncState.isSignedIn) {
                                Icons.Rounded.CloudDone
                            } else {
                                Icons.Rounded.CloudOff
                            },
                            contentDescription = null,
                            tint = if (cloudSyncState.isSignedIn) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (cloudSyncState.isSignedIn) {
                                cloudSyncState.userEmail.ifBlank { "Google conectado" }
                            } else {
                                stringResource(R.string.profile_screen_subtitle)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                TvCastIconButton(
                    onClick = { showTvCastSheet = true },
                    testTagName = "profile_cast_tv_button"
                )

                FilledTonalButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showProfileDialog = true
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("profile_switch_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = "Cambiar perfil",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Perfiles",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            SlidingPillTabBar(
                tabs = listOf(
                    SlidingTabItem(
                        label = stringResource(R.string.profile_tab_studio),
                        icon = Icons.Rounded.Person,
                        accentColor = MaterialTheme.colorScheme.primary,
                        selectedContentColor = Color.White,
                        testTag = "profile_tab_studio"
                    ),
                    SlidingTabItem(
                        label = stringResource(R.string.profile_tab_history),
                        icon = Icons.Rounded.History,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        selectedContentColor = MaterialTheme.colorScheme.onSecondary,
                        testTag = "profile_tab_history"
                    ),
                    SlidingTabItem(
                        label = stringResource(R.string.profile_tab_settings),
                        icon = Icons.Rounded.Settings,
                        accentColor = MaterialTheme.colorScheme.primary,
                        selectedContentColor = Color.White,
                        testTag = "profile_tab_settings"
                    )
                ),
                selectedIndex = selectedTab,
                onSelectTab = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    selectedTab = it
                }
            )
        }

        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                val forward = targetState > initialState
                (slideInHorizontally(tween(240)) { if (forward) it / 8 else -it / 8 } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(tween(180)) { if (forward) -it / 10 else it / 10 } + fadeOut(tween(180)))
            },
            label = "profile_tab_transition",
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { tab ->
            when (tab) {
                0 -> {
                    CreatorStudioSection(
                        currentUser = currentUser,
                        activeProfile = activeProfile,
                        allShorts = allShortsList,
                        allPosts = allPostsList,
                        selectedFrameOverride = ownSelectedFrame,
                        isSigningIn = isSigningIn,
                        signInError = signInError,
                        onSignInClick = {
                            if (isSigningIn) return@CreatorStudioSection
                            isSigningIn = true
                            signInError = null
                            scope.launch {
                                when (val res = GoogleAuthUiHelper.signInInteractive(context, credentialManager)) {
                                    is GoogleSignInOutcome.Success -> isSigningIn = false
                                    is GoogleSignInOutcome.Cancelled -> isSigningIn = false
                                    is GoogleSignInOutcome.Error -> {
                                        isSigningIn = false
                                        signInError = res.message
                                    }
                                }
                            }
                        },
                        onSelectFrame = { newFrame ->
                            ownSelectedFrame = newFrame
                            CreatorFramePrefs.setSelectedFrame(
                                context = context,
                                userId = currentUser?.uid,
                                frame = newFrame
                            )
                            val bio = CreatorFramePrefs.getCreatorBio(context, currentUser?.uid)
                            communityViewModel.syncPublicCreatorProfile(
                                bio = bio,
                                frameId = newFrame?.id.orEmpty(),
                                force = true
                            )
                        },
                        onSaveIdentity = { name, avatarKey, customAvatarPath, bio ->
                            communityViewModel.updateCreatorIdentity(
                                name = name,
                                avatarKey = avatarKey,
                                customAvatarPath = customAvatarPath,
                                bio = bio,
                                frameId = ownSelectedFrame?.id.orEmpty()
                            )
                        },
                        onUpdatePost = { postId, topic, content, spoiler, onDone ->
                            communityViewModel.updatePost(postId, topic, content, spoiler, onDone)
                        },
                        onDeletePost = communityViewModel::deletePost,
                        onUpdateShort = { shortId, caption, spoiler, onDone ->
                            communityViewModel.updateShort(shortId, caption, spoiler, onDone)
                        },
                        onDeleteShort = communityViewModel::deleteShort,
                        onOpenAnimeDetail = onOpenAnimeDetail,
                        onPlayEpisode = onPlayEpisode,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                1 -> {
                    HistoryScreen(
                        viewModel = historyViewModel,
                        onPlayEpisode = { slug, ep, title, cover, providerId, epUrl ->
                            onPlayEpisode(slug, ep, title, cover, providerId, epUrl, "")
                        },
                        onOpenAnime = onOpenAnimeDetail,
                        embeddedInProfile = true,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                else -> {
                    SettingsSectionContent(
                        preferences = userPreferences,
                        cloudSyncState = cloudSyncState,
                        activeProfile = activeProfile,
                        selectedProvider = selectedProvider,
                        onSelectProvider = homeViewModel::selectProvider,
                        onToggleAutoPlayNext = homeViewModel::setAutoPlayNext,
                        onToggleAutoSkipOpening = homeViewModel::setAutoSkipOpening,
                        onTogglePremiereAlerts = homeViewModel::setPremiereAlertsEnabled,
                        onToggleDownloadsWifiOnly = homeViewModel::setDownloadsWifiOnly,
                        onSelectColorTheme = homeViewModel::setColorTheme,
                        onToggleAmoledBlack = homeViewModel::setAmoledBlack,
                        onSetAppWallpaper = homeViewModel::setAppWallpaper,
                        onSetAppWallpaperDimAlpha = homeViewModel::setAppWallpaperDimAlpha,
                        onSyncCloudNow = homeViewModel::syncCloudNow,
                        onOpenTvCast = { showTvCastSheet = true },
                        onOpenProfileSwitcher = { showProfileDialog = true },
                        onOpenConnectionConfig = {
                            onUnlockCloudflare("${selectedProvider.baseUrl}/") {
                                homeViewModel.loadHome(isRefresh = true, provider = selectedProvider)
                            }
                        },
                        onClearCache = homeViewModel::trimMemoryCaches,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}
