package com.cybernerd404.fairsplit.presentation.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshIndicator
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import com.cybernerd404.fairsplit.presentation.epics.create.CreateEpicScreen
import com.cybernerd404.fairsplit.presentation.expense.add.AddExpenseScreen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.koin.getScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.Tab
import cafe.adriel.voyager.navigator.tab.TabOptions
import com.cybernerd404.fairsplit.domain.model.Epic
import com.cybernerd404.fairsplit.domain.model.UserProfile
import com.cybernerd404.fairsplit.presentation.components.*
import com.cybernerd404.fairsplit.presentation.epics.detail.EpicDetailScreen
import com.cybernerd404.fairsplit.presentation.expense.detail.ExpenseDetailScreen
import com.cybernerd404.fairsplit.theme.FairSplitColors
import kotlin.math.abs

object HomeTab : Tab {
    override val options: TabOptions
        @Composable
        get() = TabOptions(
            index = 0u,
            title = "Home",
            icon = null
        )

    @OptIn(ExperimentalMaterialApi::class)
    @Composable
    override fun Content() {
        val viewModel = getScreenModel<HomeViewModel>()
        val overviewState by viewModel.overviewState.collectAsState()
        val isRefreshing by viewModel.isRefreshing.collectAsState()
        val syncState by viewModel.syncState.collectAsState()
        val cardSyncStates by viewModel.cardSyncStates.collectAsState()
        val navigator = LocalNavigator.currentOrThrow.parent ?: LocalNavigator.currentOrThrow

        val pullRefreshState = rememberPullRefreshState(
            refreshing = isRefreshing,
            onRefresh = { viewModel.refresh() }
        )

        LaunchedEffect(Unit) {
            viewModel.loadData()
        }

        val listState = rememberLazyListState()

        var showJoinModal by remember { mutableStateOf(false) }
        var showUpiPromptDialog by remember { mutableStateOf(false) }
        var showEditProfileModal by remember { mutableStateOf(false) }

        val currentUser = overviewState.data?.userProfile
        LaunchedEffect(overviewState, currentUser?.upiId, showEditProfileModal) {
            if (overviewState.isSuccess() &&
                currentUser != null &&
                com.cybernerd404.fairsplit.data.local.LocalDatabase.isLoggedIn() &&
                currentUser.upiId.isBlank() &&
                !com.cybernerd404.fairsplit.data.local.LocalDatabase.getDismissUpiPrompt() &&
                !com.cybernerd404.fairsplit.data.local.SessionManager.upiPromptShownThisSession &&
                !showEditProfileModal
            ) {
                showUpiPromptDialog = true
            } else if (currentUser != null && currentUser.upiId.isNotBlank()) {
                showUpiPromptDialog = false
            }
        }

        if (showUpiPromptDialog) {
            com.cybernerd404.fairsplit.presentation.components.UpiSetupPromptDialog(
                onSetupClick = {
                    com.cybernerd404.fairsplit.data.local.SessionManager.upiPromptShownThisSession = true
                    showUpiPromptDialog = false
                    showEditProfileModal = true
                },
                onCancelClick = {
                    com.cybernerd404.fairsplit.data.local.SessionManager.upiPromptShownThisSession = true
                    showUpiPromptDialog = false
                },
                onNeverRemindClick = {
                    com.cybernerd404.fairsplit.data.local.LocalDatabase.setDismissUpiPrompt(true)
                    com.cybernerd404.fairsplit.data.local.SessionManager.upiPromptShownThisSession = true
                    showUpiPromptDialog = false
                }
            )
        }

        if (showEditProfileModal && currentUser != null) {
            com.cybernerd404.fairsplit.presentation.settings.EditProfileModal(
                profile = currentUser,
                focusUpiOnOpen = true,
                onDismiss = { showEditProfileModal = false },
                onSave = { name, email, phone, upiId, avatarUrl ->
                    viewModel.updateProfile(name, email, phone, upiId, avatarUrl)
                    showEditProfileModal = false
                }
            )
        }

        if (showJoinModal) {
            com.cybernerd404.fairsplit.presentation.epics.JoinEpicModal(
                onDismiss = { showJoinModal = false },
                onJoined = { epic ->
                    showJoinModal = false
                    navigator.push(EpicDetailScreen(epicId = epic.id))
                }
            )
        }

        AppBackground {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pullRefresh(pullRefreshState)
            ) {
                when {
                overviewState.isLoading() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
                overviewState.isError() -> {
                    ErrorState(
                        message = overviewState.error?.message ?: "Failed to load overview",
                        onRetry = { viewModel.loadData() }
                    )
                }
                overviewState.isSuccess() && overviewState.data != null -> {
                    val data = overviewState.data!!

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(top = 16.dp, bottom = 90.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        // User Header
                        item(key = "home_header") {
                            HomeHeader(userProfile = data.userProfile)
                        }

                        // Relationship Graph: YOU ↔ EPICS (with integrated open typography net balance)
                        item(key = "home_constellation") {
                            HomeConstellationGraph(
                                userProfile = data.userProfile,
                                epics = data.activeEpics,
                                cardSyncStates = cardSyncStates,
                                onEpicClick = { epic ->
                                    navigator.push(EpicDetailScreen(epicId = epic.id))
                                },
                                onCreateEpicClick = {
                                    navigator.push(CreateEpicScreen())
                                },
                                onJoinEpicClick = {
                                    showJoinModal = true
                                }
                            )
                        }

                        // Active Epics Carousel / Row
                        item(key = "home_epics_row") {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Active Epics",
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${data.activeEpics.size} active",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                if (data.activeEpics.isEmpty()) {
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(20.dp))
                                            .clickable { navigator.push(CreateEpicScreen()) },
                                        shape = RoundedCornerShape(20.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(18.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(46.dp)
                                                    .clip(CircleShape)
                                                    .background(FairSplitColors.PrimaryGreen.copy(alpha = 0.15f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Groups,
                                                    contentDescription = null,
                                                    tint = FairSplitColors.PrimaryGreen
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(14.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Start Your First Epic",
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 15.sp,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = "Create a group or join via link to split expenses with friends.",
                                                    fontSize = 12.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.Default.ArrowForward,
                                                contentDescription = null,
                                                tint = FairSplitColors.PrimaryGreen,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                } else {
                                    val epicsRowState = rememberLazyListState()
                                    val topEpicId = data.activeEpics.firstOrNull()?.id
                                    LaunchedEffect(topEpicId) {
                                        if (topEpicId != null) {
                                            epicsRowState.animateScrollToItem(0)
                                        }
                                    }
                                    LazyRow(
                                        state = epicsRowState,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        contentPadding = PaddingValues(horizontal = 2.dp)
                                    ) {
                                        items(
                                            items = data.activeEpics,
                                            key = { it.inviteCode.ifBlank { it.id }.lowercase() }
                                        ) { epic ->
                                            val epicSyncState = cardSyncStates[epic.id] ?: epic.syncStatus.toSyncVisualState()
                                            EpicSummaryCard(
                                                epic = epic,
                                                syncVisualState = epicSyncState,
                                                onClick = {
                                                    navigator.push(EpicDetailScreen(epicId = epic.id))
                                                },
                                                onRetrySyncClick = { viewModel.retrySyncNow() },
                                                modifier = Modifier.animateItem()
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Recent Activity Section
                        item(key = "home_recent_title") {
                            Text(
                                text = "Recent Activity",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }

                        if (data.recentExpenses.isEmpty()) {
                            item(key = "home_empty_activity") {
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(20.dp))
                                        .clickable { navigator.push(AddExpenseScreen()) },
                                    shape = RoundedCornerShape(20.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(18.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(46.dp)
                                                .clip(CircleShape)
                                                .background(FairSplitColors.AccentCyan.copy(alpha = 0.15f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ReceiptLong,
                                                contentDescription = null,
                                                tint = FairSplitColors.AccentCyan
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "No Recent Activity",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = "When you or friends add expenses, they will appear here in real-time.",
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Default.Add,
                                            contentDescription = null,
                                            tint = FairSplitColors.AccentCyan,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            items(data.recentExpenses, key = { it.id }) { expense ->
                                val expenseSyncState = cardSyncStates[expense.id] ?: expense.syncStatus.toSyncVisualState()
                                ExpenseCard(
                                    expense = expense,
                                    syncVisualState = expenseSyncState,
                                    onClick = {
                                        navigator.push(ExpenseDetailScreen(expenseId = expense.id))
                                    },
                                    onRetrySyncClick = { viewModel.retrySyncNow() },
                                    modifier = Modifier.animateItem()
                                )
                            }
                        }
                    }
                }
            }

            HomeCenterSyncOverlay(
                activeEpics = overviewState.data?.activeEpics ?: emptyList(),
                cardSyncStates = cardSyncStates,
                isOfflineOrBackedOff = syncState.isOfflineOrBackedOff && !syncState.isSyncing,
                onRetryClick = { viewModel.retrySyncNow() },
                modifier = Modifier.align(Alignment.Center)
            )

            PullRefreshIndicator(
                refreshing = isRefreshing,
                state = pullRefreshState,
                modifier = Modifier.align(Alignment.TopCenter),
                backgroundColor = FairSplitColors.DarkSurfaceCard,
                contentColor = FairSplitColors.PrimaryGreen
            )
        }
    }
}
}

@Composable
private fun HomeHeader(
    userProfile: UserProfile
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = "Welcome back,",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = userProfile.name.ifBlank { "Friend" },
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        // User Avatar Circle
        UserAvatar(
            name = userProfile.name,
            avatarUrl = userProfile.avatarUrl,
            avatarInitials = userProfile.avatarInitials,
            size = 46.dp,
            fontSize = 15.sp
        )
    }
}

@Composable
private fun EpicSummaryCard(
    epic: Epic,
    syncVisualState: SyncVisualState = epic.syncStatus.toSyncVisualState(),
    onClick: () -> Unit,
    onRetrySyncClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isOwe = epic.yourBalance < -0.01
    val isGet = epic.yourBalance > 0.01

    val balanceColor = when {
        isOwe -> FairSplitColors.NegativeRed
        isGet -> FairSplitColors.PositiveGreen
        else -> FairSplitColors.SettledGrey
    }

    val balanceText = when {
        isOwe -> "You owe ₹${abs(epic.yourBalance).toInt()}"
        isGet -> "You get ₹${epic.yourBalance.toInt()}"
        else -> "Settled"
    }

    val cardShape = RoundedCornerShape(20.dp)
    val isPendingSkeleton = syncVisualState == SyncVisualState.PENDING || syncVisualState == SyncVisualState.SYNCING

    Card(
        modifier = modifier
            .width(200.dp)
            .border(1.dp, MaterialTheme.colorScheme.outline, cardShape)
            .clip(cardShape)
            .syncCardAnimation(state = syncVisualState, shape = cardShape, isHorizontalEntry = true)
            .clickable { onClick() },
        shape = cardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Crossfade(
            targetState = isPendingSkeleton,
            animationSpec = tween(durationMillis = 250),
            label = "epic_summary_skeleton_crossfade"
        ) { showSkeleton ->
            if (showSkeleton) {
                EpicSyncSkeletonPlaceholder(
                    epicName = epic.name,
                    memberCount = epic.memberCount,
                    contentPadding = 14.dp,
                    titleFontSize = 13.sp,
                    primaryBarHeight = 14.dp
                )
            } else {
                Column(
                    modifier = Modifier.padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = epic.name.uppercase(),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        SyncCardCornerAction(
                            syncState = syncVisualState,
                            onRetrySyncClick = onRetrySyncClick
                        ) {
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = "₹${epic.totalSpent.toInt()} spent",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Text(
                        text = "${epic.memberCount} members",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(balanceColor.copy(alpha = 0.15f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = balanceText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = balanceColor
                        )
                    }
                }
            }
        }
    }
}
