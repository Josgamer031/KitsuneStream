package com.example.ui.screens

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.ScheduleTimeZoneHelper
import com.example.ui.components.AnimeJpEyebrow
import com.example.ui.components.AnimePosterCard
import com.example.ui.components.EmptyStateView
import com.example.ui.components.ErrorStateView
import com.example.ui.components.ExploreLoadingSkeleton
import com.example.ui.components.LocalAppWallpaperConfig
import com.example.ui.components.StaggeredReveal
import com.example.ui.components.animeAtmosphericHeader
import com.example.ui.components.posterSharedKey
import com.example.ui.viewmodel.ScheduleUiState
import com.example.ui.viewmodel.ScheduleViewModel
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(
    viewModel: ScheduleViewModel,
    onOpenAnime: (slug: String, providerId: String) -> Unit,
    onUnlockCloudflare: (targetUrl: String, onUnlocked: () -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val use24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    LaunchedEffect(use24Hour) {
        viewModel.setUse24HourFormat(use24Hour)
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val selectedProvider by viewModel.selectedProvider.collectAsStateWithLifecycle()
    val selectedDayIndex by viewModel.selectedDayIndex.collectAsStateWithLifecycle()
    val selectedTimeZoneId by viewModel.selectedTimeZoneId.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    var showTimeZoneSheet by remember { mutableStateOf(false) }

    val effectiveTimeZone = remember(selectedTimeZoneId) {
        ScheduleTimeZoneHelper.resolveTargetTimeZone(selectedTimeZoneId)
    }
    val activeZoneLabel = remember(selectedTimeZoneId) {
        ScheduleTimeZoneHelper.formatCountryTimezoneLabel(selectedTimeZoneId)
    }
    val todayDayKey = remember(selectedTimeZoneId) {
        ScheduleTimeZoneHelper.todayDayKey(effectiveTimeZone)
    }

    val wallpaperEnabled = LocalAppWallpaperConfig.current.isEnabled

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(if (wallpaperEnabled) Color.Transparent else MaterialTheme.colorScheme.background)
    ) {
        // Unified Atmospheric Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animeAtmosphericHeader(
                    primaryAccent = MaterialTheme.colorScheme.primary,
                    secondaryAccent = MaterialTheme.colorScheme.secondary,
                    baseColor = if (wallpaperEnabled) Color.Transparent else MaterialTheme.colorScheme.background
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    AnimeJpEyebrow(
                        jpText = "放送予定 · EMISIÓN",
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.schedule_title),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                    shape = CircleShape,
                    border = BorderStroke(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.16f)
                    )
                ) {
                    IconButton(
                        onClick = { viewModel.loadSchedule(isRefresh = true) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("schedule_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.cd_refresh),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Local country & timezone pill (auto-detected or user-chosen, matching AnimeGratis style)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showTimeZoneSheet = true
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .testTag("schedule_timezone_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Hora según país: $activeZoneLabel",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.schedule_timezone_sheet_title),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { viewModel.loadSchedule(isRefresh = true, provider = selectedProvider) },
            modifier = Modifier.fillMaxSize()
        ) {
            AnimatedContent(
                targetState = selectedProvider,
                transitionSpec = {
                    val forward = targetState.ordinal > initialState.ordinal
                    (slideInHorizontally(tween(240)) { if (forward) it / 8 else -it / 8 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(180)) { if (forward) -it / 10 else it / 10 } + fadeOut(tween(180)))
                },
                label = "schedule_provider_transition",
                modifier = Modifier.fillMaxSize()
            ) { _ ->
                when (val state = uiState) {
                    is ScheduleUiState.Loading -> {
                        ExploreLoadingSkeleton()
                    }

                    is ScheduleUiState.Error -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            ErrorStateView(
                                message = state.message,
                                onRetry = { viewModel.loadSchedule(isRefresh = false, provider = selectedProvider) },
                                onUnlockCloudflare = state.blockedUrl?.let { blocked ->
                                    {
                                        onUnlockCloudflare(blocked) {
                                            viewModel.loadSchedule(isRefresh = false, provider = selectedProvider)
                                        }
                                    }
                                }
                            )
                        }
                    }

                    is ScheduleUiState.Success -> {
                        val days = state.schedule.days
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (days.isNotEmpty()) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    itemsIndexed(days) { index, day ->
                                        val selected = index == selectedDayIndex
                                        val isToday = day.dayKey == todayDayKey
                                        val chipScale by animateFloatAsState(
                                            targetValue = if (selected) 1.04f else 1f,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMedium
                                            ),
                                            label = "schedule_day_scale"
                                        )
                                        Surface(
                                            onClick = {
                                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                viewModel.selectDay(index)
                                            },
                                            shape = CircleShape,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                                            },
                                            border = BorderStroke(
                                                width = if (selected) 1.1.dp else 0.8.dp,
                                                color = if (selected) {
                                                    Color.White.copy(alpha = 0.34f)
                                                } else {
                                                    Color.White.copy(alpha = 0.14f)
                                                }
                                            ),
                                            shadowElevation = if (selected) 8.dp else 0.dp,
                                            modifier = Modifier
                                                .scale(chipScale)
                                                .heightIn(min = 44.dp)
                                                .testTag("schedule_day_${day.dayKey}")
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                            ) {
                                                if (isToday) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(6.dp)
                                                            .background(
                                                                if (selected) Color.White else MaterialTheme.colorScheme.secondary,
                                                                CircleShape
                                                            )
                                                    )
                                                }
                                                Text(
                                                    text = if (isToday) "${day.dayLabel} · Hoy" else day.dayLabel,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                                                )
                                                if (day.items.isNotEmpty()) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = if (selected) {
                                                            Color.White.copy(alpha = 0.22f)
                                                        } else {
                                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                                        }
                                                    ) {
                                                        Text(
                                                            text = "${day.items.size}",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = if (selected) Color.White else MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            AnimatedContent(
                                targetState = selectedDayIndex,
                                transitionSpec = {
                                    val forward = targetState > initialState
                                    (slideInHorizontally(tween(240)) { if (forward) it / 8 else -it / 8 } + fadeIn(tween(200))) togetherWith
                                        (slideOutHorizontally(tween(180)) { if (forward) -it / 10 else it / 10 } + fadeOut(tween(180)))
                                },
                                label = "schedule_day_grid",
                                modifier = Modifier.fillMaxSize()
                            ) { dayIdx ->
                                val activeDay = days.getOrNull(dayIdx)
                                val items = activeDay?.items.orEmpty()
                                if (items.isEmpty()) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        EmptyStateView(
                                            title = stringResource(R.string.schedule_empty_title),
                                            subtitle = stringResource(R.string.schedule_empty_subtitle)
                                        )
                                    }
                                } else {
                                    val activeProvider = state.schedule.provider
                                    val savedScroll = remember(activeProvider, dayIdx) {
                                        viewModel.getScrollPosition(activeProvider, dayIdx)
                                    }
                                    val gridState = remember(activeProvider, dayIdx) {
                                        LazyGridState(
                                            firstVisibleItemIndex = savedScroll.first,
                                            firstVisibleItemScrollOffset = savedScroll.second
                                        )
                                    }
                                    val tabReselect = com.example.ui.components.LocalTabReselectEvent.current
                                    LaunchedEffect(tabReselect, gridState) {
                                        if (tabReselect.first == "nav_schedule" && tabReselect.second > 0) {
                                            gridState.animateScrollToItem(0)
                                        }
                                    }
                                    LaunchedEffect(gridState, activeProvider, dayIdx) {
                                        snapshotFlow {
                                            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                                        }.collect { (idx, off) ->
                                            viewModel.saveScrollPosition(activeProvider, dayIdx, idx, off)
                                        }
                                    }
                                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                        val isWide = maxWidth >= 600.dp
                                        val tileMinSize = when {
                                            maxWidth >= 900.dp -> 168.dp
                                            isWide -> 152.dp
                                            else -> 136.dp
                                        }
                                        val horizontalPadding = if (isWide) 24.dp else 16.dp
                                        val spacing = if (isWide) 16.dp else 12.dp
                                        val vSpacing = if (isWide) 16.dp else 14.dp

                                        LazyVerticalGrid(
                                            state = gridState,
                                            columns = GridCells.Adaptive(tileMinSize),
                                            contentPadding = PaddingValues(
                                                start = horizontalPadding,
                                                end = horizontalPadding,
                                                top = 14.dp,
                                                bottom = 24.dp + com.example.ui.components.LocalBottomDockPadding.current
                                            ),
                                            horizontalArrangement = Arrangement.spacedBy(spacing),
                                            verticalArrangement = Arrangement.spacedBy(vSpacing),
                                            modifier = Modifier.fillMaxSize()
                                        ) {
                                            itemsIndexed(
                                                items = items,
                                                key = { _, item -> "${item.provider.id}_${activeDay?.dayKey}_${item.slug}" }
                                            ) { index, item ->
                                                StaggeredReveal(index = index, maxStaggerItems = 8) {
                                                    AnimePosterCard(
                                                        title = item.title,
                                                        coverUrl = item.coverUrl,
                                                        badge = item.releaseTime.ifBlank { activeDay?.dayLabel.orEmpty() },
                                                        subtitle = item.episodeLabel,
                                                        sharedElementKey = posterSharedKey(item.provider.id, item.slug),
                                                        onClick = { onOpenAnime(item.slug, item.provider.id) },
                                                        hasDub = item.hasDub,
                                                        hasSub = item.hasSub,
                                                        modifier = Modifier.animateItem(),
                                                        testTag = "schedule_card_${item.slug}"
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTimeZoneSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val nowMillis = remember(showTimeZoneSheet) { System.currentTimeMillis() }
        ModalBottomSheet(
            onDismissRequest = { showTimeZoneSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.schedule_timezone_sheet_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.schedule_timezone_sheet_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(ScheduleTimeZoneHelper.COUNTRY_PRESETS, key = { it.zoneId }) { option ->
                        val isSelected = selectedTimeZoneId == option.zoneId
                        val optionTz = remember(option.zoneId) {
                            ScheduleTimeZoneHelper.resolveTargetTimeZone(option.zoneId)
                        }
                        val cal = remember(optionTz, nowMillis) {
                            Calendar.getInstance(optionTz).apply { timeInMillis = nowMillis }
                        }
                        val liveTime = ScheduleTimeZoneHelper.formatClock(
                            hour24 = cal.get(Calendar.HOUR_OF_DAY),
                            minute = cal.get(Calendar.MINUTE),
                            use24Hour = use24Hour
                        )
                        val offsetLabel = ScheduleTimeZoneHelper.formatUtcOffset(optionTz, nowMillis)

                        Surface(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.setScheduleTimeZoneId(option.zoneId)
                                showTimeZoneSheet = false
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                            },
                            border = BorderStroke(
                                width = if (isSelected) 1.2.dp else 0.7.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("schedule_tz_${option.zoneId.ifBlank { "auto" }}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = option.countryName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                    Text(
                                        text = "${option.regionHint} · $liveTime ($offsetLabel)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
