package com.findback.app.data.remote

import android.content.Context
import android.net.Uri
import coil.Coil
import coil.annotation.ExperimentalCoilApi
import com.findback.app.data.local.DeviceNotifications
import com.findback.app.domain.model.*
import com.findback.app.domain.repository.FindBackRepository
import com.findback.app.domain.repository.StatePersistence
import com.findback.app.domain.repository.StoredState
import com.findback.app.domain.usecase.Validation
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.round

/** Shared online state backed by Supabase PostgreSQL, pgvector RAG, and Edge Functions. */
class SupabaseRepository(
    private val context: Context,
    private val cache: StatePersistence,
) : FindBackRepository {

    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var poll: Job? = null

    @Volatile
    private var generation = 0

    private val mutable = MutableStateFlow(AppState())
    override val state = mutable.asStateFlow()
    override val isDemo = false

    private val progress = MutableStateFlow<Float?>(null)
    override val uploadProgress = progress.asStateFlow()

    init {
        SupabaseTransport.initialize(context)
    }

    private fun uid(): String = SupabaseTransport.currentUserId ?: error("Vui lòng đăng nhập.")
    private fun id(): String = UUID.randomUUID().toString()

    private fun stop() {
        generation++
        poll?.cancel()
        poll = null
    }

    private suspend fun emit(value: AppState) {
        lock.withLock {
            cache.save(StoredState(value))
            mutable.value = value
        }
    }

    private suspend fun snapshot(epoch: Int = generation) {
        val user = uid()
        val response = try {
            SupabaseTransport.json("/rest/v1/rpc/findback_snapshot")
        } catch (e: SupabaseHttpException) {
            if (SupabaseTransport.currentUserId == null) {
                DeviceNotifications.signOut(context)
                clearImages()
                emit(AppState(ready = true))
            }
            throw e
        }
        val next = gson.fromJson(response, AppState::class.java)
        lock.withLock {
            if (epoch == generation && SupabaseTransport.currentUserId == user) {
                DeviceNotifications.activate(context, user, next.myNotifications)
                cache.save(StoredState(next))
                mutable.value = next
                DeviceNotifications.receive(context, user, next.myNotifications)
                DeviceNotifications.recordSync(context, user, true)
            }
        }
    }

    private suspend fun call(
        action: String,
        args: Map<String, Any?> = emptyMap(),
        refreshSnapshot: Boolean = true,
    ): JsonObject {
        uid()
        val edgeActions = setOf("refreshMatches", "analyzePhoto", "deleteAccount", "indexItem", "ragSearch")
        val endpoint = if (action in edgeActions) {
            "/functions/v1/findback"
        } else {
            "/rest/v1/rpc/findback_command"
        }

        val result = try {
            SupabaseTransport.json(endpoint, mapOf("action" to action, "args" to args))
        } catch (e: SupabaseHttpException) {
            if (SupabaseTransport.currentUserId == null) {
                DeviceNotifications.signOut(context)
                clearImages()
                emit(AppState(ready = true))
            }
            throw e
        }

        if (refreshSnapshot && action !in setOf("deleteAccount", "indexItem", "ragSearch")) {
            if (action == "ensureUser") {
                snapshot()
            } else {
                try {
                    snapshot()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (SupabaseTransport.currentUserId == null) {
                        emit(AppState(ready = true))
                        error("Tài khoản không còn khả dụng. Vui lòng đăng nhập lại.")
                    }
                    lock.withLock {
                        mutable.value = mutable.value.copy(
                            syncError = "Thao tác đã được lưu. Đang chờ mạng để cập nhật dữ liệu.",
                        )
                    }
                }
            }
        }
        return result.asJsonObject
    }

    override suspend fun initialize() {
        stop()
        val user = SupabaseTransport.currentUserId
        if (user == null) {
            emit(AppState(ready = true))
            return
        }
        val saved = cache.load()?.state
        if (saved?.currentUserId == user) {
            mutable.value = saved.copy(ready = true)
        }
        try {
            call("ensureUser")
            listen()
        } catch (e: Exception) {
            if (SupabaseTransport.currentUserId == null) {
                emit(AppState(ready = true))
                return
            }
            if (saved?.currentUserId == user) {
                emit(
                    saved.copy(
                        ready = true,
                        syncError = "Đang dùng dữ liệu lưu trên máy. Kết nối mạng để đồng bộ.",
                    ),
                )
                listen()
            } else {
                emit(AppState(ready = true))
                throw e
            }
        }
    }

    private fun listen() {
        stop()
        val epoch = generation
        poll = scope.launch {
            while (isActive && epoch == generation) {
                delay(5000)
                if (SupabaseTransport.currentUserId == null) {
                    DeviceNotifications.signOut(context)
                    clearImages()
                    emit(AppState(ready = true))
                    break
                }
                if (!SupabaseTransport.foreground) continue
                try {
                    snapshot(epoch)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    lock.withLock {
                        if (epoch == generation) {
                            mutable.value = if (SupabaseTransport.currentUserId == null) {
                                AppState(ready = true)
                            } else {
                                mutable.value.copy(
                                    syncError = "Đồng bộ tạm gián đoạn. Kiểm tra kết nối mạng.",
                                )
                            }
                        }
                    }
                    delay(10000)
                }
            }
        }
    }

    override suspend fun login(email: String, password: String) {
        DeviceNotifications.signOut(context)
        Validation.requireValid(Validation.login(email, password))
        stop()
        val result = SupabaseTransport.json(
            "/auth/v1/token?grant_type=password",
            mapOf("email" to email.trim(), "password" to password),
            authenticated = false,
        ).asJsonObject
        SupabaseTransport.saveSession(result)
        try {
            call("ensureUser")
            listen()
        } catch (e: Exception) {
            SupabaseTransport.clear()
            emit(AppState(ready = true))
            throw e
        }
    }

    override suspend fun register(name: String, email: String, password: String) {
        Validation.requireValid(Validation.registration(name, email, password, password, true))
        SupabaseTransport.json(
            "/functions/v1/findback",
            mapOf(
                "action" to "register",
                "args" to mapOf(
                    "name" to name.trim(),
                    "email" to email.trim(),
                    "password" to password,
                ),
            ),
            authenticated = false,
        )
        login(email, password)
    }

    override suspend fun googleLogin(idToken: String) {
        error("Phương thức đăng nhập này hiện chưa khả dụng.")
    }

    override suspend fun forgotPassword(email: String) {
        error("Chức năng khôi phục mật khẩu hiện chưa khả dụng.")
    }

    override suspend fun verifyEmail() {
        error("Email chưa được xác minh quyền sở hữu.")
    }

    @OptIn(ExperimentalCoilApi::class)
    private fun clearImages() {
        Coil.imageLoader(context).memoryCache?.clear()
        Coil.imageLoader(context).diskCache?.clear()
    }

    override suspend fun logout() {
        DeviceNotifications.signOut(context)
        stop()
        runCatching { SupabaseTransport.json("/auth/v1/logout") }
        SupabaseTransport.clear()
        clearImages()
        emit(AppState(ready = true))
    }

    override suspend fun switchDemoUser(id: String) {
        error("Bản online: đăng xuất rồi đăng nhập tài khoản khác.")
    }

    private suspend fun upload(
        value: String,
        path: String,
        onProgress: (Float) -> Unit = {},
    ): String {
        if (value.startsWith("sb://")) return value
        require(!value.startsWith("demo:")) { "Chọn ảnh thật để đăng online." }
        val bytes = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(Uri.parse(value))?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(65536)
                while (true) {
                    ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    require(out.size() <= 6291456) { "Ảnh quá lớn; chọn ảnh dưới 6 MB." }
                }
                out.toByteArray()
            } ?: error("Không đọc được ảnh.")
        }
        require(bytes.size >= 2 && bytes[0] == (-1).toByte() && bytes[1] == (-40).toByte()) {
            "Chọn ảnh JPEG qua bộ chọn ảnh của app."
        }
        val key = "$path/${id()}.jpg"
        SupabaseTransport.request(
            "/storage/v1/object/findback-media/$key",
            bytes,
            contentType = "image/jpeg",
            progress = onProgress,
        )
        return "sb://findback-media/$key"
    }

    override suspend fun publish(draft: ReportDraft): String {
        Validation.requireValid(Validation.report(draft))
        val key = id()
        val photos = try {
            draft.images.mapIndexed { i, v ->
                upload(v, "item_images/${uid()}/$key") { p ->
                    progress.value = (i + p) / draft.images.size
                }
            }
        } finally {
            progress.value = null
        }

        @Suppress("UNCHECKED_CAST")
        val args = gson.fromJson(
            gson.toJson(draft.copy(images = photos)),
            Map::class.java,
        ) as Map<String, Any?>
        val result = call("publish", args + mapOf("id" to key)).get("id").asString

        lock.withLock {
            val current = mutable.value
            if (current.currentUserId == uid() && current.items.none { it.id == result }) {
                val item = Item(
                    id = result,
                    ownerId = uid(),
                    type = draft.type,
                    title = draft.title.trim(),
                    description = draft.description.trim(),
                    category = draft.category,
                    brand = draft.brand,
                    color = draft.color,
                    images = photos,
                    latitude = round(draft.latitude * 1000) / 1000,
                    longitude = round(draft.longitude * 1000) / 1000,
                    locationName = draft.locationName.trim(),
                    lostOrFoundDate = draft.date,
                    reward = draft.reward,
                    matchEnabled = draft.matchEnabled,
                    aiImageMatching = draft.aiImageMatching,
                )
                val next = current.copy(items = current.items + item)
                cache.save(StoredState(next))
                mutable.value = next
            }
        }

        // Index newly published item into pgvector and refresh matches in background
        scope.launch {
            runCatching { call("indexItem", mapOf("itemId" to result), refreshSnapshot = false) }
            runCatching { refreshMatches() }
        }
        return result
    }

    override suspend fun refreshMatches() {
        call("refreshMatches")
    }

    override suspend fun ragSearch(
        query: String,
        filters: RagQueryFilters,
    ): RagSearchResult {
        val args = buildMap<String, Any?> {
            put("query", query)
            put("language", filters.language)
            put("topK", filters.topK)
            put("excludeMine", filters.excludeMine)
            filters.itemType?.let { put("itemType", it.name) }
            filters.category?.takeIf { it != "All" }?.let { put("category", it) }
            filters.latitude?.let { put("latitude", it) }
            filters.longitude?.let { put("longitude", it) }
            filters.radiusKm?.let { put("radiusKm", it) }
            filters.daysWindow?.let { put("daysWindow", it) }
        }
        val response = call("ragSearch", args, refreshSnapshot = false)
        return gson.fromJson(response, RagSearchResult::class.java)
    }

    override suspend fun fetchItemsPage(
        limit: Int,
        offset: Int,
        type: ItemType?,
        category: String?,
    ): ItemsPage {
        val response = SupabaseTransport.json(
            "/rest/v1/rpc/findback_items_page",
            mapOf(
                "p_limit" to limit,
                "p_offset" to offset,
                "p_type" to type?.name,
                "p_category" to category?.takeIf { it != "All" },
            ),
        )
        return gson.fromJson(response, ItemsPage::class.java)
    }

    override suspend fun toggleFavorite(itemId: String) {
        call("favorite", mapOf("itemId" to itemId))
    }

    override suspend fun submitClaim(
        itemId: String,
        answers: String,
        proof: List<String>,
    ): String {
        require(answers.trim().length in 10..2000 && proof.size <= 5) {
            "Mô tả đặc điểm riêng trong 10–2000 ký tự."
        }
        val key = id()
        val photos = proof.map { upload(it, "claim_evidence/${uid()}/$key") }
        return call(
            "claim",
            mapOf("id" to key, "itemId" to itemId, "answers" to answers, "proofImages" to photos),
        ).get("id").asString
    }

    override suspend fun reviewClaim(claimId: String, approve: Boolean) {
        call("reviewClaim", mapOf("id" to claimId, "approve" to approve))
    }

    override suspend fun openChat(itemId: String, otherId: String): String =
        call("openChat", mapOf("itemId" to itemId, "otherId" to otherId)).get("id").asString

    override suspend fun sendMessage(chatId: String, text: String, kind: MessageKind) {
        val body = if (kind == MessageKind.IMAGE) {
            upload(text, "chat_images/$chatId/${uid()}")
        } else {
            text
        }
        call("sendMessage", mapOf("chatId" to chatId, "text" to body, "kind" to kind.name))
    }

    override suspend fun markChatRead(chatId: String) {
        call("readChat", mapOf("chatId" to chatId))
    }

    override suspend fun analyzePhoto(image: String): PhotoSuggestion {
        var uri: String? = null
        try {
            uri = upload(image, "ai_inputs/${uid()}") { progress.value = it }
            progress.value = null
            return gson.fromJson(
                call("analyzePhoto", mapOf("image" to uri, "consent" to true), refreshSnapshot = false),
                PhotoSuggestion::class.java,
            )
        } finally {
            progress.value = null
            uri?.let {
                runCatching {
                    SupabaseTransport.request(
                        "/storage/v1/object/findback-media",
                        gson.toJson(mapOf("prefixes" to listOf(it.removePrefix("sb://findback-media/"))))
                            .toByteArray(),
                        method = "DELETE",
                    )
                }
            }
        }
    }

    override suspend fun confirmReturn(claimId: String) {
        call("confirmReturn", mapOf("id" to claimId))
    }

    override suspend fun reviewReturn(claimId: String, stars: Int, comment: String) {
        call("reviewReturn", mapOf("id" to claimId, "stars" to stars, "comment" to comment))
    }

    override suspend fun addProtected(title: String, category: String, place: String): String =
        call("addProtected", mapOf("title" to title, "category" to category, "place" to place))
            .get("id").asString

    override suspend fun removeProtected(id: String) {
        call("removeProtected", mapOf("id" to id))
    }

    override suspend fun scanTag(token: String): String =
        call("scanTag", mapOf("token" to token)).get("id").asString

    override suspend fun markNotificationsRead() {
        call("readNotifications")
    }

    override suspend fun blockUser(id: String, blocked: Boolean) {
        call("block", mapOf("id" to id, "blocked" to blocked))
    }

    override suspend fun report(targetId: String, reason: String) {
        call("report", mapOf("targetId" to targetId, "reason" to reason))
    }

    override suspend fun reportChat(chatId: String, reason: String) {
        call("report", mapOf("targetId" to chatId, "reason" to reason, "targetType" to "CHAT"))
    }

    private suspend fun admin(action: String, args: Map<String, Any?> = emptyMap()): JsonElement =
        SupabaseTransport.json("/rest/v1/rpc/findback_admin", mapOf("action" to action, "args" to args))

    override suspend fun moderation(status: String, offset: Int): ModerationPage =
        gson.fromJson(admin("list", mapOf("status" to status, "offset" to offset)), ModerationPage::class.java)

    override suspend fun moderationDetail(reportId: String): ModerationReport =
        gson.fromJson(admin("detail", mapOf("id" to reportId)), ModerationReport::class.java)

    override suspend fun moderate(reportId: String, decision: String, note: String, days: Int) {
        admin("decide", mapOf("id" to reportId, "decision" to decision, "note" to note, "days" to days))
        snapshot()
    }

    override suspend fun unrestrict(userId: String, note: String) {
        admin("unban", mapOf("userId" to userId, "note" to note))
        snapshot()
    }

    override suspend fun updateProfile(name: String, avatar: String) {
        val image = if (avatar.isBlank()) "" else upload(avatar, "avatars/${uid()}")
        call("profile", mapOf("name" to name, "avatarUrl" to image))
    }

    override suspend fun closeItem(id: String) {
        call("closeItem", mapOf("id" to id))
    }

    override suspend fun deleteAccount() {
        val user = uid()
        call("deleteAccount")
        DeviceNotifications.forget(context, user)
        stop()
        SupabaseTransport.clear()
        clearImages()
        emit(AppState(ready = true))
    }

    override suspend fun privateDetails(itemId: String): String {
        if (state.value.items.none { it.id == itemId && it.ownerId == uid() }) return ""
        val result = SupabaseTransport.json(
            "/rest/v1/fb_documents?collection=eq.private_details&id=eq.$itemId&select=data",
            method = "GET",
        ).asJsonArray
        return result.firstOrNull()?.asJsonObject?.getAsJsonObject("data")?.get("details")?.asString.orEmpty()
    }
}
