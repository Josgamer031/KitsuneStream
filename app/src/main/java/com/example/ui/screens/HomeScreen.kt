package com.example.ui.screens

import androidx.compose.material.icons.rounded.DeleteOutline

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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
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
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SportsBasketball
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.ads.EpisodeAdCadence
import com.example.ads.InterstitialAdStatus
import com.example.ads.LocalInterstitialAdManager
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.data.AppWallpaperStorage
import com.example.model.AnimeProvider
import com.example.model.AnimeSummary
import com.example.model.AppColorTheme
import com.example.model.CloudSyncState
import com.example.model.FavoriteAnime
import com.example.model.HomeFeed
import com.example.model.HomeSupplementarySections
import com.example.model.UserPreferences
import com.example.model.UserProfile
import com.example.model.WatchHistoryEntry
import com.example.notifications.PremiereAlertScheduler
import com.example.tvcast.LocalTvCastController
import com.example.tvcast.TvCastUiState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.ui.unit.sp
import com.example.ui.components.AnimePosterCard
import com.example.ui.components.AnimeSakuraTwilightBackdrop
import com.example.ui.components.CoverPalette
import com.example.ui.components.ErrorStateView
import com.example.ui.components.GoogleAuthUiHelper
import com.example.ui.components.GoogleSignInOutcome
import com.example.ui.components.HomeLoadingSkeleton
import com.example.ui.components.LatestEpisodeCard
import com.example.ui.components.LocalAppWallpaperConfig
import com.example.ui.components.ProfileSwitcherDialog
import com.example.ui.components.SectionHeader
import com.example.ui.components.StaggeredReveal
import com.example.ui.components.TvCastBottomSheet
import com.example.ui.components.TvCastIconButton
import com.example.ui.components.animeAtmosphericHeader
import com.example.ui.components.animeCornerBrackets
import com.example.ui.components.kitsuneSharedPoster
import com.example.ui.components.posterSharedKey
import com.example.ui.components.rememberCoverPalette
import com.example.ui.components.tvFocusHighlight
import com.example.ui.viewmodel.HomeUiState
import com.example.ui.viewmodel.HomeViewModel
import com.example.widget.KitsuneHomeWidgetProvider
import com.example.widget.WidgetSnapshotStore
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.absoluteValue
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenAnime: (slug: String, providerId: String) -> Unit,
    onPlayEpisode: (slug: String, episode: Int, title: String, coverUrl: String, providerId: String, episodeUrl: String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenExplore: () -> Unit,
    onOpenSchedule: () -> Unit,
    onOpenNews: () -> Unit = {},
    onOpenGenre: (genreSlug: String) -> Unit,
    onOpenCategory: (status: String, type: String) -> Unit,
    onUnlockCloudflare: (targetUrl: String, onUnlocked: () -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val supplementary by viewModel.supplementarySections.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val selectedProvider by viewModel.selectedProvider.collectAsStateWithLifecycle()
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
    val userPreferences by viewModel.userPreferences.collectAsStateWithLifecycle()
    val cloudSyncState by viewModel.cloudSyncState.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current

    var showProfileDialog by remember { mutableStateOf(false) }
    var showTvCastSheet by remember { mutableStateOf(false) }

    if (showTvCastSheet) {
        TvCastBottomSheet(onDismiss = { showTvCastSheet = false })
    }

    if (showProfileDialog) {
        ProfileSwitcherDialog(
            profiles = profiles,
            activeProfile = activeProfile,
            onSelectProfile = viewModel::switchProfile,
            onCreateProfile = viewModel::createProfile,
            onUpdateProfile = viewModel::updateProfile,
            onDeleteProfile = viewModel::deleteProfile,
            onOpenCloudflareConfig = {
                showProfileDialog = false
                onUnlockCloudflare("${selectedProvider.baseUrl}/") {
                    viewModel.loadHome(isRefresh = true, provider = selectedProvider)
                }
            },
            onDismiss = { showProfileDialog = false }
        )
    }

    val savedScroll = remember(selectedProvider) { viewModel.getScrollPosition(selectedProvider) }
    val listState = remember(selectedProvider) {
        LazyListState(
            firstVisibleItemIndex = savedScroll.first,
            firstVisibleItemScrollOffset = savedScroll.second
        )
    }
    val isHomeFeedReady = (uiState as? HomeUiState.Success)?.feed?.provider == selectedProvider

    LaunchedEffect(listState, selectedProvider, isHomeFeedReady) {
        if (!isHomeFeedReady) return@LaunchedEffect
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { (idx, off) ->
            viewModel.saveScrollPosition(selectedProvider, idx, off)
        }
    }

    var activeHeroCoverUrl by remember { mutableStateOf<String?>(null) }
    val heroPalette = rememberCoverPalette(
        imageUrl = activeHeroCoverUrl,
        fallbackAccent = MaterialTheme.colorScheme.primary
    )
    val isHeaderScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 20
        }
    }
    val topBarContainerColor by animateColorAsState(
        targetValue = if (isHeaderScrolled) {
            MaterialTheme.colorScheme.background.copy(alpha = 0.92f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(240),
        label = "home_topbar_bg"
    )

    val wallpaperEnabled = LocalAppWallpaperConfig.current.isEnabled

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (wallpaperEnabled) Color.Transparent else MaterialTheme.colorScheme.background)
    ) {
        // Anime-styled Neo-Tokyo atmospheric glow with faint manga speed-lines & halftone dots
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(310.dp)
                .animeAtmosphericHeader(
                    primaryAccent = heroPalette.vibrant,
                    secondaryAccent = MaterialTheme.colorScheme.secondary,
                    baseColor = if (wallpaperEnabled) Color.Transparent else MaterialTheme.colorScheme.background,
                    showSpeedLines = true
                )
        )

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { viewModel.loadHome(isRefresh = true, provider = selectedProvider) },
            modifier = Modifier.fillMaxSize()
        ) {
            AnimatedContent(
                targetState = selectedProvider,
                transitionSpec = {
                    val forward = targetState.ordinal > initialState.ordinal
                    (slideInHorizontally(tween(240)) { if (forward) it / 8 else -it / 8 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(180)) { if (forward) -it / 10 else it / 10 } + fadeOut(tween(180)))
                },
                label = "home_provider_transition",
                modifier = Modifier.fillMaxSize()
            ) { _ ->
                when (val state = uiState) {
                    is HomeUiState.Loading -> HomeLoadingSkeleton(
                        modifier = Modifier.padding(top = 74.dp)
                    )
                    is HomeUiState.Error -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 74.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            ErrorStateView(
                                message = state.message,
                                onRetry = { viewModel.loadHome(isRefresh = false, provider = selectedProvider) },
                                onUnlockCloudflare = state.blockedUrl?.let { blocked ->
                                    {
                                        onUnlockCloudflare(blocked) {
                                            viewModel.loadHome(isRefresh = false, provider = selectedProvider)
                                        }
                                    }
                                }
                            )
                        }
                    }
                    is HomeUiState.Success -> {
                        val activeSupplementary = if (supplementary.provider == state.feed.provider) {
                            supplementary
                        } else {
                            HomeSupplementarySections(provider = state.feed.provider)
                        }
                        HomeFeedContent(
                            feed = state.feed,
                            supplementary = activeSupplementary,
                            listState = listState,
                            heroPalette = heroPalette,
                            onActiveHeroChanged = { cover -> activeHeroCoverUrl = cover },
                            continueWatching = continueWatching,
                            favorites = favorites,
                            hasPairedCounterpart = viewModel::hasPairedCounterpart,
                            onOpenAnime = onOpenAnime,
                            onPlayEpisode = onPlayEpisode,
                            onOpenExplore = onOpenExplore,
                            onOpenSchedule = onOpenSchedule,
                            onOpenNews = onOpenNews,
                            onOpenGenre = onOpenGenre,
                            onOpenCategory = onOpenCategory,
                            onSurpriseMe = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.pickRandomAnime()?.let { picked ->
                                    onOpenAnime(picked.slug, picked.provider.id)
                                }
                            }
                        )
                    }
                }
            }
        }

        // Compact Translucent Sticky Top Bar (providers tucked inside 3-lines menu)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(topBarContainerColor)
        ) {
            HomeTopHeader(
                selectedProvider = selectedProvider,
                onSelectProvider = viewModel::selectProvider,
                onRefresh = { viewModel.loadHome(isRefresh = true, provider = selectedProvider) },
                activeProfile = activeProfile,
                onCastTvClick = { showTvCastSheet = true },
                onAvatarClick = { showProfileDialog = true },
                onSearchClick = onOpenSearch
            )

            AnimatedVisibility(visible = isHeaderScrolled) {
                HorizontalDivider(
                    color = heroPalette.vibrant.copy(alpha = 0.34f),
                    thickness = 1.dp
                )
            }
        }
    }
}

@Composable
private fun HomeTopHeader(
    selectedProvider: AnimeProvider,
    onSelectProvider: (AnimeProvider) -> Unit,
    onRefresh: () -> Unit,
    activeProfile: UserProfile,
    onCastTvClick: () -> Unit,
    onAvatarClick: () -> Unit,
    onSearchClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(24.dp))
                .clickable(onClick = onAvatarClick)
                .padding(end = 6.dp, top = 2.dp, bottom = 2.dp)
                .testTag("home_avatar_button")
        ) {
            Box {
                com.example.ui.components.ProfileAvatarImage(
                    avatarKey = activeProfile.avatarKey,
                    customAvatarPath = activeProfile.customAvatarPath,
                    customAvatarData = activeProfile.customAvatarData,
                    contentDescription = stringResource(R.string.cd_app_avatar),
                    modifier = Modifier
                        .size(42.dp)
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
                )
                if (activeProfile.hasPin) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(9.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(
                            0.8.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        )
                    ) {
                        Text(
                            text = "狐",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Cambiar perfil",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = activeProfile.name,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        val actionBorder = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)
        )
        val context = LocalContext.current
        val haptics = LocalHapticFeedback.current
        val whatsappUrl = stringResource(R.string.whatsapp_updates_url)
        var menuExpanded by remember { mutableStateOf(false) }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvCastIconButton(
                onClick = onCastTvClick,
                testTagName = "home_cast_tv_button"
            )
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
                shape = CircleShape,
                border = actionBorder
            ) {
                IconButton(
                    onClick = onSearchClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("home_search_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.cd_search),
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                shape = CircleShape,
                border = actionBorder
            ) {
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("home_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.retry),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Box {
                Surface(
                    color = if (menuExpanded) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                    },
                    shape = CircleShape,
                    border = BorderStroke(
                        1.dp,
                        if (menuExpanded) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)
                        }
                    )
                ) {
                    IconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            menuExpanded = true
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("home_menu_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Menu,
                            contentDescription = stringResource(R.string.home_menu_cd),
                            tint = if (menuExpanded) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onBackground
                            }
                        )
                    }
                }

                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    shape = RoundedCornerShape(18.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
                    ),
                    modifier = Modifier.widthIn(min = 248.dp, max = 290.dp)
                ) {
                    Text(
                        text = stringResource(R.string.provider_menu_header),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary,
                        letterSpacing = 1.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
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
                    ).forEach { (provider, roleBadgeRes, descRes) ->
                        val isSelected = selectedProvider == provider
                        val accent = when (provider) {
                            AnimeProvider.ANIMEGRATIS -> MaterialTheme.colorScheme.primary
                            AnimeProvider.JKANIME -> MaterialTheme.colorScheme.secondary
                            AnimeProvider.LATANIME -> Color(0xFFF59E0B)
                        }
                        val icon = when (provider) {
                            AnimeProvider.ANIMEGRATIS -> Icons.Rounded.AutoAwesome
                            AnimeProvider.JKANIME -> Icons.Rounded.Subtitles
                            AnimeProvider.LATANIME -> Icons.Rounded.Translate
                        }
                        DropdownMenuItem(
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = provider.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = if (provider == AnimeProvider.ANIMEGRATIS) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            }
                                        ) {
                                            Text(
                                                text = stringResource(roleBadgeRes),
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                fontWeight = FontWeight.Bold,
                                                color = if (provider == AnimeProvider.ANIMEGRATIS) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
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
                            },
                            leadingIcon = {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = accent.copy(alpha = 0.18f),
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Activo",
                                        tint = accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else null,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                menuExpanded = false
                                onSelectProvider(provider)
                            },
                            modifier = Modifier.testTag("home_menu_provider_${provider.id}")
                        )
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        modifier = Modifier.padding(vertical = 4.dp)
                    )

                    val whatsappGreen = Color(0xFF25D366)
                    DropdownMenuItem(
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.whatsapp_channel_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.whatsapp_channel_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = whatsappGreen,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        leadingIcon = {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = whatsappGreen.copy(alpha = 0.18f),
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Campaign,
                                        contentDescription = null,
                                        tint = whatsappGreen,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = stringResource(R.string.whatsapp_channel_action),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            menuExpanded = false
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(whatsappUrl)).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }
                        },
                        modifier = Modifier.testTag("home_menu_whatsapp_channel")
                    )
                }
            }
        }
    }
}

private data class HomeGenreItem(
    val slug: String,
    val label: String,
    val icon: ImageVector,
    val accentHex: Long
)

private val HOME_GENRE_QUICK_LIST = listOf(
    HomeGenreItem("accion", "Acción", Icons.Rounded.LocalFireDepartment, 0xFFFF4D6D),
    HomeGenreItem("isekai", "Isekai", Icons.Rounded.Public, 0xFF7C4DFF),
    HomeGenreItem("fantasia", "Fantasía", Icons.Rounded.AutoAwesome, 0xFF00B4D8),
    HomeGenreItem("romance", "Romance", Icons.Rounded.Favorite, 0xFFF72585),
    HomeGenreItem("shounen", "Shounen", Icons.Rounded.Bolt, 0xFFFF9F1C),
    HomeGenreItem("sci-fi", "Sci-Fi", Icons.Rounded.Movie, 0xFF2EC4B6),
    HomeGenreItem("comedia", "Comedia", Icons.Rounded.TheaterComedy, 0xFFFFBF69),
    HomeGenreItem("sobrenatural", "Sobrenatural", Icons.Rounded.Visibility, 0xFF9D4EDD),
    HomeGenreItem("deportes", "Deportes", Icons.Rounded.SportsBasketball, 0xFF38B000),
    HomeGenreItem("seinen", "Seinen", Icons.Rounded.DoneAll, 0xFF5C6BC0)
)

@Composable
private fun HomeFeedContent(
    feed: HomeFeed,
    supplementary: HomeSupplementarySections,
    listState: LazyListState,
    heroPalette: CoverPalette,
    onActiveHeroChanged: (String?) -> Unit,
    continueWatching: List<WatchHistoryEntry>,
    favorites: List<FavoriteAnime>,
    hasPairedCounterpart: (providerId: String, slug: String) -> Boolean,
    onOpenAnime: (slug: String, providerId: String) -> Unit,
    onPlayEpisode: (slug: String, episode: Int, title: String, coverUrl: String, providerId: String, episodeUrl: String) -> Unit,
    onOpenExplore: () -> Unit,
    onOpenSchedule: () -> Unit,
    onOpenNews: () -> Unit,
    onOpenGenre: (genreSlug: String) -> Unit,
    onOpenCategory: (status: String, type: String) -> Unit,
    onSurpriseMe: () -> Unit
) {
    val posterWidth = 142.dp
    val latestWidth = 188.dp

    val distinctTodaySchedule = remember(supplementary.todaySchedule) {
        supplementary.todaySchedule.distinctBy { "${it.provider.id}_${it.slug}" }
    }
    val distinctAiring = remember(feed.airing) {
        feed.airing.distinctBy { "${it.provider.id}_${it.slug}" }
    }
    val distinctMovies = remember(supplementary.movies, distinctAiring, distinctTodaySchedule) {
        val activeSlugs = buildSet {
            distinctAiring.forEach { add(it.slug.lowercase()) }
            distinctTodaySchedule.forEach { add(it.slug.lowercase()) }
        }
        supplementary.movies
            .filterNot { item ->
                com.example.data.JkAnimeParser.isSectionPlaceholderItem(item.title, item.slug) ||
                    com.example.data.JkAnimeParser.isLikelySeriesNotMovie(item) ||
                    (item.slug.lowercase() in activeSlugs && !com.example.data.JkAnimeParser.isExplicitlyMovie(item))
            }
            .distinctBy { "${it.provider.id}_${it.slug}" }
    }
    val distinctOvas = remember(supplementary.ovas) {
        supplementary.ovas
            .filterNot { item ->
                com.example.data.JkAnimeParser.isSectionPlaceholderItem(item.title, item.slug) ||
                    com.example.data.JkAnimeParser.isLikelySeriesNotOva(item, includeSpecials = true)
            }
            .distinctBy { "${it.provider.id}_${it.slug}" }
    }
    val distinctCompleted = remember(supplementary.completed, distinctAiring, distinctTodaySchedule) {
        val activeSlugs = buildSet {
            distinctAiring.forEach { add(it.slug.lowercase()) }
            distinctTodaySchedule.forEach { add(it.slug.lowercase()) }
        }
        supplementary.completed
            .filterNot { item ->
                com.example.data.JkAnimeParser.isSectionPlaceholderItem(item.title, item.slug) ||
                    com.example.data.JkAnimeParser.isUpcomingOrAiring(item) ||
                    (item.slug.lowercase() in activeSlugs && !com.example.data.JkAnimeParser.isExplicitlyCompleted(item))
            }
            .distinctBy { "${it.provider.id}_${it.slug}" }
    }
    val distinctRecent = remember(feed.recentAdded) {
        feed.recentAdded.distinctBy { "${it.provider.id}_${it.slug}" }
    }

    // Remove the first 3 featured items (which arrive without card description from the home feed)
    val displayedFeatured = remember(feed.featured) {
        val deduped = com.example.data.JkAnimeParser.deduplicateDistinctAnimes(feed.featured)
            .distinctBy { "${it.provider.id}_${it.slug}" }
        val trimmed = if (deduped.size > 3) deduped.drop(3) else deduped
        trimmed.take(8)
    }

    // Deduplicate sharedElement keys across all sections so Compose SharedTransitionScope never sees duplicate keys
    val featuredKeys = remember(displayedFeatured) {
        displayedFeatured.map { posterSharedKey(it.provider.id, it.slug) }.toSet()
    }
    val favoriteKeys = remember(favorites, featuredKeys) {
        favorites.take(12).map { posterSharedKey(it.providerId, it.animeSlug) }
            .filterNot { it in featuredKeys }
            .toSet()
    }
    val todayScheduleKeys = remember(distinctTodaySchedule, featuredKeys, favoriteKeys) {
        distinctTodaySchedule.map { posterSharedKey(it.provider.id, it.slug) }
            .filterNot { it in featuredKeys || it in favoriteKeys }
            .toSet()
    }
    val airingKeys = remember(distinctAiring, featuredKeys, favoriteKeys, todayScheduleKeys) {
        distinctAiring.map { posterSharedKey(it.provider.id, it.slug) }
            .filterNot { it in featuredKeys || it in favoriteKeys || it in todayScheduleKeys }
            .toSet()
    }
    val moviesKeys = remember(distinctMovies, featuredKeys, favoriteKeys, todayScheduleKeys, airingKeys) {
        distinctMovies.map { posterSharedKey(it.provider.id, it.slug) }
            .filterNot { it in featuredKeys || it in favoriteKeys || it in todayScheduleKeys || it in airingKeys }
            .toSet()
    }
    val ovasKeys = remember(distinctOvas, featuredKeys, favoriteKeys, todayScheduleKeys, airingKeys, moviesKeys) {
        distinctOvas.map { posterSharedKey(it.provider.id, it.slug) }
            .filterNot { it in featuredKeys || it in favoriteKeys || it in todayScheduleKeys || it in airingKeys || it in moviesKeys }
            .toSet()
    }
    val completedKeys = remember(distinctCompleted, featuredKeys, favoriteKeys, todayScheduleKeys, airingKeys, moviesKeys, ovasKeys) {
        distinctCompleted.map { posterSharedKey(it.provider.id, it.slug) }
            .filterNot { it in featuredKeys || it in favoriteKeys || it in todayScheduleKeys || it in airingKeys || it in moviesKeys || it in ovasKeys }
            .toSet()
    }

    val tabReselect = com.example.ui.components.LocalTabReselectEvent.current
    LaunchedEffect(tabReselect, listState) {
        if (tabReselect.first == "nav_home" && tabReselect.second > 0) {
            listState.animateScrollToItem(0)
        }
    }

    val bottomDockPadding = com.example.ui.components.LocalBottomDockPadding.current
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 74.dp, bottom = 24.dp + bottomDockPadding),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        if (displayedFeatured.isNotEmpty()) {
            item(key = "hero_carousel", contentType = "hero_carousel") {
                FeaturedHeroCarousel(
                    items = displayedFeatured,
                    heroPalette = heroPalette,
                    onActiveHeroChanged = onActiveHeroChanged,
                    onOpenAnime = { slug, providerId -> onOpenAnime(slug, providerId) }
                )
            }
        }

        item(key = "quick_actions_row", contentType = "quick_actions") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                HomeSurpriseActionButton(
                    accentColor = heroPalette.vibrant,
                    onClick = onSurpriseMe,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (continueWatching.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = stringResource(R.string.section_continue_watching),
                        accentLabel = "${continueWatching.size}"
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            items = continueWatching.take(10),
                            key = { _, entry -> "${entry.providerId}_${entry.animeSlug}_${entry.episodeNumber}" }
                        ) { index, entry ->
                            StaggeredReveal(index = index, maxStaggerItems = 5) {
                                ContinueWatchingCard(
                                    entry = entry,
                                    onClick = {
                                        onPlayEpisode(
                                            entry.animeSlug,
                                            entry.episodeNumber,
                                            entry.animeTitle,
                                            entry.coverUrl,
                                            entry.providerId,
                                            entry.episodeUrl
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (favorites.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = stringResource(R.string.my_list_title),
                        accentLabel = "${favorites.size}"
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            items = favorites.take(12),
                            key = { _, fav -> "fav_${fav.profileId}_${fav.providerId}_${fav.animeSlug}" }
                        ) { index, fav ->
                            val sharedKey = posterSharedKey(fav.providerId, fav.animeSlug)
                            StaggeredReveal(index = index, maxStaggerItems = 5) {
                                val favProvider = AnimeProvider.fromId(fav.providerId)
                                val hasPair = remember(fav.providerId, fav.animeSlug) {
                                    hasPairedCounterpart(fav.providerId, fav.animeSlug)
                                }
                                AnimePosterCard(
                                    title = fav.animeTitle,
                                    coverUrl = fav.coverUrl,
                                    badge = fav.type.ifBlank { favProvider.audioTypeLabel() },
                                    subtitle = fav.status.ifBlank { fav.totalEpisodesText },
                                    sharedElementKey = if (sharedKey in favoriteKeys) sharedKey else null,
                                    onClick = { onOpenAnime(fav.animeSlug, fav.providerId) },
                                    hasDub = fav.providerId == "latanime" || fav.animeSlug.contains("latino", ignoreCase = true) || hasPair,
                                    hasSub = true,
                                    modifier = Modifier.width(posterWidth),
                                    testTag = "home_fav_card_${fav.animeSlug}"
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section: Quick Genre Discovery Strip
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionHeader(
                    title = stringResource(R.string.section_genres),
                    actionLabel = stringResource(R.string.home_see_all),
                    onActionClick = onOpenExplore
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(
                        items = HOME_GENRE_QUICK_LIST,
                        key = { _, genre -> "home_genre_${genre.slug}" }
                    ) { index, genre ->
                        val accentColor = Color(genre.accentHex)
                        StaggeredReveal(index = index, maxStaggerItems = 6) {
                            Surface(
                                onClick = { onOpenGenre(genre.slug) },
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.42f)),
                                tonalElevation = 2.dp,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .tvFocusHighlight(shape = RoundedCornerShape(14.dp))
                                    .testTag("home_genre_chip_${genre.slug}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(accentColor.copy(alpha = 0.18f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = genre.icon,
                                            contentDescription = null,
                                            tint = accentColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Text(
                                        text = genre.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (feed.latestEpisodes.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = stringResource(R.string.section_latest_episodes),
                        accentLabel = "Hoy"
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            items = feed.latestEpisodes,
                            key = { _, ep -> "${ep.provider.id}_${ep.animeSlug}_${ep.episodeNumber}" }
                        ) { index, ep ->
                            StaggeredReveal(index = index, maxStaggerItems = 5) {
                                LatestEpisodeCard(
                                    animeTitle = ep.animeTitle,
                                    episodeLabel = ep.episodeLabel,
                                    coverUrl = ep.coverUrl,
                                    onPlayClick = {
                                        onPlayEpisode(
                                            ep.animeSlug,
                                            ep.episodeNumber,
                                            ep.animeTitle,
                                            ep.coverUrl,
                                            ep.provider.id,
                                            ep.episodeUrl
                                        )
                                    },
                                    onDetailClick = { onOpenAnime(ep.animeSlug, ep.provider.id) },
                                    modifier = Modifier.width(latestWidth),
                                    testTag = "latest_ep_${ep.animeSlug}_${ep.episodeNumber}"
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section: Today's Airing Schedule
        if (distinctTodaySchedule.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = stringResource(R.string.section_today_schedule),
                        accentLabel = supplementary.todayDayLabel.ifBlank { "${distinctTodaySchedule.size}" },
                        actionLabel = stringResource(R.string.home_open_schedule),
                        onActionClick = onOpenSchedule
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            items = distinctTodaySchedule,
                            key = { _, item -> "sched_${item.provider.id}_${item.slug}" }
                        ) { index, item ->
                            val sharedKey = posterSharedKey(item.provider.id, item.slug)
                            StaggeredReveal(index = index, maxStaggerItems = 5) {
                                AnimePosterCard(
                                    title = item.title,
                                    coverUrl = item.coverUrl,
                                    badge = item.releaseTime.ifBlank { supplementary.todayDayLabel.ifBlank { "Hoy" } },
                                    subtitle = item.episodeLabel,
                                    sharedElementKey = if (sharedKey in todayScheduleKeys) sharedKey else null,
                                    onClick = { onOpenAnime(item.slug, item.provider.id) },
                                    hasDub = item.hasDub,
                                    hasSub = item.hasSub,
                                    modifier = Modifier.width(posterWidth),
                                    testTag = "today_schedule_card_${item.slug}"
                                )
                            }
                        }
                    }
                }
            }
        }

        if (distinctAiring.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = stringResource(R.string.section_airing_spotlight),
                        accentLabel = "${distinctAiring.size}",
                        actionLabel = stringResource(R.string.home_see_all),
                        onActionClick = { onOpenCategory("emision", "") }
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            items = distinctAiring,
                            key = { _, anime -> "air_${anime.provider.id}_${anime.slug}" }
                        ) { index, anime ->
                            val sharedKey = posterSharedKey(anime.provider.id, anime.slug)
                            StaggeredReveal(index = index, maxStaggerItems = 5) {
                                AnimePosterCard(
                                    title = anime.title,
                                    coverUrl = anime.coverUrl,
                                    badge = anime.type.ifBlank { "Emisión" },
                                    subtitle = anime.episodeBadge,
                                    sharedElementKey = if (sharedKey in airingKeys) sharedKey else null,
                                    onClick = { onOpenAnime(anime.slug, anime.provider.id) },
                                    hasDub = anime.hasDub,
                                    hasSub = anime.hasSub,
                                    modifier = Modifier.width(posterWidth),
                                    testTag = "airing_card_${anime.slug}"
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section: Anime Movies
        if (distinctMovies.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = stringResource(R.string.section_movies),
                        accentLabel = "${distinctMovies.size}",
                        actionLabel = stringResource(R.string.home_see_all),
                        onActionClick = { onOpenCategory("", "peliculas") }
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            items = distinctMovies,
                            key = { _, anime -> "mov_${anime.provider.id}_${anime.slug}" }
                        ) { index, anime ->
                            val sharedKey = posterSharedKey(anime.provider.id, anime.slug)
                            StaggeredReveal(index = index, maxStaggerItems = 5) {
                                AnimePosterCard(
                                    title = anime.title,
                                    coverUrl = anime.coverUrl,
                                    badge = anime.type.ifBlank { "Película" },
                                    subtitle = anime.episodeBadge,
                                    sharedElementKey = if (sharedKey in moviesKeys) sharedKey else null,
                                    onClick = { onOpenAnime(anime.slug, anime.provider.id) },
                                    hasDub = anime.hasDub,
                                    hasSub = anime.hasSub,
                                    modifier = Modifier.width(posterWidth),
                                    testTag = "movie_card_${anime.slug}"
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section: OVAs & Specials
        if (distinctOvas.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = stringResource(R.string.section_ovas),
                        accentLabel = "${distinctOvas.size}",
                        actionLabel = stringResource(R.string.home_see_all),
                        onActionClick = { onOpenCategory("", "ovas") }
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            items = distinctOvas,
                            key = { _, anime -> "ova_${anime.provider.id}_${anime.slug}" }
                        ) { index, anime ->
                            val sharedKey = posterSharedKey(anime.provider.id, anime.slug)
                            StaggeredReveal(index = index, maxStaggerItems = 5) {
                                AnimePosterCard(
                                    title = anime.title,
                                    coverUrl = anime.coverUrl,
                                    badge = anime.type.ifBlank { "OVA" },
                                    subtitle = anime.episodeBadge,
                                    sharedElementKey = if (sharedKey in ovasKeys) sharedKey else null,
                                    onClick = { onOpenAnime(anime.slug, anime.provider.id) },
                                    hasDub = anime.hasDub,
                                    hasSub = anime.hasSub,
                                    modifier = Modifier.width(posterWidth),
                                    testTag = "ova_card_${anime.slug}"
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section: Completed Series for Binge-Watching
        if (distinctCompleted.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = stringResource(R.string.section_completed),
                        accentLabel = "${distinctCompleted.size}",
                        actionLabel = stringResource(R.string.home_see_all),
                        onActionClick = { onOpenCategory("finalizado", "") }
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            items = distinctCompleted,
                            key = { _, anime -> "comp_${anime.provider.id}_${anime.slug}" }
                        ) { index, anime ->
                            val sharedKey = posterSharedKey(anime.provider.id, anime.slug)
                            StaggeredReveal(index = index, maxStaggerItems = 5) {
                                AnimePosterCard(
                                    title = anime.title,
                                    coverUrl = anime.coverUrl,
                                    badge = anime.status.ifBlank { "Finalizado" },
                                    subtitle = anime.type,
                                    sharedElementKey = if (sharedKey in completedKeys) sharedKey else null,
                                    onClick = { onOpenAnime(anime.slug, anime.provider.id) },
                                    hasDub = anime.hasDub,
                                    hasSub = anime.hasSub,
                                    modifier = Modifier.width(posterWidth),
                                    testTag = "completed_card_${anime.slug}"
                                )
                            }
                        }
                    }
                }
            }
        }

        if (distinctRecent.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        title = stringResource(R.string.section_recent_animes),
                        accentLabel = "${distinctRecent.size}",
                        actionLabel = stringResource(R.string.home_see_all),
                        onActionClick = onOpenExplore
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        itemsIndexed(
                            items = distinctRecent,
                            key = { _, anime -> "rec_${anime.provider.id}_${anime.slug}" }
                        ) { index, anime ->
                            val sharedKey = posterSharedKey(anime.provider.id, anime.slug)
                            val uniqueKey = if (
                                sharedKey !in featuredKeys &&
                                sharedKey !in favoriteKeys &&
                                sharedKey !in todayScheduleKeys &&
                                sharedKey !in airingKeys &&
                                sharedKey !in moviesKeys &&
                                sharedKey !in ovasKeys &&
                                sharedKey !in completedKeys
                            ) {
                                sharedKey
                            } else null
                            StaggeredReveal(index = index, maxStaggerItems = 5) {
                                AnimePosterCard(
                                    title = anime.title,
                                    coverUrl = anime.coverUrl,
                                    badge = anime.episodeBadge.ifBlank { anime.type },
                                    subtitle = if (anime.episodeBadge.isNotBlank()) anime.type else "",
                                    sharedElementKey = uniqueKey,
                                    onClick = { onOpenAnime(anime.slug, anime.provider.id) },
                                    hasDub = anime.hasDub,
                                    hasSub = anime.hasSub,
                                    modifier = Modifier.width(posterWidth),
                                    testTag = "recent_card_${anime.slug}"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeSurpriseActionButton(
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val actionShape = CircleShape
    Surface(
        onClick = onClick,
        shape = actionShape,
        color = accentColor.copy(alpha = 0.20f),
        border = BorderStroke(
            width = 1.2.dp,
            brush = Brush.horizontalGradient(
                listOf(accentColor.copy(alpha = 0.85f), MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f))
            )
        ),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("home_surprise_button")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.home_surprise_me),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HomeSecondaryActionButton(
    label: String,
    icon: ImageVector,
    iconTint: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val actionShape = CircleShape
    Surface(
        onClick = onClick,
        shape = actionShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.horizontalGradient(
                listOf(iconTint.copy(alpha = 0.48f), MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
            )
        ),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FeaturedHeroCarousel(
    items: List<AnimeSummary>,
    heroPalette: CoverPalette,
    onActiveHeroChanged: (String?) -> Unit,
    onOpenAnime: (slug: String, providerId: String) -> Unit
) {
    val uniqueItems = remember(items) {
        com.example.data.JkAnimeParser.deduplicateDistinctAnimes(items)
            .distinctBy { "${it.provider.id}_${it.slug}" }
    }
    if (uniqueItems.isEmpty()) return

    val pagerState = rememberPagerState(pageCount = { uniqueItems.size })
    val lifecycleOwner = LocalLifecycleOwner.current
    var lastClickAtMs by remember { mutableLongStateOf(0L) }

    val triggerOpen: (AnimeSummary) -> Unit = remember(onOpenAnime) {
        { anime ->
            val now = System.currentTimeMillis()
            if (now - lastClickAtMs >= 500L) {
                lastClickAtMs = now
                onOpenAnime(anime.slug, anime.provider.id)
            }
        }
    }

    LaunchedEffect(pagerState, uniqueItems) {
        snapshotFlow { uniqueItems.getOrNull(pagerState.currentPage)?.coverUrl }
            .distinctUntilChanged()
            .collect { url -> onActiveHeroChanged(url) }
    }

    LaunchedEffect(lifecycleOwner, pagerState, uniqueItems.size) {
        if (uniqueItems.size <= 1) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(5_500L)
                if (!pagerState.isScrollInProgress) {
                    val next = (pagerState.currentPage + 1) % uniqueItems.size
                    pagerState.animateScrollToPage(next)
                }
            }
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(
            state = pagerState,
            key = { page ->
                val item = uniqueItems[page]
                "${item.provider.id}_${item.slug}"
            },
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val anime = uniqueItems[page]
            val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                .absoluteValue
                .coerceIn(0f, 1f)
            val cardScale = 1f - (0.05f * pageOffset)
            val cardAlpha = 1f - (0.22f * pageOffset)

            val heroShape = RoundedCornerShape(26.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(352.dp)
                    .graphicsLayer {
                        scaleX = cardScale
                        scaleY = cardScale
                        alpha = cardAlpha
                    }
                    .clip(heroShape)
                    .border(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.28f),
                                heroPalette.vibrant.copy(alpha = 0.32f),
                                Color.White.copy(alpha = 0.06f)
                            )
                        ),
                        shape = heroShape
                    )
                    .clickable { triggerOpen(anime) }
                    .testTag("hero_card_${anime.slug}")
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_cinema_backdrop_1795549224193),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (anime.coverUrl.isNotBlank()) {
                    AsyncImage(
                        model = anime.coverUrl,
                        contentDescription = stringResource(R.string.cd_poster, anime.title),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color(0x4007090F),
                                    0.30f to Color.Transparent,
                                    0.58f to Color(0x9607090F),
                                    0.82f to Color(0xE807090F),
                                    1.0f to Color(0xFC07090F)
                                )
                            )
                        )
                )

                // Editorial Top Badges
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = Color(0xA607090F),
                        shape = CircleShape,
                        border = BorderStroke(0.8.dp, heroPalette.vibrant.copy(alpha = 0.72f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(heroPalette.vibrant)
                            )
                            Text(
                                text = "DESTACADO",
                                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }

                    if (uniqueItems.size > 1) {
                        Surface(
                            color = Color(0x99090B12),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                        ) {
                            Text(
                                text = "${page + 1} / ${uniqueItems.size}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White.copy(alpha = 0.9f),
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(18.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (anime.type.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondary,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = anime.type,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (anime.episodeBadge.isNotBlank()) {
                            Surface(
                                color = Color.White.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = anime.episodeBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (anime.hasDub) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = if (anime.hasSub) "SUB · LATINO" else "LATINO",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        } else if (anime.hasSub) {
                            Surface(
                                color = Color.White.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "SUB",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                    if (anime.type.isNotBlank() || anime.episodeBadge.isNotBlank() || anime.hasDub || anime.hasSub) {
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    Text(
                        text = com.example.data.JkAnimeParser.cleanTitleSuffix(anime.title),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Black,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    val heroSubtitle = remember(anime.synopsisSnippet, anime.status, anime.type) {
                        anime.synopsisSnippet.trim().ifBlank {
                            listOf(anime.status.trim(), anime.type.trim())
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                        }
                    }
                    if (heroSubtitle.isNotBlank()) {
                        Spacer(modifier = Modifier.height(5.dp))
                        Text(
                            text = heroSubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.84f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { triggerOpen(anime) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = heroPalette.vibrant,
                                contentColor = Color.White
                            ),
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 0.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .border(
                                    width = 1.dp,
                                    color = Color.White.copy(alpha = 0.30f),
                                    shape = CircleShape
                                )
                                .testTag("hero_watch_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.hero_watch_now),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        OutlinedButton(
                            onClick = { triggerOpen(anime) },
                            shape = CircleShape,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.36f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Color(0x9C07090F),
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .height(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.hero_details),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        if (uniqueItems.size > 1) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.76f),
                shape = CircleShape,
                border = BorderStroke(
                    0.8.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    repeat(uniqueItems.size) { index ->
                        val selected = pagerState.currentPage == index
                        val dotWidth by animateDpAsState(
                            targetValue = if (selected) 22.dp else 7.dp,
                            animationSpec = tween(220),
                            label = "hero_dot_width"
                        )
                        val dotColor by animateColorAsState(
                            targetValue = if (selected) heroPalette.vibrant else MaterialTheme.colorScheme.outline,
                            animationSpec = tween(220),
                            label = "hero_dot_color"
                        )
                        Box(
                            modifier = Modifier
                                .height(6.dp)
                                .width(dotWidth)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingCard(
    entry: WatchHistoryEntry,
    onClick: () -> Unit
) {
    val progress = if (entry.durationMs > 0L) {
        (entry.positionMs.toFloat() / entry.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0.15f
    val progressPercent = remember(entry.positionMs, entry.durationMs) {
        if (entry.durationMs > 0L) {
            ((entry.positionMs.toFloat() / entry.durationMs.toFloat()) * 100f)
                .toInt()
                .coerceIn(1, 99)
        } else null
    }
    val remainingLabel = remember(entry.positionMs, entry.durationMs) {
        if (entry.durationMs > 0L) {
            val remMin = ((entry.durationMs - entry.positionMs).coerceAtLeast(0L) / 60_000L).toInt()
            when {
                remMin <= 0 -> "Casi terminado"
                remMin == 1 -> "Queda 1 min"
                else -> "Quedan $remMin min"
            }
        } else {
            "Episodio ${entry.episodeNumber}"
        }
    }
    val cardShape = RoundedCornerShape(20.dp)

    Surface(
        modifier = Modifier
            .width(264.dp)
            .tvFocusHighlight(shape = cardShape)
            .clip(cardShape)
            .clickable(onClick = onClick)
            .testTag("continue_card_${entry.animeSlug}_${entry.episodeNumber}"),
        shape = cardShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        tonalElevation = 2.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.22f),
                    Color.White.copy(alpha = 0.06f)
                )
            )
        )
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(144.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_cinema_backdrop_1795549224193),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (entry.coverUrl.isNotBlank()) {
                    AsyncImage(
                        model = entry.coverUrl,
                        contentDescription = stringResource(R.string.cd_poster, entry.animeTitle),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color(0x4506080E),
                                    0.45f to Color(0x2806080E),
                                    1.0f to Color(0xD606080E)
                                )
                            )
                        )
                )
                Surface(
                    color = Color(0xBD080B13),
                    shape = CircleShape,
                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Text(
                            text = "Ep. ${entry.episodeNumber}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.34f),
                                    Color.White.copy(alpha = 0.06f)
                                )
                            )
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = Color(0xCE090D16),
                        shape = CircleShape,
                        border = BorderStroke(
                            1.3.dp,
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary,
                                    Color.White.copy(alpha = 0.72f)
                                )
                            )
                        ),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.hero_watch_now),
                                tint = Color.White,
                                modifier = Modifier.size(27.dp)
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.White.copy(alpha = 0.20f))
                ) {
                    Box(
                        modifier = Modifier
                            .height(4.dp)
                            .fillMaxWidth(progress)
                            .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary,
                                        MaterialTheme.colorScheme.secondary
                                    )
                                )
                            )
                    )
                }
            }
            Column(
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = entry.animeTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = remainingLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (progressPercent != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            shape = CircleShape,
                            border = BorderStroke(
                                0.8.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            )
                        ) {
                            Text(
                                text = "$progressPercent%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
