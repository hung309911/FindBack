package com.findback.app.data.local

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import com.findback.app.MainActivity
import com.findback.app.R
import com.findback.app.data.remote.SupabaseHttpException
import com.findback.app.data.remote.SupabaseTransport
import com.findback.app.data.remote.SupabasePush
import com.findback.app.domain.model.AppNotification
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.TimeUnit

data class NotificationStatus(val enabled: Boolean, val permitted: Boolean, val sound: Boolean, val headsUp: Boolean, val backgroundRestricted: Boolean, val powerSave: Boolean, val lastSync: Long, val syncFailed: Boolean, val systemSilenced: Boolean)

/** Preserve account choices, while isolating native delivery and clearing content at logout. */
object DeviceNotifications {
    const val ROUTE = "findback.notification.route"
    const val USER = "findback.notification.user"
    const val CHANNEL = "findback_activity_v2"
    private const val LEGACY_CHANNEL = "findback_activity"
    private const val TAG = "findback-device-notifications"
    private const val LEGACY_WORK = "findback-notifications"
    private val changed = MutableStateFlow(0L)
    val changes = changed.asStateFlow()
    private fun bump(){changed.value = changed.value+1}
    internal fun pushStatusChanged(){bump()}
    private fun prefs(c: Context) = c.getSharedPreferences("device_notifications_v1", Context.MODE_PRIVATE)
    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)
    fun enabled(c: Context, uid: String?) = uid != null && prefs(c).getString("user", null) == uid && prefs(c).getBoolean("enabled", false)
    fun requested(c: Context, uid: String) = prefs(c).getBoolean("wanted.$uid", true)
    fun permissionRequested(c: Context, uid: String) = prefs(c).getBoolean("asked.$uid", false)
    fun markPermissionRequested(c: Context, uid: String){prefs(c).edit().putBoolean("asked.$uid", true).apply()}
    fun permitted(c: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)return false
        if (!NotificationManagerCompat.from(c).areNotificationsEnabled())return false
        val ch = manager(c).getNotificationChannel(CHANNEL) ?: manager(c).getNotificationChannel(LEGACY_CHANNEL)
        return ch == null || ch.importance != NotificationManager.IMPORTANCE_NONE
    }
    private fun channel(c: Context) {
        val m = manager(c)
        if (m.getNotificationChannel(CHANNEL) != null)return
        val old = m.getNotificationChannel(LEGACY_CHANNEL)
        val explicit = old != null && ((Build.VERSION.SDK_INT >= 29 && old.hasUserSetImportance()) || old.importance<NotificationManager.IMPORTANCE_DEFAULT)
        val importance = if (explicit)old!!.importance else NotificationManager.IMPORTANCE_HIGH
        m.createNotificationChannel(NotificationChannel(CHANNEL, "Tin nhắn và hoạt động FindBack", importance).apply {
            description = "Tin nhắn, yêu cầu nhận đồ và kết quả báo cáo";lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setSound(if (old != null)old.sound else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), old?.audioAttributes ?: AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            enableVibration(old?.shouldVibrate() ?: true)
        })
    }
    private fun baseline(c: Context, uid: String, notifications: List<AppNotification>) {
        val own = notifications.filter{it.userId == uid}
        // Server timestamps prevent a wrong phone clock from suppressing all future alerts.
        prefs(c).edit().putLong("since", own.maxOfOrNull{it.createdAt} ?: 0L).putStringSet("seen", own.map{it.id}.toSet()).apply()
    }
    @Synchronized fun activate(c: Context, uid: String, notifications: List<AppNotification>) {
        if (SupabaseTransport.currentUserId != uid)return
        channel(c)
        val p = prefs(c)
        val previous = p.getString("user", null)
        val migration = p.getInt("schema", 1)<2
        if (migration && previous != null && !p.contains("wanted.$previous"))p.edit().putBoolean("wanted.$previous", p.getBoolean("enabled", false)).commit()
        val newAccount = previous != uid
        val wanted = requested(c, uid)
        val active = wanted && permitted(c)
        val wasEnabled = enabled(c, uid)
        if (newAccount){WorkManager.getInstance(c).cancelAllWorkByTag(TAG)
            NotificationManagerCompat.from(c).cancelAll()
            p.edit().remove("lastSync").remove("syncFailed").apply()}
        if (newAccount || migration || (!wasEnabled && active))baseline(c, uid, notifications)
        p.edit().putString("user", uid).putInt("schema", 2).putBoolean("wanted.$uid", wanted).putBoolean("enabled", active).apply()
        if (newAccount || migration || wasEnabled != active){
            WorkManager.getInstance(c).cancelUniqueWork(LEGACY_WORK)
            if (active)schedule(c, uid)else WorkManager.getInstance(c).cancelUniqueWork(workName(uid))
            bump()
        }
        SupabasePush.activate(c, uid, active)
    }
    @Synchronized fun enable(c: Context, uid: String, value: Boolean, notifications: List<AppNotification>) {
        if (SupabaseTransport.currentUserId != uid)return
        channel(c)
        val p = prefs(c)
        if (p.getString("user", null) != uid)signOut(c)
        p.edit().putBoolean("wanted.$uid", value).putBoolean("asked.$uid", true).putString("user", uid).putInt("schema", 2).putBoolean("enabled", value && permitted(c)).commit()
        baseline(c, uid, notifications)
        if (enabled(c, uid))schedule(c, uid)else{WorkManager.getInstance(c).cancelAllWorkByTag(TAG)
            NotificationManagerCompat.from(c).cancelAll()}
        bump()
        SupabasePush.activate(c, uid, enabled(c, uid))
    }
    @Synchronized fun signOut(c: Context) {
        SupabasePush.deactivate(c)
        val p = prefs(c)
        val uid = p.getString("user", null)
        if (uid != null && !p.contains("wanted.$uid"))p.edit().putBoolean("wanted.$uid", p.getBoolean("enabled", false)).commit()
        p.edit().remove("user").remove("enabled").remove("seen").remove("since").remove("lastSync").remove("syncFailed").remove("testId").commit()
        WorkManager.getInstance(c).cancelUniqueWork(LEGACY_WORK)
        WorkManager.getInstance(c).cancelAllWorkByTag(TAG)
        NotificationManagerCompat.from(c).cancelAll()
        bump()
    }
    fun forget(c: Context, uid: String){signOut(c)
        prefs(c).edit().remove("wanted.$uid").remove("asked.$uid").apply()}
    fun resume(c: Context){val uid = SupabaseTransport.currentUserId ?: return
        if (enabled(c, uid) && permitted(c))schedule(c, uid)}
    private fun workName(uid: String) = "findback-notifications-$uid"
    private fun schedule(c: Context, uid: String) {
        val work = PeriodicWorkRequestBuilder<NotificationWorker>(15, TimeUnit.MINUTES).setInputData(workDataOf(USER to uid)).addTag(TAG).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork(workName(uid), ExistingPeriodicWorkPolicy.KEEP, work)
    }
    fun syncNow(c: Context, uid: String) {
        if (!enabled(c, uid) || !permitted(c) || SupabaseTransport.currentUserId != uid)return
        val work = OneTimeWorkRequestBuilder<NotificationWorker>().setInputData(workDataOf(USER to uid)).addTag(TAG).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(c).enqueueUniqueWork("findback-notification-check-$uid", ExistingWorkPolicy.REPLACE, work)
    }
    fun recordSync(c: Context, uid: String, ok: Boolean){if (enabled(c, uid) && SupabaseTransport.currentUserId == uid){prefs(c).edit().putBoolean("syncFailed", !ok).apply()
            if (ok)prefs(c).edit().putLong("lastSync", System.currentTimeMillis()).apply()
            bump()}}
    fun status(c: Context, uid: String?): NotificationStatus {
        channel(c)
        val ch = manager(c).getNotificationChannel(CHANNEL)
        val active = enabled(c, uid)
        val audio = c.getSystemService(AudioManager::class.java)
        val quiet = audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0 || manager(c).currentInterruptionFilter.let{it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN}
        return NotificationStatus(active, permitted(c), ch.sound != null && ch.importance >= NotificationManager.IMPORTANCE_DEFAULT, ch.importance >= NotificationManager.IMPORTANCE_HIGH, Build.VERSION.SDK_INT >= 28 && c.getSystemService(ActivityManager::class.java).isBackgroundRestricted, c.getSystemService(PowerManager::class.java).isPowerSaveMode, if (active)prefs(c).getLong("lastSync", 0)else 0, active && prefs(c).getBoolean("syncFailed", false), quiet)
    }
    @Synchronized fun test(c: Context, uid: String): Boolean {
        if (!enabled(c, uid) || !permitted(c) || SupabaseTransport.currentUserId != uid)return false
        prefs(c).getString("testId", null)?.let{NotificationManagerCompat.from(c).cancel(it, it.hashCode())}
        val id = "notification-check-"+UUID.randomUUID()
        prefs(c).edit().putString("testId", id).apply()
        return post(c, uid, AppNotification(id = id, userId = uid, title = "Thông báo FindBack", body = "Thông báo trên điện thoại đã được bật.", route = "notifications"))
    }
    @android.annotation.SuppressLint("MissingPermission")
    private fun post(c: Context, uid: String, n: AppNotification): Boolean {
        if (!permitted(c) || SupabaseTransport.currentUserId != uid || !enabled(c, uid))return false
        channel(c)
        val route = safeRoute(n.route) ?: "notifications"
        val intent = Intent(c, MainActivity::class.java).setAction("com.findback.app.NOTIFICATION").setData(android.net.Uri.parse("findback-internal://notification/${n.id}")).putExtra(ROUTE, route).putExtra(USER, uid).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(c, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val publicVersion = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_brand).setContentTitle("FindBack").setContentText("Bạn có hoạt động mới.").build()
        val alert = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_brand).setContentTitle(n.title.take(120)).setContentText(n.body.take(240)).setStyle(NotificationCompat.BigTextStyle().bigText(n.body.take(240))).setCategory(NotificationCompat.CATEGORY_MESSAGE).setPriority(NotificationCompat.PRIORITY_HIGH).setContentIntent(pending).setAutoCancel(true).setOnlyAlertOnce(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion).build()
        return try{NotificationManagerCompat.from(c).notify(n.id, n.id.hashCode(), alert)
            true}catch (_:SecurityException){false}
    }
    @Synchronized fun receive(c: Context, uid: String, notifications: List<AppNotification>) {
        if (SupabaseTransport.currentUserId != uid || !enabled(c, uid) || !permitted(c))return
        val p = prefs(c)
        val seen = p.getStringSet("seen", emptySet()).orEmpty().toMutableSet()
        val since = p.getLong("since", 0)
        val candidates = notifications.filter{it.userId == uid && it.id.isNotBlank()}.sortedBy{it.createdAt}
        for (n in candidates){
            if (n.read){NotificationManagerCompat.from(c).cancel(n.id, n.id.hashCode())
                seen.add(n.id)
                continue}
            if (n.createdAt<since){seen.add(n.id)
                continue}
            if (n.id in seen)continue
            if (!post(c, uid, n))return
            seen.add(n.id)
        }
        p.edit().putStringSet("seen", (seen.toList().takeLast(1000)+candidates.map{it.id}).toSet()).apply()
    }
    fun safeRoute(value: String?): String? = value?.takeIf {it in listOf("home", "notifications", "matches", "claims", "chats", "profile", "protected", "admin") || it.matches(Regex("(?:item|chat|verification|match)/[A-Za-z0-9_-]{1,160}")) || it.matches(Regex("admin/report/[A-Za-z0-9_-]{1,160}"))}
}
class NotificationWorker(context: Context, params: WorkerParameters): CoroutineWorker(context, params) {
    internal var source: suspend () -> List<AppNotification> = {
        val rows = SupabaseTransport.json("/rest/v1/fb_documents?collection=eq.notifications&select=data&order=data-%3E%3EcreatedAt.desc&limit=200", method = "GET").asJsonArray
        val gson = Gson()
        rows.map{gson.fromJson(it.asJsonObject.get("data"), AppNotification::class.java)}
    }
    override suspend fun doWork(): Result {
        SupabaseTransport.initialize(applicationContext)
        val uid = inputData.getString(DeviceNotifications.USER) ?: return Result.success()
        if (uid != SupabaseTransport.currentUserId || !DeviceNotifications.enabled(applicationContext, uid))return Result.success()
        return try{
            val notifications = source()
            DeviceNotifications.receive(applicationContext, uid, notifications)
            DeviceNotifications.recordSync(applicationContext, uid, true)
            Result.success()
        }catch (e:CancellationException){throw e}catch (e:SupabaseHttpException){
            val current = SupabaseTransport.currentUserId
            if (e.code == "PT403" || current == null){if (current == null || current == uid)DeviceNotifications.signOut(applicationContext)
                Result.success()}else if (current != uid)Result.success()else{DeviceNotifications.recordSync(applicationContext, uid, false)
                if (runAttemptCount<3)Result.retry()else Result.failure()}
        }catch (_:Exception){DeviceNotifications.recordSync(applicationContext, uid, false)
            if (runAttemptCount<3)Result.retry()else Result.failure()}
    }
}
