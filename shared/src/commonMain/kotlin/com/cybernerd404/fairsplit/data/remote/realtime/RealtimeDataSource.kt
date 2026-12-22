package com.cybernerd404.fairsplit.data.remote.realtime

import com.cybernerd404.fairsplit.data.local.MockDataProvider
import com.cybernerd404.fairsplit.data.local.TokenStorage
import com.cybernerd404.fairsplit.data.remote.ApiConfig
import com.cybernerd404.fairsplit.data.utils.currentTimeMillis
import com.cybernerd404.fairsplit.data.utils.isValidUuid
import io.github.aakira.napier.Napier
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class RealtimeEventType {
    EPIC_UPDATED,
    EPIC_DELETED,
    MEMBER_JOINED,
    MEMBER_REMOVED,
    EXPENSE_CREATED,
    EXPENSE_UPDATED,
    EXPENSE_DELETED,
    SETTLEMENT_CREATED,
    BALANCE_UPDATED,
    ACTIVITY_CREATED,
    CONNECTED
}

@Serializable
data class RealtimeEventDto(
    val type: RealtimeEventType,
    val epicId: String,
    val entityId: String? = null,
    val actorId: String? = null,
    val timestamp: String = ""
)

interface RealtimeDataSource {
    val events: SharedFlow<RealtimeEventDto>
    fun connectToEpic(epicId: String)
    fun disconnect()
}

class RealtimeDataSourceImpl(
    private val httpClient: HttpClient,
    private val tokenStorage: TokenStorage
) : RealtimeDataSource {

    private val _events = MutableSharedFlow<RealtimeEventDto>(extraBufferCapacity = 64)
    override val events: SharedFlow<RealtimeEventDto> = _events.asSharedFlow()

    private var connectionJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val json = Json { ignoreUnknownKeys = true }


    override fun connectToEpic(epicId: String) {
        disconnect()

        val resolvedEpicId = MockDataProvider.resolveEpicId(epicId)
        if (!isValidUuid(resolvedEpicId)) {
            Napier.d(tag = "FAIRSPLIT_WS", message = "Skipping WebSocket connect for non-UUID offline epicId=$epicId")
            return
        }

        connectionJob = scope.launch {
            var backoffMillis = 1000L
            val maxBackoffMillis = 30000L

            while (isActive) {
                var connectedAt = 0L
                var receivedServerFrame = false
                try {
                    val token = tokenStorage.getAccessToken()
                    val baseWsUrl = ApiConfig.epicWebSocketUrl(resolvedEpicId)
                    val wsUrl = if (!token.isNullOrBlank()) {
                        if (baseWsUrl.contains("?")) "$baseWsUrl&token=$token" else "$baseWsUrl?token=$token"
                    } else baseWsUrl

                    Napier.d(tag = "FAIRSPLIT_WS", message = "WebSocket CONNECTING: epicId=$resolvedEpicId, url=$wsUrl, hasToken=${!token.isNullOrBlank()}")

                    httpClient.webSocket(
                        urlString = wsUrl,
                        request = {
                            timeout {
                                requestTimeoutMillis = Long.MAX_VALUE
                                socketTimeoutMillis = Long.MAX_VALUE
                            }
                            if (!token.isNullOrBlank()) {
                                headers.append("Authorization", "Bearer $token")
                            }
                        }
                    ) {
                        connectedAt = currentTimeMillis()
                        Napier.d(tag = "FAIRSPLIT_WS", message = "WebSocket CONNECTED: epicId=$resolvedEpicId")

                        // Delay CONNECTED emission slightly so immediate server rejections don't trigger REST storms
                        val connectedEmitJob = launch {
                            delay(300L)
                            _events.emit(RealtimeEventDto(type = RealtimeEventType.CONNECTED, epicId = resolvedEpicId))
                        }

                        try {
                            for (frame in incoming) {
                                if (frame is Frame.Text) {
                                    receivedServerFrame = true
                                    backoffMillis = 1000L
                                    val text = frame.readText()
                                    Napier.d(tag = "FAIRSPLIT_WS", message = "WebSocket EVENT RECEIVED: $text")
                                    try {
                                        val event = json.decodeFromString<RealtimeEventDto>(text)
                                        _events.emit(event)
                                    } catch (e: Exception) {
                                        Napier.w(tag = "FAIRSPLIT_WS", message = "Failed to parse event frame: ${e.message}")
                                    }
                                }
                            }
                        } finally {
                            connectedEmitJob.cancel()
                        }
                    }

                    // If connection stayed open for >5s, reset backoff; otherwise back off exponentially
                    if (receivedServerFrame || (connectedAt > 0L && currentTimeMillis() - connectedAt >= 5000L)) {
                        backoffMillis = 1000L
                    }
                } catch (e: CancellationException) {
                    Napier.d(tag = "FAIRSPLIT_WS", message = "WebSocket DISCONNECTED: cancelled for epic $resolvedEpicId")
                    break
                } catch (e: Exception) {
                    Napier.e(tag = "FAIRSPLIT_WS", message = "WebSocket ERROR: epicId=$resolvedEpicId, error=${e.message}", throwable = e)
                    Napier.d(tag = "FAIRSPLIT_WS", message = "WebSocket DISCONNECTED: epicId=$resolvedEpicId, reconnecting in ${backoffMillis}ms")
                }

                if (isActive) {
                    delay(backoffMillis)
                    backoffMillis = (backoffMillis * 2).coerceAtMost(maxBackoffMillis)
                }
            }
        }
    }

    override fun disconnect() {
        connectionJob?.cancel()
        connectionJob = null
    }
}
