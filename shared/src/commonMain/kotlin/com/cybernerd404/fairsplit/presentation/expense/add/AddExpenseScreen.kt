package com.cybernerd404.fairsplit.presentation.expense.add

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.koin.getScreenModel
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import com.cybernerd404.fairsplit.domain.ai.LocalModelState
import com.cybernerd404.fairsplit.domain.model.ExpenseCategory
import com.cybernerd404.fairsplit.presentation.components.AppBackground
import com.cybernerd404.fairsplit.presentation.components.AttachedImageCard
import com.cybernerd404.fairsplit.presentation.components.ImagePickerModal
import com.cybernerd404.fairsplit.presentation.components.ImageSource
import com.cybernerd404.fairsplit.presentation.components.PhotoPreviewModal
import com.cybernerd404.fairsplit.presentation.components.rememberMediaPickerLauncher
import com.cybernerd404.fairsplit.presentation.components.rememberReceiptTextExtractor
import com.cybernerd404.fairsplit.presentation.components.rememberVoiceInputRecognizer
import com.cybernerd404.fairsplit.presentation.components.SwipeBackContainer
import com.cybernerd404.fairsplit.theme.FairSplitColors
import kotlinx.coroutines.launch
import org.koin.core.parameter.parametersOf

enum class AddExpenseInitialAction {
    NONE,
    SCAN_RECEIPT,
    VOICE_INPUT
}

data class AddExpenseScreen(
    val initialEpicId: String? = null,
    val existingExpenseId: String? = null,
    val initialAction: AddExpenseInitialAction = AddExpenseInitialAction.NONE
) : Screen {

    @Composable
    override fun Content() {
        val viewModel = getScreenModel<AddExpenseViewModel> { parametersOf(initialEpicId, existingExpenseId) }
        val epics by viewModel.epics.collectAsState()
        val selectedEpic by viewModel.selectedEpic.collectAsState()
        val amountText by viewModel.amountText.collectAsState()
        val expenseName by viewModel.expenseName.collectAsState()
        val selectedPayer by viewModel.selectedPayer.collectAsState()
        val selectedParticipantIds by viewModel.selectedParticipantIds.collectAsState()
        val selectedCategory by viewModel.selectedCategory.collectAsState()
        val receiptUrl by viewModel.receiptUrl.collectAsState()
        val hasReceipt by viewModel.hasReceipt.collectAsState()
        val note by viewModel.note.collectAsState()
        val saveState by viewModel.saveState.collectAsState()
        val aiParseState by viewModel.aiParseState.collectAsState()
        val aiStatusText by viewModel.aiStatusText.collectAsState()
        val localModelState by (viewModel.localModelState?.collectAsState() ?: remember { mutableStateOf<LocalModelState>(LocalModelState.NotSupported) })
        val voiceRecognizer = rememberVoiceInputRecognizer()
        val receiptTextExtractor = rememberReceiptTextExtractor()
        val coroutineScope = rememberCoroutineScope()
        val navigator = LocalNavigator.currentOrThrow

        var showEpicDropdown by remember { mutableStateOf(false) }
        var showPayerDropdown by remember { mutableStateOf(false) }
        var showImagePicker by remember { mutableStateOf(false) }
        var showPhotoPreview by remember { mutableStateOf(false) }
        var aiBannerMessage by remember { mutableStateOf<String?>(null) }
        var isAiScanningReceipt by remember { mutableStateOf(false) }

        val mediaLauncher = rememberMediaPickerLauncher(
            onImageProcessingStarted = { localPreviewUri ->
                if (!localPreviewUri.isNullOrBlank()) {
                    viewModel.onReceiptSelected(localPreviewUri)
                }
                if (isAiScanningReceipt) {
                    aiBannerMessage = null
                    viewModel.startReceiptUploadFeedback("Uploading receipt...")
                }
            },
            onImagePicked = { uri ->
                viewModel.onReceiptSelected(uri)
            },
            onImagePickedWithBase64 = { uri, base64 ->
                viewModel.onReceiptSelected(uri)
                if (isAiScanningReceipt) {
                    isAiScanningReceipt = false
                    aiBannerMessage = null
                    viewModel.startReceiptUploadFeedback("Reading receipt text...")
                    coroutineScope.launch {
                        try {
                            val fromUri = try {
                                receiptTextExtractor.extractText(uri)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                ""
                            }
                            val ocrText = if (fromUri.isNotBlank()) {
                                fromUri
                            } else if (!base64.isNullOrBlank()) {
                                try {
                                    receiptTextExtractor.extractTextFromBase64(base64)
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    ""
                                }
                            } else {
                                ""
                            }
                            viewModel.updateAiStatusText("Scanning bill with AI...")
                            viewModel.parseExpenseWithAi(
                                rawText = ocrText.ifBlank { null },
                                sourceType = "RECEIPT",
                                imageBase64 = if (ocrText.isBlank()) base64 else null,
                                mimeType = "image/jpeg",
                                onSuccess = { res ->
                                    aiBannerMessage = if (res.isOfflineFallback) {
                                        if (localModelState is LocalModelState.Ready) {
                                            "⚡ On-Device AI: \"${res.description}\" (₹${res.totalAmount.toInt()}) — review splits"
                                        } else {
                                            "⚡ Offline parsed: \"${res.description}\" (₹${res.totalAmount.toInt()}) — review splits"
                                        }
                                    } else {
                                        "✨ Receipt parsed! \"${res.description}\" (₹${res.totalAmount.toInt()})"
                                    }
                                },
                                onError = { err ->
                                    aiBannerMessage = "AI parsing error: $err"
                                }
                            )
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            viewModel.resetAiState()
                            aiBannerMessage = "AI parsing error: ${t.message ?: "Unknown error"}"
                        }
                    }
                }
            },
            onPermissionDenied = {
                isAiScanningReceipt = false
                viewModel.resetAiState()
            }
        )

        val triggerReceiptScan: () -> Unit = {
            isAiScanningReceipt = true
            showImagePicker = true
        }

        val triggerVoiceSplit: () -> Unit = {
            if (voiceRecognizer.isListening) {
                voiceRecognizer.stopListening()
            } else {
                aiBannerMessage = "Listening... Speak your expense"
                voiceRecognizer.startListening(
                    onResult = { recognizedText ->
                        aiBannerMessage = "Transcribed: \"$recognizedText\""
                        viewModel.parseExpenseWithAi(
                            rawText = recognizedText,
                            sourceType = "VOICE",
                            promptText = recognizedText,
                            onSuccess = { res ->
                                aiBannerMessage = if (res.isOfflineFallback) {
                                    if (localModelState is LocalModelState.Ready) {
                                        "⚡ On-Device AI: \"${res.description}\" (₹${res.totalAmount.toInt()}) — review splits"
                                    } else {
                                        "⚡ Offline parsed: \"${res.description}\" (₹${res.totalAmount.toInt()}) — review splits"
                                    }
                                } else {
                                    "✨ Auto-filled: \"${res.description}\" (₹${res.totalAmount.toInt()})"
                                }
                            },
                            onError = { err ->
                                aiBannerMessage = "AI parsing error: $err"
                            }
                        )
                    },
                    onError = { err ->
                        aiBannerMessage = err
                    }
                )
            }
        }

        var hasHandledInitialAction by remember { mutableStateOf(false) }
        LaunchedEffect(initialAction) {
            if (!hasHandledInitialAction) {
                hasHandledInitialAction = true
                when (initialAction) {
                    AddExpenseInitialAction.SCAN_RECEIPT -> triggerReceiptScan()
                    AddExpenseInitialAction.VOICE_INPUT -> triggerVoiceSplit()
                    AddExpenseInitialAction.NONE -> Unit
                }
            }
        }

        if (showImagePicker) {
            ImagePickerModal(
                title = "Attach Bill or Receipt",
                onDismiss = {
                    showImagePicker = false
                    isAiScanningReceipt = false
                },
                onSelectCamera = {
                    showImagePicker = false
                    mediaLauncher.launch(ImageSource.CAMERA)
                },
                onSelectGallery = {
                    showImagePicker = false
                    mediaLauncher.launch(ImageSource.GALLERY)
                }
            )
        }

        if (showPhotoPreview && receiptUrl != null) {
            PhotoPreviewModal(
                imageUri = receiptUrl!!,
                title = "Attached Bill Preview",
                onDismiss = { showPhotoPreview = false },
                onChangePhoto = {
                    showPhotoPreview = false
                    showImagePicker = true
                },
                onRemovePhoto = {
                    viewModel.onReceiptSelected(null)
                    showPhotoPreview = false
                }
            )
        }

        val perPerson = viewModel.getPerPersonAmount()
        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
        val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current

        SwipeBackContainer(onPop = { navigator.pop() }) {
            AppBackground(
                modifier = Modifier.pointerInput(Unit) {
                    detectTapGestures(onTap = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    })
                }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                        .padding(horizontal = 16.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                Spacer(modifier = Modifier.height(16.dp))

                // Top Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { navigator.pop() },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Cancel",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Spacer(modifier = Modifier.width(16.dp))

                    Text(
                        text = if (viewModel.isEditMode) "Edit Expense" else "Add Expense",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Select Epic Picker
                if (epics.size > 1) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                                .clickable { showEpicDropdown = true }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Epic / Group",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = selectedEpic?.name ?: "Select Epic",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        DropdownMenu(
                            expanded = showEpicDropdown,
                            onDismissRequest = { showEpicDropdown = false }
                        ) {
                            epics.forEach { epic ->
                                DropdownMenuItem(
                                    text = { Text(epic.name) },
                                    onClick = {
                                        viewModel.onEpicSelected(epic)
                                        showEpicDropdown = false
                                    }
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                // AI Fast-Fill Bar (Receipt Scan & Voice Split)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Scan Receipt AI Button
                    OutlinedButton(
                        onClick = triggerReceiptScan,
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DocumentScanner,
                            contentDescription = "Scan Receipt",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Scan Receipt",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    // Voice Split AI Button
                    Button(
                        onClick = triggerVoiceSplit,
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (voiceRecognizer.isListening) Color(0xFFE53935) else MaterialTheme.colorScheme.primaryContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(
                            imageVector = if (voiceRecognizer.isListening) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = "Voice Split",
                            tint = if (voiceRecognizer.isListening) Color.White else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (voiceRecognizer.isListening) "Listening..." else "Voice Split",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (voiceRecognizer.isListening) Color.White else MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // On-Device Offline AI Model Manager (Compact card)
                when (val state = localModelState) {
                    is LocalModelState.NotDownloaded -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable { viewModel.downloadOfflineAiModel() },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Enable Offline AI (Qwen 0.5B, 547 MB)",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Download",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    is LocalModelState.Downloading -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.CloudDownload,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Downloading Offline AI... ${(state.progress * 100).toInt()}%",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { state.progress },
                                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    is LocalModelState.Ready -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFE8F5E9),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFA5D6A7))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF2E7D32),
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Offline AI Ready (Qwen 0.5B on-device)",
                                    fontSize = 11.sp,
                                    color = Color(0xFF1B5E20),
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Remove",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clickable { viewModel.deleteOfflineAiModel() }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    is LocalModelState.Error -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable { viewModel.downloadOfflineAiModel() },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Offline AI error: ${state.message} (tap to retry)",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    is LocalModelState.NotSupported -> {
                        // Nothing shown on unsupported platforms
                    }
                }

                // AI Status / Feedback Indicator
                if (aiParseState.isLoading() || voiceRecognizer.isListening || !aiBannerMessage.isNullOrBlank()) {
                    val isOffline = aiParseState.data?.isOfflineFallback == true ||
                        aiBannerMessage?.contains("offline", ignoreCase = true) == true ||
                        aiStatusText?.contains("offline", ignoreCase = true) == true
                    val badgeColor = if (isOffline) Color(0xFFE65100) else MaterialTheme.colorScheme.primary
                    val badgeBg = if (isOffline) Color(0xFFFFF3E0) else MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                    val badgeBorder = if (isOffline) Color(0xFFFFB74D) else MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = badgeBg,
                        border = androidx.compose.foundation.BorderStroke(1.dp, badgeBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (aiParseState.isLoading()) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = badgeColor
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = aiStatusText ?: "Scanning bill with AI...",
                                    fontSize = 12.sp,
                                    fontWeight = if (isOffline) FontWeight.Medium else FontWeight.Normal,
                                    color = if (isOffline) Color(0xFFBF360C) else MaterialTheme.colorScheme.onSurface
                                )
                            } else if (voiceRecognizer.isListening) {
                                Icon(
                                    imageVector = Icons.Default.GraphicEq,
                                    contentDescription = null,
                                    tint = Color(0xFFE53935),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = if (voiceRecognizer.partialText.isNotBlank()) voiceRecognizer.partialText else "Listening... speak now",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            } else if (!aiBannerMessage.isNullOrBlank()) {
                                Icon(
                                    imageVector = if (isOffline) Icons.Default.CloudOff else Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = badgeColor,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = aiBannerMessage.orEmpty(),
                                    fontSize = 12.sp,
                                    fontWeight = if (isOffline) FontWeight.Medium else FontWeight.Normal,
                                    color = if (isOffline) Color(0xFFBF360C) else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { aiBannerMessage = null },
                                    modifier = Modifier.size(20.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Dismiss",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                // Large Amount Input Card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(24.dp)),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "AMOUNT",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "₹",
                                fontSize = 36.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            OutlinedTextField(
                                value = amountText,
                                onValueChange = { viewModel.onAmountChanged(it) },
                                placeholder = {
                                    Text(
                                        "0.00",
                                        fontSize = 36.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                    )
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                textStyle = androidx.compose.ui.text.TextStyle(
                                    fontSize = 36.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Start
                                ),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent
                                ),
                                modifier = Modifier.width(180.dp)
                            )
                        }

                        if (perPerson > 0) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "₹${perPerson.toInt()} per person (${selectedParticipantIds.size} people)",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = FairSplitColors.PrimaryGreen
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Expense Name
                Text(
                    text = "Expense Name",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = expenseName,
                    onValueChange = { viewModel.onExpenseNameChanged(it) },
                    placeholder = { Text("e.g. Dinner, Hotel, Airport Taxi") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    )
                )

                Spacer(modifier = Modifier.height(18.dp))

                // Paid By Dropdown
                Text(
                    text = "Paid By",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                            .clickable { showPayerDropdown = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (selectedPayer?.isCurrentUser == true) "${selectedPayer?.name} (You)" else selectedPayer?.name ?: "Select Payer",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    DropdownMenu(
                        expanded = showPayerDropdown,
                        onDismissRequest = { showPayerDropdown = false }
                    ) {
                        selectedEpic?.members?.forEach { member ->
                            DropdownMenuItem(
                                text = { Text(if (member.isCurrentUser) "${member.name} (You)" else member.name) },
                                onClick = {
                                    viewModel.onPayerSelected(member)
                                    showPayerDropdown = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Split Between (Interactive Member Chips)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Split Between",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = "Select All",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { viewModel.selectAllParticipants() }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    selectedEpic?.members?.forEach { member ->
                        val isSelected = selectedParticipantIds.contains(member.id)
                        val mColor = Color(member.avatarColorHex)

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { viewModel.toggleParticipant(member.id) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            com.cybernerd404.fairsplit.presentation.components.UserAvatar(
                                name = member.name,
                                avatarUrl = member.avatarUrl,
                                avatarInitials = member.avatarInitials,
                                size = 22.dp,
                                fontSize = 9.sp
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (member.isCurrentUser) "${member.name} (You)" else member.name,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Category Selector
                Text(
                    text = "Category",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExpenseCategory.entries.forEach { category ->
                        val isSelected = selectedCategory == category
                        val catColor = Color(category.colorHex)

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isSelected) catColor.copy(alpha = 0.2f)
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) catColor else Color.Transparent,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { viewModel.onCategorySelected(category) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(catColor)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = category.displayName,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) catColor else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Receipt Attachment
                AttachedImageCard(
                    imageUri = receiptUrl,
                    placeholderText = "+ Attach Bill or Receipt",
                    attachedTitle = "Bill / Receipt Attached",
                    onAttachClick = { showImagePicker = true },
                    onPreviewClick = { showPhotoPreview = true },
                    onChangeClick = { showImagePicker = true },
                    onRemoveClick = { viewModel.onReceiptSelected(null) }
                )

                Spacer(modifier = Modifier.height(18.dp))

                // Note Input
                Text(
                    text = "Note (Optional)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { viewModel.onNoteChanged(it) },
                    placeholder = { Text("Any details or memo") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    )
                )

                Spacer(modifier = Modifier.height(32.dp))

                // Add / Save Expense Button
                Button(
                    onClick = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        viewModel.submitExpense {
                            navigator.pop()
                        }
                    },
                    enabled = (amountText.toDoubleOrNull() ?: 0.0) > 0 && !saveState.isLoading(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    if (saveState.isLoading()) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            text = if (viewModel.isEditMode) "Save Changes" else "Add Expense",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(40.dp))
            }
        }
    }
}
}
