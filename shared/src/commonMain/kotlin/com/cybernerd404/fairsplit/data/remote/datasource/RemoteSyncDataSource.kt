package com.cybernerd404.fairsplit.data.remote.datasource

import com.cybernerd404.fairsplit.data.local.SessionManager
import com.cybernerd404.fairsplit.data.local.TokenStorage
import com.cybernerd404.fairsplit.data.local.UnauthorizedException
import com.cybernerd404.fairsplit.data.remote.dto.*
import io.github.aakira.napier.Napier
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.serialization.Serializable

@Serializable
data class JoinEpicBody(
    val inviteCode: String,
    val member: MemberDto
)

@Serializable
data class SyncImageUploadRequest(
    val fileName: String,
    val base64Data: String,
    val mimeType: String = "image/jpeg",
    val folder: String = "receipts"
)

@Serializable
data class SyncImageUploadResponse(
    val url: String,
    val fileName: String
)

interface RemoteSyncDataSource {
    suspend fun getEpics(): List<EpicDto>
    suspend fun getEpicById(id: String): EpicDto?
    suspend fun getEpicByInviteCode(code: String): EpicDto?
    suspend fun saveEpic(epic: EpicDto): EpicDto
    suspend fun updateEpic(epic: EpicDto): EpicDto
    suspend fun deleteEpic(id: String): Boolean
    suspend fun joinEpic(inviteCode: String, member: MemberDto): EpicDto?
    suspend fun getExpenses(epicId: String): List<ExpenseDto>
    suspend fun addExpense(expense: ExpenseDto): ExpenseDto
    suspend fun deleteExpense(epicId: String, expenseId: String): Boolean
    suspend fun getTransactions(): List<TransactionDto>
    suspend fun addTransaction(tx: TransactionDto): TransactionDto
    suspend fun updateTransaction(tx: TransactionDto): TransactionDto
    suspend fun deleteTransaction(transactionId: String): Boolean
    suspend fun getActivities(epicId: String? = null): List<ActivityDto>
    suspend fun addActivity(act: ActivityDto): ActivityDto
    suspend fun uploadImage(
        fileName: String,
        base64Data: String,
        mimeType: String = "image/jpeg",
        folder: String = "receipts"
    ): String?
    suspend fun uploadImageOrThrow(
        fileName: String,
        base64Data: String,
        mimeType: String = "image/jpeg",
        folder: String = "receipts"
    ): String
    suspend fun parseExpenseWithAi(request: com.cybernerd404.fairsplit.data.remote.dto.AiParseExpenseRequest): com.cybernerd404.fairsplit.data.remote.dto.AiParseExpenseResponse
}

class RemoteSyncDataSourceImpl(
    private val client: HttpClient,
    private val tokenStorage: TokenStorage? = null
) : RemoteSyncDataSource {

    private fun HttpRequestBuilder.attachAuthAndUser() {
        contentType(ContentType.Application.Json)
        val token = tokenStorage?.getAccessToken()
        if (!token.isNullOrBlank()) {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        val profile = com.cybernerd404.fairsplit.data.local.LocalDatabase.getUserProfile()
        if (profile != null && profile.id.isNotBlank()) {
            header("X-User-Id", profile.id)
            if (profile.name.isNotBlank()) {
                header("X-User-Name", profile.name)
            }
        }
    }

    private fun HttpResponse.ensureSuccessOrThrowUnauthorized() {
        if (status == HttpStatusCode.Unauthorized) {
            SessionManager.handleUnauthorized(tokenStorage)
            throw UnauthorizedException("Session expired (401 Unauthorized)")
        }
        if (!status.isSuccess()) {
            throw Exception("Server unavailable (${status.value} ${status.description})")
        }
    }

    private suspend inline fun <reified T> HttpResponse.requireApiData(fallbackError: String): T {
        ensureSuccessOrThrowUnauthorized()
        val apiRes = body<ApiResponse<T>>()
        return apiRes.data ?: throw Exception(apiRes.error?.message ?: fallbackError)
    }

    override suspend fun getEpics(): List<EpicDto> {
        val response = client.get("/api/v1/sync/epics") {
            attachAuthAndUser()
        }
        response.ensureSuccessOrThrowUnauthorized()
        return response.body<ApiResponse<List<EpicDto>>>().data ?: emptyList()
    }

    override suspend fun getEpicById(id: String): EpicDto? {
        return try {
            val response = client.get("/api/v1/sync/epics/$id") {
                attachAuthAndUser()
            }
            response.ensureSuccessOrThrowUnauthorized()
            response.body<ApiResponse<EpicDto>>().data
        } catch (e: Exception) {
            if (e is CancellationException && !currentCoroutineContext().isActive) throw e
            if (e is UnauthorizedException) throw e
            Napier.d(tag = "FAIRSPLIT_SYNC", message = "getEpicById failed: ${e.message}")
            null
        }
    }

    override suspend fun getEpicByInviteCode(code: String): EpicDto? {
        return try {
            val response = client.get("/api/v1/sync/epics/invite/$code") {
                attachAuthAndUser()
            }
            response.ensureSuccessOrThrowUnauthorized()
            response.body<ApiResponse<EpicDto>>().data
        } catch (e: Exception) {
            if (e is CancellationException && !currentCoroutineContext().isActive) throw e
            if (e is UnauthorizedException) throw e
            Napier.d(tag = "FAIRSPLIT_SYNC", message = "getEpicByInviteCode failed: ${e.message}")
            null
        }
    }

    override suspend fun saveEpic(epic: EpicDto): EpicDto {
        return client.post("/api/v1/sync/epics") {
            attachAuthAndUser()
            setBody(epic)
        }.requireApiData("Failed to save Epic on server")
    }

    override suspend fun updateEpic(epic: EpicDto): EpicDto {
        val response = client.put("/api/v1/sync/epics/${epic.id}") {
            attachAuthAndUser()
            setBody(epic)
        }
        response.ensureSuccessOrThrowUnauthorized()
        return response.body<ApiResponse<EpicDto>>().data ?: epic
    }

    override suspend fun deleteEpic(id: String): Boolean {
        val response = client.delete("/api/v1/sync/epics/$id") {
            attachAuthAndUser()
        }
        if (response.status == HttpStatusCode.NotFound || response.status == HttpStatusCode.NoContent) {
            return true
        }
        response.ensureSuccessOrThrowUnauthorized()
        return response.body<ApiResponse<Boolean>>().data ?: true
    }

    override suspend fun joinEpic(inviteCode: String, member: MemberDto): EpicDto? {
        return try {
            val response = client.post("/api/v1/sync/epics/join") {
                attachAuthAndUser()
                setBody(JoinEpicBody(inviteCode = inviteCode, member = member))
            }
            response.ensureSuccessOrThrowUnauthorized()
            response.body<ApiResponse<EpicDto>>().data
        } catch (e: Exception) {
            if (e is CancellationException && !currentCoroutineContext().isActive) throw e
            if (e is UnauthorizedException) throw e
            Napier.d(tag = "FAIRSPLIT_SYNC", message = "joinEpic failed: ${e.message}")
            null
        }
    }
    override suspend fun getExpenses(epicId: String): List<ExpenseDto> {
        val response = client.get("/api/v1/sync/epics/$epicId/expenses") {
            attachAuthAndUser()
        }
        response.ensureSuccessOrThrowUnauthorized()
        return response.body<ApiResponse<List<ExpenseDto>>>().data ?: emptyList()
    }

    override suspend fun addExpense(expense: ExpenseDto): ExpenseDto {
        return client.post("/api/v1/sync/epics/${expense.epicId}/expenses") {
            attachAuthAndUser()
            setBody(expense)
        }.requireApiData("Failed to save expense on server")
    }

    override suspend fun deleteExpense(epicId: String, expenseId: String): Boolean {
        val response = client.delete("/api/v1/sync/epics/$epicId/expenses/$expenseId") {
            attachAuthAndUser()
        }
        if (response.status == HttpStatusCode.NotFound || response.status == HttpStatusCode.NoContent) {
            return true
        }
        response.ensureSuccessOrThrowUnauthorized()
        return response.body<ApiResponse<Boolean>>().data ?: true
    }

    override suspend fun getTransactions(): List<TransactionDto> {
        return try {
            val response = client.get("/api/v1/sync/transactions") {
                attachAuthAndUser()
            }
            response.ensureSuccessOrThrowUnauthorized()
            response.body<ApiResponse<List<TransactionDto>>>().data ?: emptyList()
        } catch (e: Exception) {
            if (e is CancellationException && !currentCoroutineContext().isActive) throw e
            if (e is UnauthorizedException) throw e
            Napier.d(tag = "FAIRSPLIT_SYNC", message = "getTransactions failed: ${e.message}")
            emptyList()
        }
    }

    override suspend fun addTransaction(tx: TransactionDto): TransactionDto {
        val response = client.post("/api/v1/sync/transactions") {
            attachAuthAndUser()
            setBody(tx)
        }
        response.ensureSuccessOrThrowUnauthorized()
        return response.body<ApiResponse<TransactionDto>>().data ?: tx
    }

    override suspend fun updateTransaction(tx: TransactionDto): TransactionDto {
        return try {
            val response = client.put("/api/v1/sync/transactions/${tx.id}") {
                attachAuthAndUser()
                setBody(tx)
            }
            response.ensureSuccessOrThrowUnauthorized()
            response.body<ApiResponse<TransactionDto>>().data ?: tx
        } catch (e: Exception) {
            if (e is CancellationException && !currentCoroutineContext().isActive) throw e
            if (e is UnauthorizedException) throw e
            Napier.d(tag = "FAIRSPLIT_SYNC", message = "updateTransaction failed: ${e.message}")
            tx
        }
    }

    override suspend fun deleteTransaction(transactionId: String): Boolean {
        return try {
            val response = client.delete("/api/v1/sync/transactions/$transactionId") {
                attachAuthAndUser()
            }
            response.ensureSuccessOrThrowUnauthorized()
            response.body<ApiResponse<Boolean>>().data ?: false
        } catch (e: Exception) {
            if (e is CancellationException && !currentCoroutineContext().isActive) throw e
            if (e is UnauthorizedException) throw e
            Napier.d(tag = "FAIRSPLIT_SYNC", message = "deleteTransaction failed: ${e.message}")
            false
        }
    }

    override suspend fun getActivities(epicId: String?): List<ActivityDto> {
        return try {
            val response = client.get("/api/v1/sync/activities") {
                attachAuthAndUser()
                if (!epicId.isNullOrBlank()) {
                    parameter("epicId", epicId)
                }
            }
            response.ensureSuccessOrThrowUnauthorized()
            response.body<ApiResponse<List<ActivityDto>>>().data ?: emptyList()
        } catch (e: Exception) {
            if (e is CancellationException && !currentCoroutineContext().isActive) throw e
            if (e is UnauthorizedException) throw e
            Napier.d(tag = "FAIRSPLIT_SYNC", message = "getActivities failed: ${e.message}")
            emptyList()
        }
    }

    override suspend fun addActivity(act: ActivityDto): ActivityDto {
        val response = client.post("/api/v1/sync/activities") {
            attachAuthAndUser()
            setBody(act)
        }
        response.ensureSuccessOrThrowUnauthorized()
        return response.body<ApiResponse<ActivityDto>>().data ?: act
    }

    override suspend fun uploadImage(
        fileName: String,
        base64Data: String,
        mimeType: String,
        folder: String
    ): String? {
        return try {
            uploadImageOrThrow(fileName, base64Data, mimeType, folder)
        } catch (e: Exception) {
            Napier.w(tag = "FAIRSPLIT_SYNC", message = "uploadImage failed: ${e.message}")
            null
        }
    }

    override suspend fun uploadImageOrThrow(
        fileName: String,
        base64Data: String,
        mimeType: String,
        folder: String
    ): String {
        val response = client.post("/api/v1/sync/upload") {
            attachAuthAndUser()
            contentType(ContentType.Application.Json)
            setBody(
                SyncImageUploadRequest(
                    fileName = fileName,
                    base64Data = base64Data,
                    mimeType = mimeType,
                    folder = folder
                )
            )
        }
        response.ensureSuccessOrThrowUnauthorized()
        val body = response.body<ApiResponse<SyncImageUploadResponse>>()
        val url = body.data?.url?.takeIf { it.isNotBlank() }
            ?: throw Exception(body.error?.message ?: "Empty upload URL returned")
        return if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
            url
        } else {
            "${com.cybernerd404.fairsplit.data.remote.ApiConfig.baseUrl}$url"
        }
    }

    override suspend fun parseExpenseWithAi(request: com.cybernerd404.fairsplit.data.remote.dto.AiParseExpenseRequest): com.cybernerd404.fairsplit.data.remote.dto.AiParseExpenseResponse {
        val response = client.post("/api/v1/ai/parse-expense") {
            timeout {
                requestTimeoutMillis = 18_000L
                connectTimeoutMillis = 10_000L
                socketTimeoutMillis = 18_000L
            }
            attachAuthAndUser()
            setBody(request)
        }
        response.ensureSuccessOrThrowUnauthorized()
        val res = response.body<ApiResponse<com.cybernerd404.fairsplit.data.remote.dto.AiParseExpenseResponse>>()
        return res.data ?: throw Exception(res.error?.message ?: "Failed to parse expense with AI")
    }
}
