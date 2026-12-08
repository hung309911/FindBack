package com.findback.app.domain.model

enum class ItemType { LOST, FOUND }
enum class ItemStatus { ACTIVE, MATCHED, CLAIMED, RETURNED, CLOSED }
enum class ClaimStatus { PENDING, UNDER_REVIEW, APPROVED, REJECTED, COMPLETED }
enum class MessageKind { TEXT, IMAGE, LOCATION, ITEM, SAFE_POINT, SYSTEM }

val categories = listOf(
    "Electronics",
    "Phone",
    "Laptop",
    "Headphones",
    "Wallet",
    "Bag",
    "Keys",
    "Documents",
    "Student ID",
    "Pet",
    "Clothing",
    "Accessories",
    "Others",
)

data class User(
    val id: String = "",
    val name: String = "",
    val email: String = "",
    val avatarUrl: String = "",
    val phoneOptional: String = "",
    val trustScore: Int = 20,
    val rating: Double = 0.0,
    val reviewCount: Int = 0,
    val successfulReturns: Int = 0,
    val itemsProtected: Int = 0,
    val matchesResolved: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val isVerified: Boolean = false,
    val status: String = "ACTIVE",
)

/** Only coarse coordinates and public descriptions belong in this model. */
data class Item(
    val id: String = "",
    val ownerId: String = "",
    val type: ItemType = ItemType.FOUND,
    val title: String = "",
    val description: String = "",
    val category: String = "Others",
    val brand: String = "",
    val color: String = "",
    val images: List<String> = emptyList(),
    val latitude: Double = 10.777,
    val longitude: Double = 106.695,
    val locationName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val lostOrFoundDate: Long = createdAt,
    val status: ItemStatus = ItemStatus.ACTIVE,
    val reward: String = "",
    val matchEnabled: Boolean = true,
    val organizationId: String? = null,
    val organizationType: String? = null,
    val safePointId: String? = null,
    val aiImageMatching: Boolean = false,
)

data class PrivateItemDetails(
    val itemId: String = "",
    val ownerId: String = "",
    val details: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
)

data class ReportDraft(
    val type: ItemType = ItemType.LOST,
    val title: String = "",
    val category: String = "Others",
    val brand: String = "",
    val color: String = "",
    val description: String = "",
    val privateDetails: String = "",
    val images: List<String> = emptyList(),
    val latitude: Double = 10.777,
    val longitude: Double = 106.695,
    val locationName: String = "",
    val date: Long = System.currentTimeMillis(),
    val reward: String = "",
    val matchEnabled: Boolean = true,
    val aiImageMatching: Boolean = false,
)

data class MatchBreakdown(
    val category: Int = 0,
    val brand: Int? = null,
    val color: Int? = null,
    val text: Int = 0,
    val semantic: Int? = null,
    val location: Int = 0,
    val time: Int = 0,
    val image: Int? = null,
)

data class ItemMatch(
    val id: String = "",
    val lostId: String = "",
    val foundId: String = "",
    val score: Int = 0,
    val breakdown: MatchBreakdown = MatchBreakdown(),
    val createdAt: Long = System.currentTimeMillis(),
    val participantIds: List<String> = emptyList(),
    val imageProvider: String = "",
    val imageExplanation: String = "",
    val imageStatus: String = "",
)

data class PhotoSuggestion(
    val title: String = "",
    val category: String = "Others",
    val brand: String = "",
    val color: String = "",
    val description: String = "",
    val provider: String = "Gemini",
)

data class RagQueryFilters(
    val itemType: ItemType? = null,
    val category: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val radiusKm: Double? = null,
    val daysWindow: Int? = null,
    val excludeMine: Boolean = false,
    val language: String = "vi",
    val topK: Int = 6,
)

data class RagCitation(
    val itemId: String = "",
    val title: String = "",
    val itemType: String = "FOUND",
    val category: String = "Others",
    val locationName: String = "",
    val denseScore: Double = 0.0,
    val lexicalScore: Double = 0.0,
    val hybridScore: Double = 0.0,
    val distanceKm: Double? = null,
    val citedInAnswer: Boolean = false,
)

data class RagSearchResult(
    val query: String = "",
    val answer: String = "",
    val confidence: String = "none",
    val citations: List<RagCitation> = emptyList(),
    val followUpQuestions: List<String> = emptyList(),
    val guardrailBlocked: Boolean = false,
    val retrievalMode: String = "hybrid_rrf_pgvector",
    val latencyMs: Long = 0,
)

data class ItemsPage(
    val items: List<Item> = emptyList(),
    val hasMore: Boolean = false,
    val nextOffset: Int = 0,
)

data class Claim(
    val id: String = "",
    val itemId: String = "",
    val claimantId: String = "",
    val finderId: String = "",
    val answers: String = "",
    val proofImages: List<String> = emptyList(),
    val verificationScore: Int? = null,
    val status: ClaimStatus = ClaimStatus.PENDING,
    val createdAt: Long = System.currentTimeMillis(),
    val finderConfirmed: Boolean = false,
    val ownerConfirmed: Boolean = false,
    val participantIds: List<String> = listOf(claimantId, finderId),
)

data class Chat(
    val id: String = "",
    val itemId: String = "",
    val participantIds: List<String> = emptyList(),
    val lastMessage: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val unreadCounts: Map<String, Int> = emptyMap(),
    val lastReadAt: Map<String, Long> = emptyMap(),
)

data class Message(
    val id: String = "",
    val chatId: String = "",
    val senderId: String = "",
    val text: String = "",
    val kind: MessageKind = MessageKind.TEXT,
    val createdAt: Long = System.currentTimeMillis(),
    val participantIds: List<String> = emptyList(),
)

data class ProtectedItem(
    val id: String = "",
    val ownerId: String = "",
    val title: String = "",
    val category: String = "Others",
    val place: String = "",
    val token: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

data class AppNotification(
    val id: String = "",
    val userId: String = "",
    val title: String = "",
    val body: String = "",
    val route: String = "home",
    val read: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

data class Review(
    val id: String = "",
    val claimId: String = "",
    val authorId: String = "",
    val recipientId: String = "",
    val stars: Int = 5,
    val comment: String = "",
)

data class SafetyReport(
    val id: String = "",
    val authorId: String = "",
    val targetId: String = "",
    val reason: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

data class AppState(
    val ready: Boolean = false,
    val currentUserId: String? = null,
    val users: List<User> = emptyList(),
    val items: List<Item> = emptyList(),
    val matches: List<ItemMatch> = emptyList(),
    val claims: List<Claim> = emptyList(),
    val chats: List<Chat> = emptyList(),
    val messages: List<Message> = emptyList(),
    val protectedItems: List<ProtectedItem> = emptyList(),
    val notifications: List<AppNotification> = emptyList(),
    val favorites: Map<String, List<String>> = emptyMap(),
    val blocked: Map<String, List<String>> = emptyMap(),
    val reviews: List<Review> = emptyList(),
    val reports: List<SafetyReport> = emptyList(),
    val syncError: String? = null,
    val isAdmin: Boolean = false,
) {
    val me: User? get() = users.find { it.id == currentUserId }
    val myMatches: List<ItemMatch> get() = matches.filter { currentUserId in it.participantIds }
    val myClaims: List<Claim> get() = claims.filter { currentUserId in it.participantIds }
    val myChats: List<Chat> get() = chats.filter { currentUserId in it.participantIds }.sortedByDescending { it.updatedAt }
    val myNotifications: List<AppNotification> get() = notifications.filter { it.userId == currentUserId }.sortedByDescending { it.createdAt }
    val myProtectedItems: List<ProtectedItem> get() = protectedItems.filter { it.ownerId == currentUserId }
    val savedIds: List<String> get() = favorites[currentUserId].orEmpty()

    fun isBlocked(other: String): Boolean =
        other in blocked[currentUserId].orEmpty() || currentUserId in blocked[other].orEmpty()
}

data class ModerationMessage(
    val senderName: String = "",
    val text: String = "",
    val createdAt: Long = 0,
)

data class ModerationReport(
    val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val targetId: String = "",
    val targetType: String = "",
    val targetUserId: String = "",
    val targetName: String = "",
    val targetTitle: String = "",
    val reason: String = "",
    val context: String = "",
    val messages: List<ModerationMessage> = emptyList(),
    val status: String = "PENDING",
    val decision: String = "",
    val adminNote: String = "",
    val createdAt: Long = 0,
    val resolvedAt: Long = 0,
    val resolvedBy: String = "",
)

data class AccountRestriction(
    val userId: String = "",
    val name: String = "",
    val reason: String = "",
    val createdAt: Long = 0,
    val expiresAt: Long = 0,
)

data class ModerationPage(
    val reports: List<ModerationReport> = emptyList(),
    val restrictions: List<AccountRestriction> = emptyList(),
    val hasMore: Boolean = false,
)
