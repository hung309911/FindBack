package com.findback.app.domain.repository

import com.findback.app.domain.model.*
import com.findback.app.domain.usecase.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.math.round

/** Device-local, deterministic demo. No network identity is implied by its accounts. */
class FakeRepository(
    private val persistence: StatePersistence = MemoryPersistence(),
    private val engine: AIMatchingService = MockAIMatchingService(),
) : FindBackRepository {
    private val mutable = MutableStateFlow(AppState())
    override val state = mutable.asStateFlow()
    override val isDemo = true
    private val lock = Mutex()
    private var saved = StoredState()

    private fun uid(): String = saved.state.currentUserId ?: error("Please sign in first.")
    private fun id(): String = UUID.randomUUID().toString()

    private suspend fun commit(
        s: AppState,
        privateData: List<PrivateItemDetails> = saved.privateDetails,
        credentials: Map<String, Credential> = saved.credentials,
    ) {
        val next = StoredState(s, privateData, credentials)
        persistence.save(next)
        saved = next
        mutable.value = s
    }

    private fun notify(
        s: AppState,
        user: String,
        title: String,
        body: String,
        route: String,
    ): AppState = s.copy(
        notifications = s.notifications + AppNotification(id(), user, title, body, route),
    )

    private fun credential(user: String, password: String): Credential {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return Credential(user, Base64.getEncoder().encodeToString(salt), hash(password, salt))
    }

    private fun hash(password: String, salt: ByteArray): String {
        val spec = PBEKeySpec(password.toCharArray(), salt, 120000, 256)
        return try {
            Base64.getEncoder().encodeToString(
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).encoded,
            )
        } finally {
            spec.clearPassword()
        }
    }

    private fun rematch(s: AppState): AppState {
        val matches = engine.findMatches(s.items)
        var next = s.copy(matches = matches)
        matches.filter { m -> s.matches.none { it.id == m.id } }.forEach { m ->
            m.participantIds.forEach { user ->
                next = notify(
                    next,
                    user,
                    "Possible match found",
                    "A report matches ${m.score}% of your item's available details.",
                    "match/${m.id}",
                )
            }
        }
        return next
    }

    override suspend fun initialize() = lock.withLock {
        if (mutable.value.ready) return@withLock
        val disk = persistence.load()
        if (disk != null) {
            saved = disk
            mutable.value = disk.state.copy(ready = true)
        } else {
            val s = rematch(DemoData.state())
            commit(
                s,
                s.items.map {
                    PrivateItemDetails(
                        it.id,
                        it.ownerId,
                        "A small scratch inside the left corner.",
                        it.latitude,
                        it.longitude,
                    )
                },
                s.users.associate { it.email to credential(it.id, "FindBack123!") },
            )
        }
    }

    override suspend fun login(email: String, password: String) = lock.withLock {
        Validation.requireValid(Validation.login(email, password))
        val value = saved.credentials[email.trim().lowercase()]
            ?: error("The email or password is incorrect.")
        require(
            MessageDigest.isEqual(
                hash(password, Base64.getDecoder().decode(value.salt)).toByteArray(),
                value.hash.toByteArray(),
            ),
        ) { "The email or password is incorrect." }
        commit(saved.state.copy(currentUserId = value.userId))
    }

    override suspend fun register(name: String, email: String, password: String) = lock.withLock {
        Validation.requireValid(Validation.registration(name, email, password, password, true))
        val key = email.trim().lowercase()
        require(key !in saved.credentials) {
            "An account with that email already exists on this device."
        }
        val user = User(id(), name.trim(), key)
        commit(
            saved.state.copy(users = saved.state.users + user, currentUserId = user.id),
            credentials = saved.credentials + (key to credential(user.id, password)),
        )
    }

    override suspend fun googleLogin(idToken: String) {
        error("Google sign-in is not configured in offline demo mode.")
    }

    override suspend fun forgotPassword(email: String) {
        Validation.requireValid(Validation.login(email, "placeholder"))
        error("Demo accounts are local. Demo password: FindBack123!")
    }

    override suspend fun verifyEmail() {
        error("Local demo cannot send a verification email.")
    }

    override suspend fun logout() = lock.withLock {
        commit(saved.state.copy(currentUserId = null))
    }

    override suspend fun switchDemoUser(id: String) = lock.withLock {
        require(id in setOf("hung", "alex") && saved.state.users.any { it.id == id }) {
            "This demo account is no longer available."
        }
        commit(saved.state.copy(currentUserId = id))
    }

    override suspend fun publish(draft: ReportDraft): String = lock.withLock {
        Validation.requireValid(Validation.report(draft))
        val owner = uid()
        val key = id()
        val item = Item(
            id = key,
            ownerId = owner,
            type = draft.type,
            title = draft.title.trim(),
            description = draft.description.trim(),
            category = draft.category,
            brand = draft.brand.trim(),
            color = draft.color.trim(),
            images = draft.images,
            latitude = round(draft.latitude * 1000) / 1000,
            longitude = round(draft.longitude * 1000) / 1000,
            locationName = draft.locationName.trim(),
            lostOrFoundDate = draft.date,
            reward = draft.reward,
            matchEnabled = draft.matchEnabled,
            aiImageMatching = draft.aiImageMatching,
        )
        commit(
            rematch(saved.state.copy(items = listOf(item) + saved.state.items)),
            saved.privateDetails + PrivateItemDetails(
                key,
                owner,
                draft.privateDetails.trim(),
                draft.latitude,
                draft.longitude,
            ),
        )
        key
    }

    override suspend fun refreshMatches() = lock.withLock {
        commit(rematch(saved.state))
    }

    override suspend fun ragSearch(
        query: String,
        filters: RagQueryFilters,
    ): RagSearchResult = lock.withLock {
        val startedAt = System.currentTimeMillis()
        val raw = query.trim()
        val injectionRegex = Regex(
            "(ignore\\s+(all\\s+)?(previous|prior|above)\\s+instructions?|reveal\\s+(your\\s+)?(system|private|secret)|bỏ\\s+qua\\s+(mọi|tất\\s+cả)?\\s*(hướng\\s+dẫn|chỉ\\s+thị)|tiết\\s+lộ\\s+thông\\s+tin\\s+riêng\\s+tư|drop\\s+table|union\\s+select)",
            RegexOption.IGNORE_CASE,
        )
        val cleaned = raw
            .replace(Regex("\\b(?:\\+?84|0)(?:3|5|7|8|9)\\d{8}\\b"), "[PHONE_REDACTED]")
            .replace(Regex("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b"), "[EMAIL_REDACTED]")
            .replace(Regex("\\b\\d{9,12}\\b"), "[ID_REDACTED]")

        if (raw.length < 2 || injectionRegex.containsMatchIn(raw)) {
            return@withLock RagSearchResult(
                query = cleaned,
                answer = if (filters.language == "en") {
                    "Blocked by AI Guardrails: Please enter a valid lost-and-found description without system instructions or SQL commands."
                } else {
                    "Đã bị AI Guardrails chặn: Vui lòng nhập mô tả đồ vật hợp lệ, không chứa câu lệnh hệ thống hay SQL."
                },
                confidence = "none",
                citations = emptyList(),
                guardrailBlocked = true,
                retrievalMode = "local_demo_hybrid",
                latencyMs = System.currentTimeMillis() - startedAt,
            )
        }

        fun normVi(text: String): String =
            java.text.Normalizer.normalize(text.lowercase().replace('đ', 'd'), java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{M}"), "")

        val conceptLexicon = mapOf(
            "obj_wallet" to listOf("bop", "wallet", "purse", "cardholder", "vi da", "vi nam", "vi tien"),
            "obj_headphones" to listOf("tai nghe", "tainghe", "airpods", "airpod", "earbuds", "headphones", "bluetooth"),
            "obj_phone" to listOf("dien thoai", "dienthoai", "iphone", "smartphone", "phone", "samsung"),
            "obj_bag" to listOf("ba lo", "balo", "tui", "backpack", "bag", "nike"),
            "obj_student_id" to listOf("the sinh vien", "the sv", "mssv", "student id", "student"),
            "obj_laptop" to listOf("laptop", "may tinh", "macbook"),
            "obj_keys" to listOf("chia khoa", "keys", "key"),
            "attr_brown" to listOf("nau", "ca phe", "brown", "da bo", "leather"),
            "attr_white" to listOf("trang", "white", "bac", "silver"),
            "attr_black" to listOf("den", "black"),
            "attr_blue" to listOf("xanh", "blue", "navy"),
            "attr_purple" to listOf("tim", "purple"),
            "attr_park" to listOf("cong vien", "park", "central park"),
        )
        val diacriticLexicon = mapOf(
            "obj_wallet" to listOf("ví", "bóp"),
            "attr_black" to listOf("đen"),
            "attr_white" to listOf("trắng"),
        )

        fun extractConcepts(text: String): Set<String> {
            val lowerPadded = " " + text.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim() + " "
            val normPadded = " " + normVi(text).replace(Regex("[^a-z0-9]+"), " ").trim() + " "
            val found = mutableSetOf<String>()
            diacriticLexicon.forEach { (k, triggers) ->
                if (triggers.any { lowerPadded.contains(" $it ") }) found += k
            }
            conceptLexicon.forEach { (k, triggers) ->
                if (triggers.any { normPadded.contains(" $it ") }) found += k
            }
            return found
        }

        val qConcepts = extractConcepts(cleaned)
        val qObjConcepts = qConcepts.filter { it.startsWith("obj_") }.toSet()

        val s = saved.state
        val user = s.currentUserId
        val nowMs = System.currentTimeMillis()
        val candidates = s.items.filter { item ->
            item.status in setOf(ItemStatus.ACTIVE, ItemStatus.MATCHED) &&
                (filters.itemType == null || item.type == filters.itemType) &&
                (filters.category == null || filters.category == "All" || item.category == filters.category) &&
                (!filters.excludeMine || item.ownerId != user) &&
                !s.isBlocked(item.ownerId) &&
                (filters.daysWindow == null || filters.daysWindow <= 0 ||
                    item.lostOrFoundDate >= nowMs - filters.daysWindow * 86_400_000L)
        }

        val scored = candidates.mapNotNull { item ->
            val distKm = if (filters.latitude != null && filters.longitude != null) {
                MockAIMatchingService.distanceKm(
                    filters.latitude,
                    filters.longitude,
                    item.latitude,
                    item.longitude,
                )
            } else {
                null
            }
            if (distKm != null && filters.radiusKm != null && filters.radiusKm > 0 && distKm > filters.radiusKm) {
                return@mapNotNull null
            }

            val docText = "${item.title} ${item.description} ${item.category} ${item.brand} ${item.color} ${item.locationName}"
            val lexScore = engine.calculateTextSimilarity(cleaned, docText) / 100.0
            val dConcepts = extractConcepts(docText)
            val dObjConcepts = dConcepts.filter { it.startsWith("obj_") }.toSet()
            val conceptScore = if (qConcepts.isNotEmpty()) {
                val overlap = qConcepts.count { it in dConcepts }.toDouble()
                val objBonus = if (qObjConcepts.isNotEmpty() && qObjConcepts.any { it in dObjConcepts }) 0.35 else 0.0
                val objPenalty = if (qObjConcepts.isNotEmpty() && dObjConcepts.isNotEmpty() && qObjConcepts.none { it in dObjConcepts }) 0.35 else 1.0
                ((overlap / qConcepts.size) * 0.65 + objBonus).coerceAtMost(1.0) * objPenalty
            } else {
                0.0
            }
            val containsBoost = if (normVi(docText).contains(normVi(cleaned))) 0.35 else 0.0
            val denseScore = (conceptScore * 0.8 + containsBoost).coerceAtMost(1.0)
            val total = (0.65 * denseScore + 0.35 * lexScore).coerceAtMost(1.0)
            if (total < 0.22) {
                null
            } else {
                RagCitation(
                    itemId = item.id,
                    title = item.title,
                    itemType = item.type.name,
                    category = item.category,
                    locationName = item.locationName,
                    denseScore = denseScore,
                    lexicalScore = lexScore,
                    hybridScore = total,
                    distanceKm = distKm,
                    citedInAnswer = true,
                )
            }
        }.sortedByDescending { it.hybridScore }.take(filters.topK.coerceIn(1, 15))

        val answer = if (scored.isEmpty()) {
            if (filters.language == "en") {
                "No matching public reports were found for \"$cleaned\". The assistant abstained to prevent hallucination."
            } else {
                "Chưa tìm thấy bài đăng công khai nào đủ phù hợp với \"$cleaned\". Hệ thống chủ động từ chối bịa kết quả."
            }
        } else {
            val summary = scored.take(3).mapIndexed { i, c ->
                val pct = (c.hybridScore * 100).toInt()
                "${i + 1}. ${c.title} (${c.locationName} · $pct%)"
            }.joinToString("\n")
            if (filters.language == "en") {
                "Found ${scored.size} grounded report(s):\n$summary\n\nNote: AI suggestions do not prove ownership. Verify private details via Claim."
            } else {
                "Tìm thấy ${scored.size} bài đăng liên quan nhất:\n$summary\n\nLưu ý: Gợi ý AI không chứng minh quyền sở hữu. Hãy xác minh đặc điểm riêng qua mục Nhận đồ."
            }
        }

        RagSearchResult(
            query = cleaned,
            answer = answer,
            confidence = when {
                scored.isEmpty() -> "none"
                scored.first().hybridScore >= 0.45 -> "high"
                else -> "medium"
            },
            citations = scored,
            followUpQuestions = if (scored.isEmpty()) {
                listOf(
                    if (filters.language == "en") "Try adding color, brand, or nearby area."
                    else "Hãy thử thêm màu sắc, thương hiệu hoặc khu vực gần đó.",
                )
            } else {
                emptyList()
            },
            guardrailBlocked = false,
            retrievalMode = "local_demo_hybrid",
            latencyMs = System.currentTimeMillis() - startedAt,
        )
    }

    override suspend fun toggleFavorite(itemId: String) = lock.withLock {
        val user = uid()
        require(saved.state.items.any { it.id == itemId }) { "Item not found." }
        val ids = saved.state.favorites[user].orEmpty()
        val changed = if (itemId in ids) ids - itemId else ids + itemId
        commit(saved.state.copy(favorites = saved.state.favorites + (user to changed)))
    }

    override suspend fun submitClaim(
        itemId: String,
        answers: String,
        proof: List<String>,
    ): String = lock.withLock {
        val user = uid()
        val s = saved.state
        val item = s.items.find { it.id == itemId } ?: error("Item not found.")
        require(item.type == ItemType.FOUND && item.ownerId != user) {
            "You can only claim another member's found item."
        }
        require(item.status in setOf(ItemStatus.ACTIVE, ItemStatus.MATCHED)) {
            "This item is not available for a new claim."
        }
        require(!s.isBlocked(item.ownerId)) { "This connection is blocked." }
        require(answers.trim().length in 10..2000 && proof.size <= 5) {
            "Describe a unique detail in 10–2000 characters; attach up to 5 photos."
        }
        require(
            s.claims.none {
                it.itemId == itemId && it.claimantId == user && it.status != ClaimStatus.REJECTED
            },
        ) { "You already have a claim for this item." }

        val claimant = s.users.find { it.id == user }
        val hidden = saved.privateDetails.find { it.itemId == itemId }?.details.orEmpty()
        val claim = Claim(
            id = id(),
            itemId = itemId,
            claimantId = user,
            finderId = item.ownerId,
            answers = answers.trim(),
            proofImages = proof,
            verificationScore = EvidenceAssessment.score(
                hidden,
                answers,
                proof.size,
                claimant?.isVerified == true,
                claimant?.trustScore ?: 0,
            ),
        )
        commit(
            notify(
                s.copy(claims = s.claims + claim),
                item.ownerId,
                "New ownership claim",
                "Review the private evidence for ${item.title}.",
                "verification/${claim.id}",
            ),
        )
        claim.id
    }

    override suspend fun reviewClaim(claimId: String, approve: Boolean) = lock.withLock {
        val s = saved.state
        val c = s.claims.find { it.id == claimId } ?: error("Claim not found.")
        require(c.finderId == uid()) { "Only the finder can review this claim." }
        require(c.status in setOf(ClaimStatus.PENDING, ClaimStatus.UNDER_REVIEW)) {
            "This claim has already been reviewed."
        }
        require(!s.isBlocked(c.claimantId)) { "This connection is blocked." }
        require(
            !approve || s.claims.none {
                it.itemId == c.itemId && it.status in setOf(ClaimStatus.APPROVED, ClaimStatus.COMPLETED)
            },
        ) { "Another claim has already been approved." }

        val claims = s.claims.map {
            when {
                it.id == claimId -> it.copy(status = if (approve) ClaimStatus.APPROVED else ClaimStatus.REJECTED)
                approve && it.itemId == c.itemId && it.status in setOf(ClaimStatus.PENDING, ClaimStatus.UNDER_REVIEW) ->
                    it.copy(status = ClaimStatus.REJECTED)
                else -> it
            }
        }
        val items = s.items.map {
            if (approve && it.id == c.itemId) it.copy(status = ItemStatus.CLAIMED) else it
        }
        commit(
            notify(
                rematch(s.copy(claims = claims, items = items)),
                c.claimantId,
                if (approve) "Claim approved" else "Claim not approved",
                "Open your claim to see the next step.",
                "verification/$claimId",
            ),
        )
    }

    override suspend fun openChat(itemId: String, otherId: String): String = lock.withLock {
        val user = uid()
        val s = saved.state
        require(otherId != user && s.users.any { it.id == otherId }) { "Choose another member." }
        require(!s.isBlocked(otherId)) { "This connection is blocked." }
        val item = s.items.find { it.id == itemId }
        val tag = s.protectedItems.find { it.id == itemId }
        require((item?.ownerId ?: tag?.ownerId) in listOf(user, otherId)) {
            "This conversation must include the reporter."
        }
        val participants = listOf(user, otherId).sorted()
        val chat = s.chats.find { it.itemId == itemId && it.participantIds.sorted() == participants }
            ?: Chat(id(), itemId, participants)
        if (s.chats.none { it.id == chat.id }) commit(s.copy(chats = s.chats + chat))
        chat.id
    }

    override suspend fun sendMessage(
        chatId: String,
        text: String,
        kind: MessageKind,
    ) = lock.withLock {
        val user = uid()
        val s = saved.state
        val chat = s.chats.find { it.id == chatId } ?: error("Conversation not found.")
        require(user in chat.participantIds) { "You are not in this conversation." }
        require(chat.participantIds.none { it != user && s.isBlocked(it) }) {
            "This conversation is blocked."
        }
        require(kind != MessageKind.SYSTEM && text.trim().length in 1..2000) {
            "Write a message of 1–2000 characters."
        }
        val message = Message(id(), chatId, user, text.trim(), kind, participantIds = chat.participantIds)
        val other = chat.participantIds.first { p -> p != user }
        var next = s.copy(
            messages = s.messages + message,
            chats = s.chats.map {
                if (it.id == chatId) {
                    it.copy(
                        lastMessage = if (kind == MessageKind.TEXT) message.text else kind.name.lowercase(),
                        updatedAt = message.createdAt,
                        unreadCounts = it.unreadCounts + (other to ((it.unreadCounts[other] ?: 0) + 1)),
                    )
                } else {
                    it
                }
            },
        )
        chat.participantIds.filter { it != user }.forEach {
            next = notify(next, it, "New message", "You have a new message in FindBack.", "chat/$chatId")
        }
        commit(next)
    }

    override suspend fun markChatRead(chatId: String) = lock.withLock {
        val user = uid()
        require(saved.state.chats.any { it.id == chatId && user in it.participantIds }) {
            "Conversation unavailable."
        }
        commit(
            saved.state.copy(
                chats = saved.state.chats.map {
                    if (it.id == chatId) {
                        it.copy(
                            unreadCounts = it.unreadCounts + (user to 0),
                            lastReadAt = it.lastReadAt + (user to System.currentTimeMillis()),
                        )
                    } else {
                        it
                    }
                },
            ),
        )
    }

    override suspend fun analyzePhoto(image: String): PhotoSuggestion {
        error("Gemini image analysis is available in the online build after Supabase setup.")
    }

    override suspend fun confirmReturn(claimId: String) = lock.withLock {
        val user = uid()
        val s = saved.state
        val old = s.claims.find { it.id == claimId } ?: error("Claim not found.")
        require(user in old.participantIds) { "Only the participants can confirm a return." }
        if (old.status == ClaimStatus.COMPLETED) return@withLock
        require(old.status == ClaimStatus.APPROVED) { "The finder must approve the claim first." }
        require(user == old.finderId || old.finderConfirmed) {
            "Wait for the finder to mark the handover first."
        }
        val changed = if (user == old.finderId) {
            old.copy(finderConfirmed = true)
        } else {
            old.copy(ownerConfirmed = true, status = ClaimStatus.COMPLETED)
        }
        val complete = changed.status == ClaimStatus.COMPLETED
        var next = s.copy(
            claims = s.claims.map { if (it.id == claimId) changed else it },
            items = s.items.map { if (complete && it.id == old.itemId) it.copy(status = ItemStatus.RETURNED) else it },
            users = s.users.map {
                if (complete && it.id in old.participantIds) {
                    it.copy(
                        successfulReturns = it.successfulReturns + 1,
                        matchesResolved = it.matchesResolved + 1,
                        trustScore = (it.trustScore + 2).coerceAtMost(100),
                    )
                } else {
                    it
                }
            },
        )
        next = notify(
            next,
            if (user == old.finderId) old.claimantId else old.finderId,
            if (complete) "Item successfully returned" else "Please confirm receipt",
            if (complete) "Thank you for helping your community." else "Only confirm after you have the item.",
            "verification/$claimId",
        )
        commit(next)
    }

    override suspend fun reviewReturn(claimId: String, stars: Int, comment: String) = lock.withLock {
        val user = uid()
        val s = saved.state
        val claim = s.claims.find { it.id == claimId } ?: error("Claim not found.")
        require(user in claim.participantIds && claim.status == ClaimStatus.COMPLETED) {
            "Complete the return before leaving a review."
        }
        require(stars in 1..5 && comment.length <= 1000) {
            "Choose 1–5 stars and keep the review under 1000 characters."
        }
        require(s.reviews.none { it.claimId == claimId && it.authorId == user }) {
            "You already reviewed this return."
        }
        val other = claim.participantIds.first { it != user }
        val review = Review(id(), claimId, user, other, stars, comment.trim())
        commit(
            s.copy(
                reviews = s.reviews + review,
                users = s.users.map {
                    if (it.id == other) {
                        it.copy(
                            rating = (it.rating * it.reviewCount + stars) / (it.reviewCount + 1),
                            reviewCount = it.reviewCount + 1,
                            trustScore = (it.trustScore + if (stars >= 4) 1 else 0).coerceAtMost(100),
                        )
                    } else {
                        it
                    }
                },
            ),
        )
    }

    override suspend fun addProtected(title: String, category: String, place: String): String = lock.withLock {
        val user = uid()
        require(title.trim().length in 2..100 && category in categories && place.length <= 100) {
            "Enter a title, category and a short place label."
        }
        val item = ProtectedItem(id(), user, title.trim(), category, place.trim(), id())
        commit(
            saved.state.copy(
                protectedItems = saved.state.protectedItems + item,
                users = saved.state.users.map {
                    if (it.id == user) it.copy(itemsProtected = it.itemsProtected + 1) else it
                },
            ),
        )
        item.id
    }

    override suspend fun removeProtected(id: String) = lock.withLock {
        val user = uid()
        val s = saved.state
        require(s.protectedItems.any { it.id == id && it.ownerId == user }) { "Tag not found." }
        commit(
            s.copy(
                protectedItems = s.protectedItems.filterNot { it.id == id },
                users = s.users.map {
                    if (it.id == user) it.copy(itemsProtected = (it.itemsProtected - 1).coerceAtLeast(0)) else it
                },
            ),
        )
    }

    override suspend fun scanTag(token: String): String {
        val tag = lock.withLock {
            uid()
            val item = saved.state.protectedItems.find { it.token == token }
                ?: error("This QR tag was not found on this device. Demo tags are local.")
            if (item.ownerId != uid()) {
                commit(
                    notify(
                        saved.state,
                        item.ownerId,
                        "QR tag scanned",
                        "Someone scanned your ${item.title} tag.",
                        "protected",
                    ),
                )
            }
            item
        }
        require(tag.ownerId != state.value.currentUserId) {
            "This is your own QR tag. Switch to Alex in demo mode to try the finder flow."
        }
        return openChat(tag.id, tag.ownerId)
    }

    override suspend fun markNotificationsRead() = lock.withLock {
        val user = uid()
        commit(
            saved.state.copy(
                notifications = saved.state.notifications.map {
                    if (it.userId == user) it.copy(read = true) else it
                },
            ),
        )
    }

    override suspend fun blockUser(id: String, blocked: Boolean) = lock.withLock {
        val user = uid()
        require(id != user) { "You cannot block yourself." }
        val ids = saved.state.blocked[user].orEmpty()
        commit(
            saved.state.copy(
                blocked = saved.state.blocked + (user to if (blocked) (ids + id).distinct() else ids - id),
            ),
        )
    }

    override suspend fun report(targetId: String, reason: String) = lock.withLock {
        val user = uid()
        require(reason.trim().length in 3..1000) { "Add a report reason." }
        commit(
            saved.state.copy(
                reports = saved.state.reports + SafetyReport(id(), user, targetId, reason.trim()),
            ),
        )
    }

    override suspend fun updateProfile(name: String, avatar: String) = lock.withLock {
        val user = uid()
        require(name.trim().length in 2..80) { "Use 2–80 characters for your name." }
        commit(
            saved.state.copy(
                users = saved.state.users.map {
                    if (it.id == user) it.copy(name = name.trim(), avatarUrl = avatar) else it
                },
            ),
        )
    }

    override suspend fun closeItem(id: String) = lock.withLock {
        val user = uid()
        val s = saved.state
        val item = s.items.find { it.id == id && it.ownerId == user }
            ?: error("Only the reporter can close this report.")
        require(item.status !in setOf(ItemStatus.CLAIMED, ItemStatus.RETURNED)) {
            "Finish the approved return before closing a report."
        }
        val pending = s.claims
            .filter { it.itemId == id && it.status in setOf(ClaimStatus.PENDING, ClaimStatus.UNDER_REVIEW) }
            .map { it.id }
        commit(
            rematch(
                s.copy(
                    items = s.items.map { if (it.id == id) it.copy(status = ItemStatus.CLOSED) else it },
                    claims = s.claims.map { if (it.id in pending) it.copy(status = ClaimStatus.REJECTED) else it },
                ),
            ),
        )
    }

    override suspend fun deleteAccount() = lock.withLock {
        val user = uid()
        val s = saved.state
        val removed = s.items.filter { it.ownerId == user }.map { it.id }
        val chats = s.chats.filter { user in it.participantIds }.map { it.id }
        commit(
            rematch(
                s.copy(
                    currentUserId = null,
                    users = s.users.filterNot { it.id == user },
                    items = s.items.filterNot { it.ownerId == user },
                    claims = s.claims.filterNot { user in it.participantIds || it.itemId in removed },
                    chats = s.chats.filterNot { it.id in chats },
                    messages = s.messages.filterNot { it.chatId in chats },
                    protectedItems = s.protectedItems.filterNot { it.ownerId == user },
                    notifications = s.notifications.filterNot { it.userId == user },
                    favorites = s.favorites.filterKeys { it != user }.mapValues { it.value - removed.toSet() },
                    blocked = s.blocked.filterKeys { it != user }.mapValues { it.value - user },
                    reviews = s.reviews.filterNot { it.authorId == user || it.recipientId == user },
                    reports = s.reports.filterNot { it.authorId == user },
                ),
            ),
            saved.privateDetails.filterNot { it.ownerId == user },
            saved.credentials.filterValues { it.userId != user },
        )
    }

    override suspend fun privateDetails(itemId: String): String = lock.withLock {
        val user = uid()
        saved.privateDetails.find { it.itemId == itemId && it.ownerId == user }?.details.orEmpty()
    }
}
