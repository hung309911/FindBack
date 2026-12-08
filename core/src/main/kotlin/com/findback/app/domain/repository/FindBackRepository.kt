package com.findback.app.domain.repository

import com.findback.app.domain.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

interface FindBackRepository {
    val state: StateFlow<AppState>
    val isDemo: Boolean
    val uploadProgress: StateFlow<Float?> get() = MutableStateFlow(null)

    suspend fun initialize()
    suspend fun login(email: String, password: String)
    suspend fun register(name: String, email: String, password: String)
    suspend fun googleLogin(idToken: String)
    suspend fun forgotPassword(email: String)
    suspend fun verifyEmail()
    suspend fun logout()
    suspend fun switchDemoUser(id: String)

    suspend fun publish(draft: ReportDraft): String
    suspend fun refreshMatches()
    suspend fun ragSearch(
        query: String,
        filters: RagQueryFilters = RagQueryFilters(),
    ): RagSearchResult

    suspend fun fetchItemsPage(
        limit: Int = 20,
        offset: Int = 0,
        type: ItemType? = null,
        category: String? = null,
    ): ItemsPage {
        val filtered = state.value.items
            .filter { item ->
                (type == null || item.type == type) &&
                    (category == null || category == "All" || item.category == category)
            }
            .sortedByDescending { it.createdAt }
        val slice = filtered.drop(offset).take(limit)
        return ItemsPage(
            items = slice,
            hasMore = offset + slice.size < filtered.size,
            nextOffset = offset + slice.size,
        )
    }

    suspend fun toggleFavorite(itemId: String)
    suspend fun submitClaim(itemId: String, answers: String, proof: List<String>): String
    suspend fun reviewClaim(claimId: String, approve: Boolean)
    suspend fun openChat(itemId: String, otherId: String): String
    suspend fun sendMessage(chatId: String, text: String, kind: MessageKind = MessageKind.TEXT)
    suspend fun markChatRead(chatId: String)
    suspend fun analyzePhoto(image: String): PhotoSuggestion
    suspend fun confirmReturn(claimId: String)
    suspend fun reviewReturn(claimId: String, stars: Int, comment: String)
    suspend fun addProtected(title: String, category: String, place: String): String
    suspend fun removeProtected(id: String)
    suspend fun scanTag(token: String): String
    suspend fun markNotificationsRead()
    suspend fun blockUser(id: String, blocked: Boolean)
    suspend fun report(targetId: String, reason: String)
    suspend fun reportChat(chatId: String, reason: String) = report(chatId, reason)

    suspend fun moderation(status: String = "PENDING", offset: Int = 0): ModerationPage =
        error("Bạn không có quyền quản trị.")

    suspend fun moderationDetail(reportId: String): ModerationReport =
        error("Bạn không có quyền quản trị.")

    suspend fun moderate(reportId: String, decision: String, note: String, days: Int = 7): Unit =
        error("Bạn không có quyền quản trị.")

    suspend fun unrestrict(userId: String, note: String): Unit =
        error("Bạn không có quyền quản trị.")

    suspend fun updateProfile(name: String, avatar: String)
    suspend fun closeItem(id: String)
    suspend fun deleteAccount()
    suspend fun privateDetails(itemId: String): String
}

data class Credential(
    val userId: String = "",
    val salt: String = "",
    val hash: String = "",
)

data class StoredState(
    val state: AppState = AppState(),
    val privateDetails: List<PrivateItemDetails> = emptyList(),
    val credentials: Map<String, Credential> = emptyMap(),
)

interface StatePersistence {
    suspend fun load(): StoredState?
    suspend fun save(value: StoredState)
}

class MemoryPersistence : StatePersistence {
    private var value: StoredState? = null
    override suspend fun load() = value
    override suspend fun save(value: StoredState) {
        this.value = value
    }
}
