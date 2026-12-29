package com.cybernerd404.fairsplit.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cybernerd404.fairsplit.domain.model.Epic
import com.cybernerd404.fairsplit.domain.model.SyncStatus
import com.cybernerd404.fairsplit.theme.FairSplitColors
import kotlinx.coroutines.delay

/**
 * Renders the compact corner status icon for a card:
 * - On [SyncVisualState.FAILED]: clickable Retry icon.
 * - On [SyncVisualState.SYNCED_FLASH]: brief green CheckCircle icon.
 * - Otherwise: [restedContent] (e.g. a ChevronRight on navigation cards, or empty).
 */
@Composable
fun SyncCardCornerAction(
    syncState: SyncVisualState,
    onRetrySyncClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    restedContent: @Composable () -> Unit = {}
) {
    val visualKey = when (syncState) {
        SyncVisualState.FAILED -> 3
        SyncVisualState.SYNCED_FLASH -> 2
        SyncVisualState.PENDING, SyncVisualState.SYNCING -> 1
        else -> 0
    }

    Crossfade(
        targetState = visualKey,
        animationSpec = tween(durationMillis = 200),
        label = "card_corner_crossfade",
        modifier = modifier
    ) { key ->
        when (key) {
            3 -> {
                val clickMod = if (onRetrySyncClick != null) {
                    Modifier
                        .clip(CircleShape)
                        .background(FairSplitColors.NegativeRed.copy(alpha = 0.16f))
                        .clickable { onRetrySyncClick() }
                } else {
                    Modifier
                        .clip(CircleShape)
                        .background(FairSplitColors.NegativeRed.copy(alpha = 0.16f))
                }
                Box(
                    modifier = clickMod.size(22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Sync failed, tap to retry",
                        tint = FairSplitColors.NegativeRed,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            2 -> {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(FairSplitColors.PositiveGreen.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Synced",
                        tint = FairSplitColors.PositiveGreen,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            1 -> {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(SyncAmberColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.8.dp,
                        color = SyncAmberColor
                    )
                }
            }

            else -> restedContent()
        }
    }
}

/**
 * Lightweight 60fps skeleton card content shown while a newly created Epic is
 * syncing with the backend. Uses a simple alpha pulse (0.4f..0.9f) and LinearProgressIndicator.
 */
@Composable
fun EpicSyncSkeletonPlaceholder(
    epicName: String,
    memberCount: Int = 0,
    contentPadding: Dp,
    titleFontSize: TextUnit,
    primaryBarHeight: Dp = 14.dp
) {
    val pulseTransition = rememberInfiniteTransition(label = "epic_skeleton_pulse")
    val skeletonAlpha by pulseTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700),
            repeatMode = RepeatMode.Reverse
        ),
        label = "epic_skeleton_alpha"
    )

    Column(modifier = Modifier.padding(contentPadding)) {
        Text(
            text = epicName.uppercase(),
            fontSize = titleFontSize,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (memberCount > 0) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "$memberCount members",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = SyncAmberColor,
            trackColor = SyncAmberColor.copy(alpha = 0.18f)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.62f)
                .height(primaryBarHeight)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = skeletonAlpha))
        )
        Spacer(modifier = Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.42f)
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = skeletonAlpha))
        )
    }
}

/**
 * Lightweight 60fps centered waiting overlay on HomeScreen shown while a newly created
 * Epic is waiting to be confirmed by Render. Crossfades to a brief green confirmation
 * once synced and fades cleanly out without blocking Home navigation.
 */
@Composable
fun HomeCenterSyncOverlay(
    activeEpics: List<Epic>,
    cardSyncStates: Map<String, SyncVisualState>,
    isOfflineOrBackedOff: Boolean,
    onRetryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activePendingEpic = remember(activeEpics, cardSyncStates) {
        activeEpics.firstOrNull { epic ->
            val visualState = cardSyncStates[epic.id] ?: epic.syncStatus.toSyncVisualState()
            epic.syncStatus == SyncStatus.PENDING_CREATE ||
                visualState == SyncVisualState.PENDING ||
                visualState == SyncVisualState.SYNCING
        }
    }

    var trackedKey by remember { mutableStateOf<String?>(null) }
    var trackedName by remember { mutableStateOf("") }
    var showConfirmed by remember { mutableStateOf(false) }
    var dismissedKey by remember { mutableStateOf<String?>(null) }

    val pendingKey = activePendingEpic?.let { it.inviteCode.ifBlank { it.id }.lowercase() }

    LaunchedEffect(pendingKey, activeEpics, cardSyncStates) {
        if (activePendingEpic != null && pendingKey != null) {
            if (dismissedKey != pendingKey) {
                trackedKey = pendingKey
                trackedName = activePendingEpic.name
                showConfirmed = false
            }
        } else if (trackedKey != null) {
            val matched = activeEpics.firstOrNull {
                it.inviteCode.ifBlank { it.id }.lowercase() == trackedKey
            }
            if (matched != null && matched.syncStatus == SyncStatus.SYNCED) {
                showConfirmed = true
                delay(1100L)
            }
            showConfirmed = false
            trackedKey = null
        }
    }

    val isVisible = (activePendingEpic != null && pendingKey != dismissedKey) || showConfirmed

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.92f),
        exit = fadeOut(tween(260)) + scaleOut(tween(260), targetScale = 0.94f),
        modifier = modifier
    ) {
        val borderColor by animateColorAsState(
            targetValue = if (showConfirmed) SyncGreenColor else SyncAmberColor,
            animationSpec = tween(250),
            label = "center_sync_border"
        )

        Card(
            modifier = Modifier
                .widthIn(min = 230.dp, max = 300.dp)
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f)
            ),
            border = BorderStroke(1.5.dp, borderColor),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Crossfade(
                targetState = showConfirmed,
                animationSpec = tween(240),
                label = "center_sync_crossfade"
            ) { confirmed ->
                if (confirmed) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(SyncGreenColor.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Synced",
                                tint = SyncGreenColor,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "${trackedName.ifBlank { "Epic" }} synced!",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    val pulseTransition = rememberInfiniteTransition(label = "center_waiting_pulse")
                    val pulseAlpha by pulseTransition.animateFloat(
                        initialValue = 0.45f,
                        targetValue = 0.95f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 750),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "center_waiting_alpha"
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .size(30.dp)
                                    .align(Alignment.Center),
                                strokeWidth = 2.8.dp,
                                color = SyncAmberColor
                            )
                            IconButton(
                                onClick = {
                                    dismissedKey = pendingKey
                                    trackedKey = null
                                },
                                modifier = Modifier
                                    .size(24.dp)
                                    .align(Alignment.TopEnd)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Dismiss",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = if (isOfflineOrBackedOff) {
                                "Saved \"${trackedName.ifBlank { "Epic" }}\" offline"
                            } else {
                                "Finalizing \"${trackedName.ifBlank { "Epic" }}\"..."
                            },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.graphicsLayer { alpha = pulseAlpha }
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = if (isOfflineOrBackedOff) {
                                "Will auto-sync when connected"
                            } else {
                                "Confirming with server..."
                            },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = SyncAmberColor,
                            trackColor = SyncAmberColor.copy(alpha = 0.18f)
                        )

                        if (isOfflineOrBackedOff) {
                            Spacer(modifier = Modifier.height(4.dp))
                            TextButton(onClick = onRetryClick) {
                                Text(
                                    text = "Retry now",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SyncAmberColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
