package com.cybernerd404.fairsplit.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.cybernerd404.fairsplit.domain.model.SyncStatus
import kotlinx.coroutines.delay

/**
 * Explicit visual states for lightweight 60fps on-card sync animations.
 */
enum class SyncVisualState {
    IDLE,
    PENDING,
    SYNCING,
    SYNCED_FLASH,
    FAILED
}

val SyncAmberColor = Color(0xFFFFB74D)
val SyncGreenColor = Color(0xFF4CAF50)
val SyncRedColor = Color(0xFFEF5350)

fun SyncStatus.toSyncVisualState(): SyncVisualState = when (this) {
    SyncStatus.SYNCED -> SyncVisualState.IDLE
    SyncStatus.PENDING_CREATE,
    SyncStatus.PENDING_UPDATE,
    SyncStatus.PENDING_DELETE -> SyncVisualState.PENDING
    SyncStatus.SYNCING -> SyncVisualState.SYNCING
    SyncStatus.FAILED -> SyncVisualState.FAILED
}

/**
 * Lightweight 60fps on-card sync animation using only GPU-composited alpha pulsing
 * (`0.4f..0.9f`) and simple animated border color transitions — zero heavy Canvas
 * gradients, shadows, or blur redraws.
 */
fun Modifier.syncCardAnimation(
    state: SyncVisualState,
    shape: Shape,
    isHorizontalEntry: Boolean = false
): Modifier = composed {
    var wasPendingOrSyncing by remember {
        mutableStateOf(state == SyncVisualState.PENDING || state == SyncVisualState.SYNCING)
    }
    var localSyncedFlash by remember { mutableStateOf(false) }

    LaunchedEffect(state) {
        when (state) {
            SyncVisualState.PENDING,
            SyncVisualState.SYNCING -> {
                wasPendingOrSyncing = true
                localSyncedFlash = false
            }
            SyncVisualState.SYNCED_FLASH -> {
                wasPendingOrSyncing = false
                localSyncedFlash = true
                delay(1200L)
                localSyncedFlash = false
            }
            SyncVisualState.IDLE -> {
                if (wasPendingOrSyncing) {
                    wasPendingOrSyncing = false
                    localSyncedFlash = true
                    delay(1200L)
                    localSyncedFlash = false
                }
            }
            SyncVisualState.FAILED -> {
                wasPendingOrSyncing = false
                localSyncedFlash = false
            }
        }
    }

    val effectiveState = when {
        state == SyncVisualState.FAILED -> SyncVisualState.FAILED
        state == SyncVisualState.PENDING || state == SyncVisualState.SYNCING -> state
        state == SyncVisualState.SYNCED_FLASH || localSyncedFlash -> SyncVisualState.SYNCED_FLASH
        else -> SyncVisualState.IDLE
    }

    val isPulsing = effectiveState == SyncVisualState.PENDING || effectiveState == SyncVisualState.SYNCING
    val pulseAlpha: Float = if (isPulsing) {
        val infiniteTransition = rememberInfiniteTransition(label = "sync_alpha_pulse")
        val animatedAlpha by infiniteTransition.animateFloat(
            initialValue = 0.4f,
            targetValue = 0.9f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 750, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "card_pulse_alpha"
        )
        animatedAlpha
    } else {
        1f
    }

    val targetBorderColor = when (effectiveState) {
        SyncVisualState.PENDING,
        SyncVisualState.SYNCING -> SyncAmberColor
        SyncVisualState.SYNCED_FLASH -> SyncGreenColor
        SyncVisualState.FAILED -> SyncRedColor
        SyncVisualState.IDLE -> Color.Transparent
    }
    val borderColor by animateColorAsState(
        targetValue = targetBorderColor,
        animationSpec = tween(durationMillis = 250),
        label = "sync_border_color"
    )

    this
        .graphicsLayer { alpha = pulseAlpha }
        .then(
            if (borderColor != Color.Transparent) {
                Modifier.border(width = 1.5.dp, color = borderColor, shape = shape)
            } else {
                Modifier
            }
        )
}
