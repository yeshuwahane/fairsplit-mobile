package com.cybernerd404.fairsplit.data.sync

import com.cybernerd404.fairsplit.data.local.InMemorySettings
import com.cybernerd404.fairsplit.data.local.LocalDatabase
import com.cybernerd404.fairsplit.data.local.MockDataProvider
import com.cybernerd404.fairsplit.data.local.OutboxAction
import com.cybernerd404.fairsplit.data.remote.datasource.RemoteSyncDataSource
import com.cybernerd404.fairsplit.data.remote.dto.*
import com.cybernerd404.fairsplit.data.repository.EpicRepositoryImpl
import com.cybernerd404.fairsplit.data.repository.ExpenseRepositoryImpl
import com.cybernerd404.fairsplit.data.utils.generateUuidV4
import com.cybernerd404.fairsplit.domain.model.*
import com.cybernerd404.fairsplit.presentation.components.SyncVisualState
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class OfflineFirstOutboxSyncTest {

    private lateinit var testSettings: InMemorySettings
    private lateinit var fakeRemote: FakeRemoteSyncDataSource
    private lateinit var outboxSyncManager: OutboxSyncManager
    private lateinit var epicRepository: EpicRepositoryImpl
    private lateinit var expenseRepository: ExpenseRepositoryImpl

    private class FakeRemoteSyncDataSource : RemoteSyncDataSource {
        var isOffline: Boolean = false
        var coldStartErrorMessage: String? = null
        var throwTimeoutAfterNextSaveEpicCommit: Boolean = false
        var onExpenseResponseSuspender: (suspend () -> Unit)? = null

        val callLog = mutableListOf<String>()
        val serverEpics = mutableListOf<EpicDto>()
        val serverExpenses = mutableListOf<ExpenseDto>()
        val serverTransactions = mutableListOf<TransactionDto>()
        val serverActivities = mutableListOf<ActivityDto>()

        private fun requireOnline() {
            coldStartErrorMessage?.let { throw RuntimeException(it) }
            if (isOffline) {
                throw RuntimeException("java.net.ConnectException: Failed to connect to server")
            }
        }

        override suspend fun getEpics(): List<EpicDto> {
            requireOnline()
            callLog.add("GET_EPICS")
            return serverEpics.toList()
        }

        override suspend fun getEpicById(id: String): EpicDto? {
            requireOnline()
            return serverEpics.firstOrNull { it.id == id }
        }

        override suspend fun getEpicByInviteCode(code: String): EpicDto? {
            requireOnline()
            return serverEpics.firstOrNull { it.inviteCode.equals(code, ignoreCase = true) }
        }

        override suspend fun saveEpic(epic: EpicDto): EpicDto {
            requireOnline()
            callLog.add("CREATE_EPIC:${epic.name}")

            // Idempotent server lookup by inviteCode or id (matches SyncRoutes.kt)
            val existing = serverEpics.firstOrNull {
                (epic.inviteCode.isNotBlank() && it.inviteCode.equals(epic.inviteCode, ignoreCase = true)) ||
                    it.id == epic.id
            }
            val committed = if (existing != null) {
                existing
            } else {
                val created = epic.copy(id = generateUuidV4(), syncStatus = "SYNCED")
                serverEpics.add(created)
                created
            }

            if (throwTimeoutAfterNextSaveEpicCommit) {
                throwTimeoutAfterNextSaveEpicCommit = false
                throw RuntimeException("java.net.SocketTimeoutException: timeout after commit")
            }

            return committed
        }

        override suspend fun updateEpic(epic: EpicDto): EpicDto {
            requireOnline()
            callLog.add("UPDATE_EPIC:${epic.id}")
            val idx = serverEpics.indexOfFirst { it.id == epic.id }
            if (idx >= 0) serverEpics[idx] = epic
            return epic
        }

        override suspend fun deleteEpic(id: String): Boolean {
            requireOnline()
            callLog.add("DELETE_EPIC:$id")
            return serverEpics.removeAll { it.id == id }
        }

        override suspend fun joinEpic(inviteCode: String, member: MemberDto): EpicDto? = null

        override suspend fun getExpenses(epicId: String): List<ExpenseDto> {
            requireOnline()
            callLog.add("GET_EXPENSES:$epicId")
            return serverExpenses.filter { it.epicId == epicId }
        }

        override suspend fun addExpense(expense: ExpenseDto): ExpenseDto {
            requireOnline()
            callLog.add("CREATE_EXPENSE:${expense.title}")
            // Verify epic exists on server before creating expense (mirrors FK constraint)
            require(serverEpics.any { it.id == expense.epicId }) {
                "Server FK failure: Epic ${expense.epicId} does not exist yet!"
            }
            val existing = serverExpenses.firstOrNull { it.id == expense.id }
            if (existing != null) return existing

            val created = expense.copy(id = generateUuidV4(), syncStatus = "SYNCED")
            serverExpenses.add(created)
            onExpenseResponseSuspender?.invoke()
            return created
        }

        override suspend fun deleteExpense(epicId: String, expenseId: String): Boolean {
            requireOnline()
            return serverExpenses.removeAll { it.epicId == epicId && it.id == expenseId }
        }

        override suspend fun getTransactions(): List<TransactionDto> {
            requireOnline()
            return serverTransactions.toList()
        }

        override suspend fun addTransaction(tx: TransactionDto): TransactionDto {
            requireOnline()
            callLog.add("CREATE_TRANSACTION:${tx.epicId}")
            require(serverEpics.any { it.id == tx.epicId }) {
                "Server FK failure: Epic ${tx.epicId} does not exist yet for settlement!"
            }
            if (serverTransactions.none { it.id == tx.id }) {
                serverTransactions.add(tx)
            }
            return tx
        }

        override suspend fun updateTransaction(tx: TransactionDto): TransactionDto = tx
        override suspend fun deleteTransaction(transactionId: String): Boolean = true
        override suspend fun getActivities(epicId: String?): List<ActivityDto> = serverActivities.toList()
        override suspend fun addActivity(act: ActivityDto): ActivityDto {
            requireOnline()
            callLog.add("ADD_ACTIVITY:${act.type}")
            serverActivities.add(act)
            return act
        }

        var nextUploadedUrl: String = "https://demo.supabase.co/storage/v1/object/public/fairsplit-media/receipts/uploaded.jpg"

        override suspend fun uploadImage(
            fileName: String,
            base64Data: String,
            mimeType: String,
            folder: String
        ): String? = if (isOffline || coldStartErrorMessage != null) null else nextUploadedUrl

        override suspend fun uploadImageOrThrow(
            fileName: String,
            base64Data: String,
            mimeType: String,
            folder: String
        ): String {
            requireOnline()
            callLog.add("UPLOAD_IMAGE:$folder/$fileName")
            return "https://demo.supabase.co/storage/v1/object/public/fairsplit-media/$folder/$fileName"
        }
        override suspend fun parseExpenseWithAi(request: AiParseExpenseRequest): AiParseExpenseResponse {
            throw NotImplementedError()
        }
    }

    @BeforeTest
    fun setup() {
        testSettings = InMemorySettings()
        LocalDatabase.overrideSettingsForTest(testSettings)
        MockDataProvider.resetAllData()
        MockDataProvider.remappedEpicIds.clear()
        MockDataProvider.remappedExpenseIds.clear()

        val profile = UserProfile(
            id = "usr_yash_001",
            name = "Yash",
            email = "yash@example.com",
            phone = "+919999999999",
            upiId = "yash@upi",
            avatarInitials = "YA",
            profileCompleted = true
        )
        LocalDatabase.saveUserProfile(profile)
        MockDataProvider.currentUserProfile = profile

        fakeRemote = FakeRemoteSyncDataSource()
        outboxSyncManager = OutboxSyncManager(fakeRemote)
        epicRepository = EpicRepositoryImpl(syncDataSource = fakeRemote, outboxSyncManager = outboxSyncManager)
        expenseRepository = ExpenseRepositoryImpl(syncDataSource = fakeRemote, outboxSyncManager = outboxSyncManager)
    }

    @AfterTest
    fun tearDown() {
        MockDataProvider.resetAllData()
        LocalDatabase.overrideSettingsForTest(null)
    }

    @Test
    fun coldRestartPersistence_goaTripAndExpensesSurviveAppRestartOffline() = runTest {
        fakeRemote.isOffline = true

        // Seed a legacy-style epic ID ("epic_goa_...") as well as a created group "Goa Trip"
        val createdEpicRes = epicRepository.createEpic("Goa Trip", listOf("Yash", "Rahul"))
        assertTrue(createdEpicRes.isSuccess())
        val createdEpic = createdEpicRes.data!!

        val expRes = expenseRepository.addExpense(
            epicId = createdEpic.id,
            title = "Beach Shack",
            amount = 1200.0,
            payerId = createdEpic.members.first { it.isCurrentUser }.id,
            participantIds = createdEpic.members.map { it.id },
            category = ExpenseCategory.FOOD,
            note = null,
            receiptUrl = null
        )
        assertTrue(expRes.isSuccess())

        // Also verify custom "epic_goa_2026" is NOT stripped by legacy mock cleanup
        val customGoaEpic = createdEpic.copy(id = "epic_goa_2026", name = "Goa Trip Legacy", inviteCode = "FS-GOA-9999")
        MockDataProvider.allEpics.add(customGoaEpic)
        MockDataProvider.persistToLocalDatabase()

        // Simulate cold restart: wipe all in-memory state (WITHOUT clearing testSettings disk storage)
        MockDataProvider.allEpics.clear()
        MockDataProvider.expensesByEpicId.clear()
        MockDataProvider.allTransactions.clear()
        MockDataProvider.allActivities.clear()
        MockDataProvider.remappedEpicIds.clear()

        // Re-hydrate from persisted disk storage while still offline
        MockDataProvider.initializeData()

        val epicsAfterRestart = epicRepository.getEpics(EpicStatus.ACTIVE)
        assertTrue(epicsAfterRestart.isSuccess())
        val loadedEpics = epicsAfterRestart.data!!
        assertTrue(loadedEpics.any { it.id == createdEpic.id && it.name == "Goa Trip" })
        assertTrue(loadedEpics.any { it.id == "epic_goa_2026" && it.name == "Goa Trip Legacy" })

        val loadedExpenses = expenseRepository.getExpensesForEpic(createdEpic.id).data!!
        assertEquals(1, loadedExpenses.size)
        assertEquals("Beach Shack", loadedExpenses[0].title)
        assertEquals(1200.0, loadedExpenses[0].amount)
    }

    @Test
    fun offlineGroupExpensesAndSettlement_flushInStrictFifoOrderAndAvoidDuplicates() = runTest {
        fakeRemote.isOffline = true

        val epicRes = epicRepository.createEpic("Manali 2026", listOf("Yash", "Rahul", "Aman"))
        assertTrue(epicRes.isSuccess())
        val localEpic = epicRes.data!!
        assertEquals(SyncStatus.PENDING_CREATE, localEpic.syncStatus)

        val yash = localEpic.members.first { it.name == "Yash" }
        val rahul = localEpic.members.first { it.name == "Rahul" }
        val allIds = localEpic.members.map { it.id }

        val exp1 = expenseRepository.addExpense(
            epicId = localEpic.id,
            title = "Hotel Stay",
            amount = 2400.0,
            payerId = yash.id,
            participantIds = allIds,
            category = ExpenseCategory.STAY,
            note = null,
            receiptUrl = null
        ).data!!
        assertEquals(SyncStatus.PENDING_CREATE, exp1.syncStatus)

        val exp2 = expenseRepository.addExpense(
            epicId = localEpic.id,
            title = "Snow Gear",
            amount = 900.0,
            payerId = rahul.id,
            participantIds = allIds,
            category = ExpenseCategory.SHOPPING,
            note = null,
            receiptUrl = null
        ).data!!
        assertEquals(SyncStatus.PENDING_CREATE, exp2.syncStatus)

        val settleRes = expenseRepository.recordSettlement(
            epicId = localEpic.id,
            payerId = rahul.id,
            receiverId = yash.id,
            amount = 500.0,
            note = "Partial settle"
        )
        assertTrue(settleRes.isSuccess())

        // Outbox must hold all pending operations before reconnect
        val queued = LocalDatabase.getOutboxItems()
        assertTrue(queued.any { it.action == OutboxAction.CREATE_EPIC })
        assertEquals(2, queued.count { it.action == OutboxAction.CREATE_EXPENSE })
        assertEquals(1, queued.count { it.action == OutboxAction.CREATE_TRANSACTION })

        // Reconnect and flush outbox
        fakeRemote.isOffline = false
        outboxSyncManager.flushOutbox()

        // Verify strict FIFO execution order: CREATE_EPIC before both CREATE_EXPENSEs and CREATE_TRANSACTION
        val createEpicIdx = fakeRemote.callLog.indexOf("CREATE_EPIC:Manali 2026")
        val createExp1Idx = fakeRemote.callLog.indexOf("CREATE_EXPENSE:Hotel Stay")
        val createExp2Idx = fakeRemote.callLog.indexOf("CREATE_EXPENSE:Snow Gear")
        val createTxIdx = fakeRemote.callLog.indexOfFirst { it.startsWith("CREATE_TRANSACTION:") }

        assertTrue(createEpicIdx >= 0)
        assertTrue(createExp1Idx > createEpicIdx, "CREATE_EXPENSE 1 must execute after CREATE_EPIC")
        assertTrue(createExp2Idx > createEpicIdx, "CREATE_EXPENSE 2 must execute after CREATE_EPIC")
        assertTrue(createTxIdx > createEpicIdx, "CREATE_TRANSACTION must execute after CREATE_EPIC")

        // Outbox is drained and local items are marked SYNCED with server UUIDs
        assertTrue(LocalDatabase.getOutboxItems().isEmpty())
        assertEquals(1, fakeRemote.serverEpics.size)
        assertEquals(2, fakeRemote.serverExpenses.size)
        assertEquals(1, fakeRemote.serverTransactions.size)

        val serverEpicId = fakeRemote.serverEpics.first().id
        val syncedLocalEpic = MockDataProvider.allEpics.first { it.inviteCode == localEpic.inviteCode }
        assertEquals(SyncStatus.SYNCED, syncedLocalEpic.syncStatus)
        assertEquals(serverEpicId, syncedLocalEpic.id)

        val syncedLocalExpenses = MockDataProvider.expensesByEpicId[serverEpicId].orEmpty()
        assertEquals(2, syncedLocalExpenses.count { !it.isSettlement })
        assertEquals(1, syncedLocalExpenses.count { it.isSettlement })
        assertTrue(syncedLocalExpenses.all { it.syncStatus == SyncStatus.SYNCED })

        // Re-flushing / refreshing must not duplicate epics or expenses
        outboxSyncManager.flushOutbox()
        epicRepository.getEpics()
        assertEquals(1, fakeRemote.serverEpics.size)
        assertEquals(2, fakeRemote.serverExpenses.size)
        assertEquals(1, MockDataProvider.allEpics.size)
    }

    @Test
    fun idempotentReplay_timeoutAfterServerCommitDoesNotDuplicateGroup() = runTest {
        fakeRemote.isOffline = true
        val epicRes = epicRepository.createEpic("Spiti Drive", listOf("Yash", "Aman"))
        val localEpic = epicRes.data!!

        // Network returns, server commits epic, but response times out before client receives 200 OK
        fakeRemote.isOffline = false
        fakeRemote.throwTimeoutAfterNextSaveEpicCommit = true

        outboxSyncManager.flushOutbox()

        // Client thinks sync failed -> item still in outbox, server already has 1 epic
        assertEquals(1, fakeRemote.serverEpics.size)
        assertEquals(1, LocalDatabase.getOutboxItems().size)

        // Second retry succeeds cleanly without creating a duplicate group on server or locally
        outboxSyncManager.flushOutbox()

        assertTrue(LocalDatabase.getOutboxItems().isEmpty())
        assertEquals(1, fakeRemote.serverEpics.size, "Server must deduplicate retried CREATE_EPIC")
        assertEquals(1, MockDataProvider.allEpics.size, "Local store must not duplicate retried epic")
        assertEquals(SyncStatus.SYNCED, MockDataProvider.allEpics.first().syncStatus)
    }

    @Test
    fun renderColdStartTimeoutAnd503_preservesLocalCacheAndFlushesOnWakeup() = runTest {
        // Seed synced epic on both client & server, plus a new pending group & expense created while Render sleeps
        fakeRemote.isOffline = false
        val syncedRes = epicRepository.createEpic("Existing Synced", listOf("Yash", "Rahul"))
        outboxSyncManager.flushOutbox()
        assertEquals(1, fakeRemote.serverEpics.size)

        // Simulate Render cold-start sleeping (throws 503 Service Unavailable / HttpRequestTimeoutException)
        fakeRemote.coldStartErrorMessage = "Server unavailable (503 Service Unavailable)"
        val pendingEpic = epicRepository.createEpic("Coorg Weekend", listOf("Yash", "Aman")).data!!
        expenseRepository.addExpense(
            epicId = pendingEpic.id,
            title = "Coffee Estate",
            amount = 450.0,
            payerId = pendingEpic.members.first { it.isCurrentUser }.id,
            participantIds = pendingEpic.members.map { it.id },
            category = ExpenseCategory.FOOD,
            note = null,
            receiptUrl = null
        )

        // Attempt refresh & sync while Render returns 503 / timeout -> local cache must NOT be wiped
        val epicsDuring503 = epicRepository.getEpics().data!!
        assertEquals(2, epicsDuring503.size)
        assertEquals(SyncStatus.PENDING_CREATE, epicsDuring503.first { it.name == "Coorg Weekend" }.syncStatus)
        assertTrue(LocalDatabase.getOutboxItems().isNotEmpty())

        // Now simulate HttpRequestTimeoutException as well
        fakeRemote.coldStartErrorMessage = "HttpRequestTimeoutException: Request timeout has expired"
        val epicsDuringTimeout = epicRepository.getEpics().data!!
        assertEquals(2, epicsDuringTimeout.size)
        assertEquals(1, expenseRepository.getExpensesForEpic(pendingEpic.id).data!!.size)

        // Render container wakes up -> outbox flushes in FIFO order cleanly
        fakeRemote.coldStartErrorMessage = null
        outboxSyncManager.flushOutbox()

        assertTrue(LocalDatabase.getOutboxItems().isEmpty())
        assertEquals(2, fakeRemote.serverEpics.size)
        assertEquals(1, fakeRemote.serverExpenses.size)
        assertTrue(MockDataProvider.allEpics.all { it.syncStatus == SyncStatus.SYNCED })
    }

    @Test
    fun offlineReceiptImage_queuedWhileOffline_uploadsToSupabaseAndReplacesLocalPath() = runTest {
        val cleanedPaths = mutableListOf<String?>()
        val syncManagerWithFakeFiles = OutboxSyncManager(
            syncDataSource = fakeRemote,
            localImageBase64Reader = { path ->
                if (path.endsWith("offline_bill.jpg")) "FAKE_BASE64_JPEG_BYTES" else null
            },
            localImageCleaner = { cleanedPaths.add(it) }
        )
        val localExpenseRepo = ExpenseRepositoryImpl(
            syncDataSource = fakeRemote,
            outboxSyncManager = syncManagerWithFakeFiles
        )

        fakeRemote.isOffline = true
        val epic = epicRepository.createEpic("Lonavala", listOf("Yash", "Priya")).data!!
        val payerId = epic.members.first().id
        val localPath = "/data/user/0/com.cybernerd404.fairsplit/files/pending_receipts/offline_bill.jpg"

        val addRes = localExpenseRepo.addExpense(
            epicId = epic.id,
            title = "Dhaba Lunch",
            amount = 850.0,
            payerId = payerId,
            participantIds = epic.members.map { it.id },
            category = ExpenseCategory.FOOD,
            note = null,
            receiptUrl = localPath
        )
        assertNotNull(addRes.data)

        // Attempt sync while still offline -> stays queued (CREATE_EPIC, CREATE_EXPENSE, ADD_ACTIVITY)
        syncManagerWithFakeFiles.flushOutbox()
        assertEquals(3, LocalDatabase.getOutboxItems().size)
        assertTrue(fakeRemote.serverExpenses.isEmpty())

        // Come back online -> uploads receipt first, then syncs expense with public HTTPS URL, and cleans up temp file
        fakeRemote.isOffline = false
        syncManagerWithFakeFiles.flushOutbox()

        assertTrue(LocalDatabase.getOutboxItems().isEmpty())
        val expectedPublicUrl = "https://demo.supabase.co/storage/v1/object/public/fairsplit-media/receipts/offline_bill.jpg"
        assertEquals(1, fakeRemote.serverExpenses.size)
        assertEquals(expectedPublicUrl, fakeRemote.serverExpenses.first().receiptUrl)
        assertEquals(
            expectedPublicUrl,
            MockDataProvider.expensesByEpicId[fakeRemote.serverEpics.first().id]?.firstOrNull()?.receiptUrl
        )
        assertEquals(listOf<String?>(localPath), cleanedPaths)
        val uploadIdx = fakeRemote.callLog.indexOf("UPLOAD_IMAGE:receipts/offline_bill.jpg")
        val expenseIdx = fakeRemote.callLog.indexOfFirst { it.startsWith("CREATE_EXPENSE:") }
        assertTrue(uploadIdx >= 0 && expenseIdx > uploadIdx)
    }

    @Test
    fun repeatedSyncFailures_markFailedAndSyncNowRecoversCleanly() = runTest {
        fakeRemote.isOffline = true
        val epic = epicRepository.createEpic("Hampi Trip", listOf("Yash", "Dev")).data!!
        val payer = epic.members.first { it.isCurrentUser }
        val peer = epic.members.first { !it.isCurrentUser }
        val settlementRes = expenseRepository.recordSettlement(
            epicId = epic.id,
            payerId = payer.id,
            receiverId = peer.id,
            amount = 300.0,
            note = "UPI test"
        )
        assertNotNull(settlementRes.data)

        val localSettlement = MockDataProvider.expensesByEpicId[epic.id]?.firstOrNull { it.isSettlement }
        assertNotNull(localSettlement)
        assertEquals(SyncStatus.PENDING_CREATE, localSettlement.syncStatus)
        assertEquals(SyncVisualState.PENDING, outboxSyncManager.cardSyncStates.value[epic.id])
        assertEquals(SyncVisualState.PENDING, outboxSyncManager.cardSyncStates.value[localSettlement.id])

        // Fail 3 consecutive flush attempts -> marks epic FAILED & updates OutboxSyncUiState
        repeat(3) {
            outboxSyncManager.flushOutbox()
        }
        val failedEpic = MockDataProvider.allEpics.first { it.id == epic.id }
        assertEquals(SyncStatus.FAILED, failedEpic.syncStatus)
        assertEquals(SyncVisualState.FAILED, outboxSyncManager.cardSyncStates.value[epic.id])
        assertTrue(outboxSyncManager.syncState.value.failedCount >= 1)
        assertTrue(outboxSyncManager.syncState.value.pendingCount >= 1)

        // Network returns and user taps Retry ("syncNowAndAwait") -> flushes immediately
        fakeRemote.isOffline = false
        outboxSyncManager.syncNowAndAwait()

        assertTrue(LocalDatabase.getOutboxItems().isEmpty())
        assertEquals(0, outboxSyncManager.syncState.value.failedCount)
        assertEquals(0, outboxSyncManager.syncState.value.pendingCount)
        val syncedEpic = MockDataProvider.allEpics.first()
        assertEquals(SyncStatus.SYNCED, syncedEpic.syncStatus)
        assertEquals(SyncVisualState.SYNCED_FLASH, outboxSyncManager.cardSyncStates.value[syncedEpic.id])
        val syncedSettlement = MockDataProvider.expensesByEpicId[syncedEpic.id]?.firstOrNull { it.isSettlement }
        assertEquals(SyncStatus.SYNCED, syncedSettlement?.syncStatus)
        assertEquals(SyncVisualState.SYNCED_FLASH, outboxSyncManager.cardSyncStates.value[syncedSettlement?.id])
    }

    @Test
    fun cancellingCallerCoroutineMidOutboxPost_doesNotAbortFlushOrCauseDuplicateRetries() = runTest {
        fakeRemote.isOffline = false
        val epic = epicRepository.createEpic("CancellingCaller Trip", listOf("Yash", "Rahul")).data!!
        outboxSyncManager.flushOutbox()
        val syncedEpic = MockDataProvider.allEpics.first()

        // Create offline expense
        fakeRemote.isOffline = true
        val payer = syncedEpic.members.first { it.isCurrentUser }
        expenseRepository.addExpense(
            epicId = syncedEpic.id,
            title = "Hotel Dinner",
            amount = 505.0,
            payerId = payer.id,
            participantIds = syncedEpic.members.map { it.id },
            category = ExpenseCategory.FOOD,
            note = null,
            receiptUrl = null
        )
        assertTrue(LocalDatabase.getOutboxItems().any { it.action == OutboxAction.CREATE_EXPENSE })

        // Pause inside FakeRemoteSyncDataSource.addExpense after server commits, before HTTP response returns
        val postReached = kotlinx.coroutines.CompletableDeferred<Unit>()
        val allowResponse = kotlinx.coroutines.CompletableDeferred<Unit>()
        fakeRemote.onExpenseResponseSuspender = {
            postReached.complete(Unit)
            allowResponse.await()
        }
        fakeRemote.isOffline = false

        // Caller (like EpicDetailViewModel.debounceJob) starts flushOutbox, then gets cancelled mid-flight
        val callerJob = kotlinx.coroutines.CoroutineScope(kotlin.coroutines.EmptyCoroutineContext).launch {
            outboxSyncManager.flushOutbox()
        }
        postReached.await()
        callerJob.cancel()
        allowResponse.complete(Unit)

        // Awaiting flushOutbox again joins/completes the single-flight outbox job without re-POSTing
        outboxSyncManager.flushOutbox()

        assertEquals(1, fakeRemote.serverExpenses.count { it.title == "Hotel Dinner" })
        assertTrue(LocalDatabase.getOutboxItems().isEmpty())
        val finalExpenses = MockDataProvider.expensesByEpicId[syncedEpic.id].orEmpty()
        assertEquals(1, finalExpenses.size)
        assertEquals(SyncStatus.SYNCED, finalExpenses[0].syncStatus)
    }

    @Test
    fun pendingExpensePropagatesPendingAndFailedVisualStateToParentEpic_andDeleteEpicPreventsReappearing() = runTest {
        fakeRemote.isOffline = false
        epicRepository.createEpic("Synced Group", listOf("Yash", "Rahul"))
        outboxSyncManager.flushOutbox()
        val syncedEpic = MockDataProvider.allEpics.first()
        assertEquals(SyncStatus.SYNCED, syncedEpic.syncStatus)

        // Add an offline expense inside the already-synced Epic -> parent Epic card must show PENDING
        fakeRemote.isOffline = true
        val payer = syncedEpic.members.first { it.isCurrentUser }
        expenseRepository.addExpense(
            epicId = syncedEpic.id,
            title = "Taxi",
            amount = 250.0,
            payerId = payer.id,
            participantIds = syncedEpic.members.map { it.id },
            category = ExpenseCategory.FOOD,
            note = null,
            receiptUrl = null
        )
        assertEquals(SyncVisualState.PENDING, outboxSyncManager.cardSyncStates.value[syncedEpic.id])

        // Fail 3 times -> parent Epic card shows FAILED
        repeat(3) { outboxSyncManager.flushOutbox() }
        assertEquals(SyncVisualState.FAILED, outboxSyncManager.cardSyncStates.value[syncedEpic.id])

        // Deleting an already-synced Epic queues DELETE_EPIC, prevents getEpics() from restoring it, and flushes to backend
        val delRes = epicRepository.deleteEpic(syncedEpic.id)
        assertTrue(delRes.isSuccess())
        assertTrue(MockDataProvider.allEpics.none { it.id == syncedEpic.id })

        fakeRemote.isOffline = false
        // Even if getEpics runs before outbox finishes, pending DELETE_EPIC filters it out; then flush deletes on server
        val epicsBeforeFlush = epicRepository.getEpics().data.orEmpty()
        assertTrue(epicsBeforeFlush.none { it.id == syncedEpic.id })
        assertTrue(fakeRemote.serverEpics.none { it.id == syncedEpic.id })
    }
}
