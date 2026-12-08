package com.findback.app.data.remote

import android.content.Context
import androidx.work.*
import com.findback.app.BuildConfig
import com.findback.app.data.local.DeviceNotifications
import com.findback.app.domain.model.AppNotification
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class PushPhase { OFF, CONNECTING, READY, FAILED, UNAVAILABLE }
data class PushStatus(val phase: PushPhase, val lastReceivedAt: Long = 0)
internal data class PushBinding(val user: String, val device: String, val proof: String, val binding: String, val revision: Long)

/** Device credentials are private to this installation. Google sender credentials stay on the server. */
object SupabasePush {
    private const val REGISTER_TAG = "findback-push-register"
    private fun prefs(c: Context) = c.getSharedPreferences("supabase_push_v1", Context.MODE_PRIVATE)
    private fun workName(b: PushBinding) = "findback-push-${b.device}-${b.revision}"
    private fun changed(){DeviceNotifications.pushStatusChanged()}
    fun initialize(c: Context) {
        if (!BuildConfig.FCM_ENABLED)return
        if (FirebaseApp.getApps(c).none {it.name == FirebaseApp.DEFAULT_APP_NAME})FirebaseApp.initializeApp(c, FirebaseOptions.Builder().setApplicationId(BuildConfig.FCM_APP_ID).setProjectId(BuildConfig.FCM_PROJECT_ID).setGcmSenderId(BuildConfig.FCM_SENDER_ID).setApiKey(BuildConfig.FCM_API_KEY).build())
        FirebaseMessaging.getInstance().isAutoInitEnabled = DeviceNotifications.enabled(c, SupabaseTransport.currentUserId) && DeviceNotifications.permitted(c)
    }
    private fun existing(c: Context): PushBinding? {
        val p = prefs(c);return PushBinding(p.getString("user", null)?:return null, p.getString("device", null)?:return null, p.getString("proof", null)?:return null, p.getString("binding", null)?:return null, p.getLong("revision", 0))
    }
    @Synchronized internal fun binding(c: Context) = existing(c)?.takeIf {it.user == SupabaseTransport.currentUserId && DeviceNotifications.enabled(c, it.user) && DeviceNotifications.permitted(c)}
    internal fun current(c: Context, b: PushBinding) = binding(c) == b
    @Synchronized fun activate(c: Context, uid: String, active: Boolean) {
        if (!BuildConfig.FCM_ENABLED || SupabaseTransport.currentUserId != uid)return
        if (!active){deactivate(c);return}
        val p = prefs(c);var b = existing(c)
        if (b?.user != uid){
            deactivate(c)
            val device = p.getString("device", null)?:UUID.randomUUID().toString()
            val proof = p.getString("proof", null)?:ByteArray(32).also{SecureRandom().nextBytes(it)}.joinToString(""){"%02x".format(it)}
            b = PushBinding(uid, device, proof, UUID.randomUUID().toString(), p.getLong("revision", 0)+1)
            p.edit().putString("user", uid).putString("device", device).putString("proof", proof).putString("binding", b.binding).putLong("revision", b.revision).putString("phase", PushPhase.CONNECTING.name).remove("registered_at").remove("last_received").commit();changed()
            schedule(c, b);return
        }
        val age = System.currentTimeMillis()-p.getLong("registered_at", 0)
        val phase = status(c, uid).phase
        val sinceAttempt = System.currentTimeMillis()-p.getLong("attempted_at", 0)
        val interval = if (phase == PushPhase.UNAVAILABLE)TimeUnit.MINUTES.toMillis(5)else TimeUnit.MINUTES.toMillis(1)
        if ((phase == PushPhase.READY && age>TimeUnit.HOURS.toMillis(24)) || phase == PushPhase.CONNECTING || (phase != PushPhase.READY && sinceAttempt>interval))schedule(c, b)
    }
    @Synchronized fun deactivate(c: Context) {
        val p = prefs(c);val old = existing(c)?:return
        val revision = p.getLong("revision", 0)+1
        p.edit().remove("user").remove("binding").remove("registered_at").remove("last_received").putLong("revision", revision).putString("phase", PushPhase.OFF.name).commit()
        WorkManager.getInstance(c).cancelAllWorkByTag(REGISTER_TAG)
        // A newer revision makes a late registration unable to re-enable an opted-out device.
        val work = OneTimeWorkRequestBuilder<PushUnregisterWorker>().setInputData(workDataOf("user" to old.user, "device" to old.device, "proof" to old.proof, "binding" to old.binding, "revision" to revision)).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(c).enqueueUniqueWork("findback-push-unregister-${old.device}-$revision", ExistingWorkPolicy.KEEP, work)
        runCatching{if (FirebaseApp.getApps(c).any{it.name == FirebaseApp.DEFAULT_APP_NAME})FirebaseMessaging.getInstance().isAutoInitEnabled = false};changed()
    }
    private fun schedule(c: Context, b: PushBinding, replace: Boolean = false) {
        val work = OneTimeWorkRequestBuilder<PushRegistrationWorker>().setInputData(workDataOf("user" to b.user, "binding" to b.binding, "revision" to b.revision)).addTag(REGISTER_TAG).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS).build()
        WorkManager.getInstance(c).enqueueUniqueWork(workName(b), if (replace)ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, work)
    }
    fun retry(c: Context){binding(c)?.let{mark(c, it, PushPhase.CONNECTING);schedule(c, it, true)}}
    @Synchronized fun newToken(c: Context, token: String) {observeToken(c, token);binding(c)?.let{schedule(c, it)}}
    @Synchronized internal fun observeToken(c: Context, token: String): Long {
        val p = prefs(c)
        if (p.getString("token", null) != token)p.edit().putString("token", token).putLong("token_generation", p.getLong("token_generation", 0)+1).commit()
        return p.getLong("token_generation", 0)
    }
    internal fun tokenGeneration(c: Context) = prefs(c).getLong("token_generation", 0)
    @Synchronized internal fun attempt(c: Context, b: PushBinding){if (current(c, b))prefs(c).edit().putLong("attempted_at", System.currentTimeMillis()).apply()}
    @Synchronized internal fun mark(c: Context, b: PushBinding, phase: PushPhase) {
        if (!current(c, b))return
        prefs(c).edit().putString("phase", phase.name).also {if (phase == PushPhase.READY)it.putLong("registered_at", System.currentTimeMillis())}.apply();changed()
    }
    fun status(c: Context, uid: String?): PushStatus {
        val p = prefs(c)
        if (!BuildConfig.FCM_ENABLED || uid == null || p.getString("user", null) != uid || !DeviceNotifications.enabled(c, uid))return PushStatus(PushPhase.OFF)
        return PushStatus(runCatching{PushPhase.valueOf(p.getString("phase", PushPhase.CONNECTING.name)!!)}.getOrDefault(PushPhase.CONNECTING), p.getLong("last_received", 0))
    }
    fun receive(c: Context, sender: String?, data: Map<String, String>): Boolean {
        if (!BuildConfig.FCM_ENABLED || sender != BuildConfig.FCM_SENDER_ID || data["type"] != "findback.notification.v1")return false
        SupabaseTransport.initialize(c)
        val b = binding(c)?:return false
        if (data["userId"] != b.user || data["binding"] != b.binding)return false
        val id = data["id"]?.takeIf{it.matches(Regex("[A-Za-z0-9_-]{1,160}"))}?:return false
        val createdAt = data["createdAt"]?.toLongOrNull()?.takeIf{it>0}?:return false
        val route = DeviceNotifications.safeRoute(data["route"])?:return false
        val n = AppNotification(id = id, userId = b.user, title = data["title"].orEmpty().take(120), body = data["body"].orEmpty().take(240), route = route, createdAt = createdAt)
        if (!current(c, b))return false
        DeviceNotifications.receive(c, b.user, listOf(n))
        synchronized(this){if (current(c, b)){prefs(c).edit().putLong("last_received", System.currentTimeMillis()).apply();changed()}}
        return true
    }
    suspend fun requestTest(c: Context) {
        val b = binding(c)?:error("Bật thông báo trước khi kiểm tra.")
        check(status(c, b.user).phase == PushPhase.READY){"Chờ kết nối thông báo đẩy hoàn tất."}
        SupabaseTransport.json("/rest/v1/rpc/findback_push_device", mapOf("action" to "check", "args" to mapOf("device" to b.device, "proof" to b.proof, "binding" to b.binding, "revision" to b.revision)))
    }
}

class PushRegistrationWorker(context: Context, params: WorkerParameters): CoroutineWorker(context, params) {
    internal var available: () -> Boolean = {GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(applicationContext) == ConnectionResult.SUCCESS}
    internal var tokenSource: suspend () -> String = {SupabasePush.initialize(applicationContext);FirebaseMessaging.getInstance().isAutoInitEnabled = true;FirebaseMessaging.getInstance().token.await()}
    internal var register: suspend (PushBinding, String, Long) -> Unit = {b, token, generation ->
        val result = SupabaseTransport.json("/rest/v1/rpc/findback_push_device", mapOf("action" to "register", "args" to mapOf("device" to b.device, "proof" to b.proof, "binding" to b.binding, "revision" to b.revision, "tokenGeneration" to generation, "token" to token))).asJsonObject
        check(result.get("registered")?.asBoolean == true){"Chưa đăng ký được thông báo đẩy."}
    }
    override suspend fun doWork(): Result {
        SupabaseTransport.initialize(applicationContext)
        val b = SupabasePush.binding(applicationContext)?:return Result.success()
        if (inputData.getString("user") != b.user || inputData.getString("binding") != b.binding || inputData.getLong("revision", -1) != b.revision)return Result.success()
        SupabasePush.attempt(applicationContext, b)
        if (!available()){SupabasePush.mark(applicationContext, b, PushPhase.UNAVAILABLE);return Result.failure()}
        return try{
            val token = tokenSource();if (!SupabasePush.current(applicationContext, b))return Result.success()
            require(token.length in 30..4096)
            val generation = SupabasePush.observeToken(applicationContext, token)
            register(b, token, generation)
            if (!SupabasePush.current(applicationContext, b))return Result.success()
            if (generation != SupabasePush.tokenGeneration(applicationContext))return Result.retry()
            SupabasePush.mark(applicationContext, b, PushPhase.READY);Result.success()
        }catch (e: CancellationException){throw e}catch (_: Exception){SupabasePush.mark(applicationContext, b, PushPhase.FAILED);if (runAttemptCount<5)Result.retry()else Result.failure()}
    }
}
class PushUnregisterWorker(context: Context, params: WorkerParameters): CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        SupabaseTransport.initialize(applicationContext)
        val uid = inputData.getString("user")?:return Result.success()
        if (SupabaseTransport.currentUserId != uid)return Result.success()
        return try{
            SupabaseTransport.json("/rest/v1/rpc/findback_push_device", mapOf("action" to "unregister", "args" to mapOf("device" to inputData.getString("device"), "proof" to inputData.getString("proof"), "binding" to inputData.getString("binding"), "revision" to inputData.getLong("revision", 0))))
            Result.success()
        }catch (e: CancellationException){throw e}catch (_: Exception){if (runAttemptCount<3)Result.retry()else Result.failure()}
    }
}
