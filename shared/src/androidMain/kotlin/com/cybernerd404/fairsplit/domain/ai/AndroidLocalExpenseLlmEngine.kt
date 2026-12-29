package com.cybernerd404.fairsplit.domain.ai

import android.content.Context
import androidx.compose.runtime.Composable
import com.cybernerd404.fairsplit.data.remote.dto.AiSplitItemDto
import com.cybernerd404.fairsplit.domain.model.AiExpenseParseResult
import com.cybernerd404.fairsplit.domain.model.AiExpenseSplit
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import io.github.aakira.napier.Napier
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.koin.compose.koinInject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.roundToLong

private const val MODEL_FILE_NAME = "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"
private const val MODEL_DOWNLOAD_URL =
    "https://huggingface.co/diamondbelema/edu-hive-llm-models/resolve/98e92e1fe29aac2a24ed8f00d4b5ef254495b852/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"
private const val MIN_VALID_MODEL_BYTES = 500_000_000L // ~500 MB
private const val MAX_CONTEXT_TOKENS = 1280
private const val MAX_INPUT_TOKENS = 1000 // Reserve at least 280 tokens for JSON generation

@Serializable
private data class OfflineLlmParseResponse(
    val description: String = "",
    val amount: Double? = null,
    val totalAmount: Double? = null,
    val totalAmountPaise: Long? = null,
    val paidByName: String? = null,
    val splitWith: List<String> = emptyList(),
    val splits: List<AiSplitItemDto> = emptyList()
)

@Composable
actual fun rememberLocalExpenseLlmEngine(): LocalExpenseLlmEngine {
    return koinInject()
}

class AndroidLocalExpenseLlmEngine(
    private val context: Context,
    private val client: HttpClient = HttpClient {
        install(HttpTimeout) {
            connectTimeoutMillis = 60_000L
            socketTimeoutMillis = 120_000L
        }
    }
) : LocalExpenseLlmEngine {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val modelsDir: File
        get() = File(context.filesDir, "models").apply { if (!exists()) mkdirs() }

    private val modelFile: File
        get() = File(modelsDir, MODEL_FILE_NAME)

    private val _modelState = MutableStateFlow<LocalModelState>(LocalModelState.NotDownloaded)
    override val modelState: StateFlow<LocalModelState> = _modelState.asStateFlow()

    private val inferenceMutex = Mutex()
    private var llmInference: LlmInference? = null

    init {
        checkInitialModelState()
    }

    private fun checkInitialModelState() {
        try {
            // Clean up any incomplete / interrupted download files
            modelsDir.listFiles { _, name -> name.endsWith(".tmp") }?.forEach {
                try { it.delete() } catch (_: Exception) {}
            }

            if (modelFile.exists() && modelFile.length() > MIN_VALID_MODEL_BYTES) {
                _modelState.value = LocalModelState.Ready
            } else {
                _modelState.value = LocalModelState.NotDownloaded
            }
        } catch (e: Exception) {
            Napier.w("Error checking local model state: ${e.message}")
            _modelState.value = LocalModelState.NotDownloaded
        }
    }

    override suspend fun downloadModel() = withContext(Dispatchers.IO) {
        if (_modelState.value is LocalModelState.Downloading || _modelState.value is LocalModelState.Ready) {
            return@withContext
        }

        val tempFile = File(modelsDir, "$MODEL_FILE_NAME.tmp")
        _modelState.value = LocalModelState.Downloading(0.0f)

        try {
            client.prepareGet(MODEL_DOWNLOAD_URL).execute { response ->
                val channel = response.bodyAsChannel()
                val totalLength = response.contentLength() ?: 547_000_000L
                var downloadedBytes = 0L

                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (!channel.isClosedForRead) {
                        val read = channel.readAvailable(buffer, 0, buffer.size)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read

                        val progress = (downloadedBytes.toFloat() / totalLength.toFloat()).coerceIn(0f, 1f)
                        _modelState.value = LocalModelState.Downloading(progress)
                    }
                    output.flush()
                }
            }

            if (tempFile.exists() && tempFile.length() > MIN_VALID_MODEL_BYTES) {
                if (modelFile.exists()) {
                    modelFile.delete()
                }
                val renamed = tempFile.renameTo(modelFile)
                if (renamed && modelFile.exists()) {
                    _modelState.value = LocalModelState.Ready
                    Napier.i("Local model successfully downloaded and ready: ${modelFile.length()} bytes")
                } else {
                    _modelState.value = LocalModelState.Error("Failed to rename temporary model file")
                }
            } else {
                tempFile.delete()
                _modelState.value = LocalModelState.Error("Downloaded model file is incomplete or corrupted")
            }
        } catch (e: Exception) {
            Napier.e("Model download failed: ${e.message}", e)
            try { tempFile.delete() } catch (_: Exception) {}
            _modelState.value = LocalModelState.Error("Download failed: ${e.message ?: "Unknown network error"}")
        }
    }

    override suspend fun deleteModel() = withContext(Dispatchers.IO) {
        inferenceMutex.withLock {
            try {
                llmInference?.close()
            } catch (e: Exception) {
                Napier.w("Error closing LlmInference: ${e.message}")
            }
            llmInference = null

            try {
                if (modelFile.exists()) {
                    modelFile.delete()
                }
                modelsDir.listFiles { _, name -> name.contains("Qwen") }?.forEach {
                    it.delete()
                }
            } catch (e: Exception) {
                Napier.w("Error deleting model files: ${e.message}")
            }

            _modelState.value = LocalModelState.NotDownloaded
        }
    }

    private fun getOrInitInference(): LlmInference? {
        if (llmInference != null) return llmInference
        if (!modelFile.exists() || modelFile.length() <= MIN_VALID_MODEL_BYTES) return null

        return try {
            val options = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(modelFile.absolutePath)
                .setMaxTokens(MAX_CONTEXT_TOKENS)
                .setMaxTopK(20)
                .build()
            val instance = LlmInference.createFromOptions(context, options)
            llmInference = instance
            instance
        } catch (e: Exception) {
            Napier.e("Failed to initialize LlmInference: ${e.message}", e)
            null
        }
    }

    override suspend fun parseExpenseOffline(
        rawText: String,
        sourceType: String,
        memberNames: List<String>
    ): Result<AiExpenseParseResult> = withContext(Dispatchers.IO) {
        inferenceMutex.withLock {
            val inference = getOrInitInference()
                ?: return@withContext Result.failure(IllegalStateException("Local LLM model not initialized or unavailable"))

            try {
                val cleanText = sanitizeOcrText(rawText)
                var prompt = buildChatMlPrompt(cleanText, sourceType, memberNames)

                // Pre-flight check token size using MediaPipe's own sentence piece tokenizer
                var tokenCount = try {
                    inference.sizeInTokens(prompt)
                } catch (e: Throwable) {
                    Napier.w("sizeInTokens failed: ${e.message}")
                    -1
                }

                Napier.d("Offline LLM prompt token count: $tokenCount (limit: $MAX_INPUT_TOKENS)")

                // Guard against native OUT_OF_RANGE SIGSEGV:
                if (tokenCount > MAX_INPUT_TOKENS) {
                    val lines = cleanText.lines()
                    var truncatedPrompt = prompt
                    var count = tokenCount
                    var takeLines = lines.size / 2

                    while (takeLines >= 3 && count > MAX_INPUT_TOKENS) {
                        val shorterText = lines.take(takeLines).joinToString("\n")
                        truncatedPrompt = buildChatMlPrompt(shorterText, sourceType, memberNames)
                        count = try { inference.sizeInTokens(truncatedPrompt) } catch (_: Throwable) { -1 }
                        takeLines -= 2
                    }

                    if (count in 1..MAX_INPUT_TOKENS) {
                        prompt = truncatedPrompt
                    } else {
                        Napier.w("Prompt still too large ($tokenCount tokens > $MAX_INPUT_TOKENS). Safe fallback to heuristic parser.")
                        val fallback = OfflineReceiptHeuristicParser.parse(rawText, sourceType, memberNames)
                        return@withContext Result.success(fallback)
                    }
                }

                val sessionOptions = LlmInferenceSession.LlmInferenceSessionOptions.builder()
                    .setTemperature(0.0f)
                    .setTopK(1)
                    .build()

                val rawResponse = LlmInferenceSession.createFromOptions(inference, sessionOptions).use { session ->
                    session.addQueryChunk(prompt)
                    session.generateResponse()
                }
                Napier.d("Qwen 0.5B raw response: $rawResponse")

                val heuristic = OfflineReceiptHeuristicParser.parse(rawText, sourceType, memberNames)

                val sanitizedJson = extractJson(rawResponse)
                    ?: run {
                        Napier.w("Could not extract valid JSON from LLM response, falling back to heuristic")
                        return@withContext Result.success(heuristic)
                    }

                val dto = json.decodeFromString<OfflineLlmParseResponse>(sanitizedJson)
                val isVoice = sourceType.equals("VOICE", ignoreCase = true)

                val rawLlmRupees = when {
                    dto.amount != null && dto.amount > 0.0 -> dto.amount
                    dto.totalAmount != null && dto.totalAmount > 0.0 -> dto.totalAmount
                    dto.totalAmountPaise != null && dto.totalAmountPaise > 0L -> dto.totalAmountPaise / 100.0
                    else -> 0.0
                }
                val llmAmountRupees = OfflineReceiptHeuristicParser.normalizeLlmRupeeAmount(rawLlmRupees, rawText)
                val llmPaise = (llmAmountRupees * 100.0).roundToLong().coerceAtLeast(0L)

                val keywordReceiptPaise = if (!isVoice) {
                    OfflineReceiptHeuristicParser.extractKeywordTotalPaiseFromReceipt(rawText)
                } else null

                val hasDigitsInInput = rawText.any { it.isDigit() }
                val isLlmAmountGrounded = llmAmountRupees in 0.01..500_000.0 && (
                    !hasDigitsInInput && isVoice ||
                        OfflineReceiptHeuristicParser.isAmountGroundedInText(llmAmountRupees, rawText)
                )

                val totalPaise = when {
                    !isLlmAmountGrounded -> {
                        Napier.w("Rejecting ungrounded LLM amount ($llmAmountRupees); using heuristic (${heuristic.totalAmountPaise / 100.0})")
                        heuristic.totalAmountPaise
                    }
                    keywordReceiptPaise != null && keywordReceiptPaise > 0L &&
                        abs(llmPaise - keywordReceiptPaise) > maxOf(200L, (keywordReceiptPaise * 0.05).toLong()) -> {
                        Napier.w("LLM amount ($llmAmountRupees) differs from explicit receipt total (${keywordReceiptPaise / 100.0}); using receipt total")
                        keywordReceiptPaise
                    }
                    else -> llmPaise
                }

                // Resolve split member targets cleanly and enforce paise-sum conservation
                val splitTargetMembers = dto.splitWith
                    .mapNotNull { candidate ->
                        memberNames.firstOrNull { it.equals(candidate, ignoreCase = true) }
                            ?: memberNames.firstOrNull { it.contains(candidate, ignoreCase = true) }
                    }
                    .distinct()

                val splits = if (splitTargetMembers.isNotEmpty() && totalPaise > 0L) {
                    OfflineReceiptHeuristicParser.distributePaiseEqually(totalPaise, splitTargetMembers)
                } else if (dto.splits.isNotEmpty() && totalPaise == llmPaise && totalPaise > 0L) {
                    val currentSum = dto.splits.sumOf { it.amountPaise }
                    val diff = totalPaise - currentSum
                    val adjustedSplits = dto.splits.toMutableList()
                    if (diff != 0L && adjustedSplits.isNotEmpty()) {
                        val first = adjustedSplits[0]
                        adjustedSplits[0] = first.copy(amountPaise = first.amountPaise + diff)
                    }
                    adjustedSplits.map {
                        AiExpenseSplit(
                            memberName = it.memberName,
                            amount = it.amountPaise / 100.0
                        )
                    }
                } else if (memberNames.isNotEmpty() && totalPaise > 0L) {
                    OfflineReceiptHeuristicParser.distributePaiseEqually(totalPaise, memberNames)
                } else {
                    emptyList()
                }

                val matchedPayer = if (!dto.paidByName.isNullOrBlank() && memberNames.isNotEmpty()) {
                    memberNames.firstOrNull { it.equals(dto.paidByName, ignoreCase = true) }
                        ?: memberNames.firstOrNull { it.contains(dto.paidByName, ignoreCase = true) }
                        ?: dto.paidByName
                } else {
                    dto.paidByName ?: heuristic.paidByName
                }

                val cleanDescription = dto.description.trim().takeIf {
                    it.isNotBlank() &&
                        !it.equals("merchant or item", ignoreCase = true) &&
                        !it.equals("...", ignoreCase = true) &&
                        !it.equals("null", ignoreCase = true)
                } ?: heuristic.description

                val result = AiExpenseParseResult(
                    description = cleanDescription.ifBlank { "Expense" },
                    totalAmount = totalPaise / 100.0,
                    totalAmountPaise = totalPaise,
                    paidByName = matchedPayer,
                    splits = splits,
                    isOfflineFallback = true
                )

                Result.success(result)
            } catch (e: Throwable) {
                Napier.e("Offline LLM parse failed: ${e.message}", e)
                try {
                    llmInference?.close()
                } catch (_: Throwable) {}
                llmInference = null

                val heuristic = OfflineReceiptHeuristicParser.parse(rawText, sourceType, memberNames)
                Result.success(heuristic)
            }
        }
    }

    private fun sanitizeOcrText(rawText: String): String {
        val lines = rawText.lines()
            .map { it.trim() }
            .filter { line ->
                line.isNotBlank() &&
                !line.contains("THANK YOU", ignoreCase = true) &&
                !line.contains("VISIT AGAIN", ignoreCase = true) &&
                !line.contains("TERMS & CONDITIONS", ignoreCase = true) &&
                !line.contains("CUSTOMER COPY", ignoreCase = true) &&
                !line.contains("MERCHANT COPY", ignoreCase = true) &&
                !line.matches(Regex("^[0-9\\-/#]{16,}$"))
            }
        val joined = lines.joinToString("\n")
        return if (joined.length > 1500) joined.take(1500) else joined
    }

    private fun buildChatMlPrompt(
        rawText: String,
        sourceType: String,
        memberNames: List<String>
    ): String {
        val membersStr = if (memberNames.isNotEmpty()) memberNames.joinToString(", ") else "You"
        val inputType = if (sourceType.equals("VOICE", ignoreCase = true)) "Voice Speech" else "Receipt OCR"

        return """
            <|im_start|>system
            Extract expense JSON from the input.
            Schema: {"description":"merchant or item","amount":0.00,"paidByName":null,"splitWith":[]}
            Rules:
            - amount: exact final payable bill total in rupees as a decimal number (for example, 505.00 for ₹505.00 — preserve the decimal point, NEVER multiply by 100 into paise, and never use phone/GST/HSN/invoice numbers). Use 0.0 if unknown.
            - paidByName: exact name from Members or null.
            - splitWith: Member names splitting this expense, or [] for everyone.
            Output ONLY valid JSON.<|im_end|>
            <|im_start|>user
            Members: [$membersStr]
            $inputType: $rawText<|im_end|>
            <|im_start|>assistant
        """.trimIndent()
    }

    private fun extractJson(rawText: String): String? {
        return LlmJsonSanitizer.extractJson(rawText)
    }
}

actual val aiModule: org.koin.core.module.Module = org.koin.dsl.module {
    single<LocalExpenseLlmEngine> {
        AndroidLocalExpenseLlmEngine(
            context = com.cybernerd404.fairsplit.AppContextHolder.context
        )
    }
}
