package com.findback.app

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.NotificationChannel
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.findback.app.data.local.DeviceNotifications
import com.findback.app.data.local.NotificationWorker
import com.findback.app.data.remote.SupabaseTransport
import com.findback.app.domain.model.AppNotification
import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NotificationDeliveryTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private fun account(uid: String?) {SupabaseTransport::class.java.getDeclaredField("session").apply{isAccessible = true}.set(null, uid?.let {JsonObject().apply{add("user", JsonObject().apply{addProperty("id", it)})}})}
    @Before fun setup() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(java.util.concurrent.Executor{it.run()}).build())
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        context.getSharedPreferences("device_notifications_v1", 0).edit().clear().commit()
        context.getSharedPreferences("supabase_push_v1", 0).edit().clear().commit()
        account("member")
        DeviceNotifications.signOut(context)
    }
    @After fun cleanup(){DeviceNotifications.signOut(context)
        account(null)}
    private fun notice(id: String = "new", user: String = "member", at: Long = System.currentTimeMillis()+1000) = AppNotification(id = id, userId = user, title = "Tin nhắn mới", body = "Nội dung riêng tư", route = "chat/one", createdAt = at)
    @Test fun newNotificationIsDeliveredOnceWithPrivateLockScreenAndInternalRoute() {
        DeviceNotifications.enable(context, "member", true, emptyList())
        val n = notice()
        DeviceNotifications.receive(context, "member", listOf(n))
        DeviceNotifications.receive(context, "member", listOf(n))
        val alert = manager.activeNotifications.single().notification
        assertEquals(Notification.VISIBILITY_PRIVATE, alert.visibility)
        assertEquals("Bạn có hoạt động mới.", alert.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        val intent = shadowOf(alert.contentIntent).savedIntent
        assertEquals("member", intent.getStringExtra(DeviceNotifications.USER))
        assertEquals("chat/one", intent.getStringExtra(DeviceNotifications.ROUTE))
    }
    @Test fun historicBaselineAndOtherRecipientsDoNotCreateAlertsAndReadCancels() {
        val baseline = notice("baseline")
        DeviceNotifications.enable(context, "member", true, listOf(baseline))
        DeviceNotifications.receive(context, "member", listOf(baseline, notice("old", at = 1), notice("foreign", user = "other")))
        assertEquals(0, manager.activeNotifications.size)
        val n = notice()
        DeviceNotifications.receive(context, "member", listOf(n))
        assertEquals(1, manager.activeNotifications.size)
        DeviceNotifications.receive(context, "member", listOf(n.copy(read = true)))
        assertEquals(0, manager.activeNotifications.size)
    }
    @Test fun logoutAndAccountSwitchCannotExposePreviousUsersAlerts() {
        DeviceNotifications.enable(context, "member", true, emptyList())
        DeviceNotifications.receive(context, "member", listOf(notice()))
        assertEquals(1, manager.activeNotifications.size)
        DeviceNotifications.signOut(context)
        assertEquals(0, manager.activeNotifications.size)
        account("other")
        DeviceNotifications.enable(context, "other", true, emptyList())
        DeviceNotifications.receive(context, "member", listOf(notice("stale")))
        assertEquals(0, manager.activeNotifications.size)
        assertTrue(DeviceNotifications.enabled(context, "other"))
    }
    @Test fun deniedPermissionDoesNotEnableDelivery() {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        DeviceNotifications.enable(context, "member", true, emptyList())
        DeviceNotifications.receive(context, "member", listOf(notice()))
        assertFalse(DeviceNotifications.enabled(context, "member"))
        assertEquals(0, manager.activeNotifications.size)
    }
    @Test fun routeWhitelistRejectsExternalOrMalformedTargets() {
        listOf("https://evil.example", "admin/report/../users", "chat/a?token=secret", "item/", "").forEach{assertNull(DeviceNotifications.safeRoute(it))}
        listOf("admin/report/report-1", "chat/one", "protected", "notifications").forEach{assertEquals(it, DeviceNotifications.safeRoute(it))}
    }
    @Test fun grantedAndroidPermissionActivatesDeliveryAfterFreshServerSnapshot() {
        val old = notice("baseline", at = 1000)
        DeviceNotifications.activate(context, "member", listOf(old))
        assertTrue(DeviceNotifications.enabled(context, "member"))
        DeviceNotifications.receive(context, "member", listOf(old))
        assertEquals(0, manager.activeNotifications.size)
        DeviceNotifications.receive(context, "member", listOf(notice(at = 1500)))
        assertEquals(1, manager.activeNotifications.size)
    }
    @Test fun enabledChoiceSurvivesLogoutButAlertsAndAccountBindingDoNot() {
        DeviceNotifications.enable(context, "member", true, emptyList())
        DeviceNotifications.receive(context, "member", listOf(notice()))
        DeviceNotifications.signOut(context)
        assertFalse(DeviceNotifications.enabled(context, "member"))
        assertEquals(0, manager.activeNotifications.size)
        account("other")
        DeviceNotifications.activate(context, "other", emptyList())
        DeviceNotifications.receive(context, "member", listOf(notice("private")))
        assertEquals(0, manager.activeNotifications.size)
        DeviceNotifications.signOut(context)
        account("member")
        DeviceNotifications.activate(context, "member", emptyList())
        assertTrue(DeviceNotifications.enabled(context, "member"))
        DeviceNotifications.receive(context, "member", listOf(notice("after-login")))
        assertEquals(1, manager.activeNotifications.size)
    }
    @Test fun explicitOptOutRemainsOffAfterLoggingBackIn() {
        DeviceNotifications.enable(context, "member", false, emptyList())
        DeviceNotifications.signOut(context)
        DeviceNotifications.activate(context, "member", emptyList())
        assertFalse(DeviceNotifications.enabled(context, "member"))
        DeviceNotifications.receive(context, "member", listOf(notice()))
        assertEquals(0, manager.activeNotifications.size)
    }
    @Test fun serverWatermarkDoesNotDependOnPhoneClock() {
        DeviceNotifications.enable(context, "member", true, listOf(notice("history", at = 1000)))
        DeviceNotifications.receive(context, "member", listOf(notice("server-event", at = 2000)))
        assertEquals("Tin nhắn mới", manager.activeNotifications.single().notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }
    @Test fun newChannelSupportsSoundAndHeadsUp() {
        DeviceNotifications.activate(context, "member", emptyList())
        val channel = manager.getNotificationChannel(DeviceNotifications.CHANNEL)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertNotNull(channel.sound)
        assertTrue(channel.shouldVibrate())
    }
    @Test fun waitingForAndroidPermissionDoesNotSilentlyOptTheAccountOut() {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        DeviceNotifications.activate(context, "member", emptyList())
        DeviceNotifications.activate(context, "member", emptyList())
        assertFalse(DeviceNotifications.enabled(context, "member"))
        assertTrue(DeviceNotifications.requested(context, "member"))
        assertFalse(DeviceNotifications.permissionRequested(context, "member"))
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        DeviceNotifications.activate(context, "member", emptyList())
        assertTrue(DeviceNotifications.enabled(context, "member"))
    }
    @Test fun upgradingDoesNotOverrideLegacyChannelMuteAndBlock() {
        manager.createNotificationChannel(NotificationChannel("findback_activity", "Legacy", NotificationManager.IMPORTANCE_NONE).apply{setSound(null, null)})
        DeviceNotifications.activate(context, "member", emptyList())
        val channel = manager.getNotificationChannel(DeviceNotifications.CHANNEL)
        assertEquals(NotificationManager.IMPORTANCE_NONE, channel.importance)
        assertNull(channel.sound)
        assertFalse(DeviceNotifications.permitted(context))
        assertFalse(DeviceNotifications.test(context, "member"))
    }
    @Test fun checkButtonPostsRealAndroidNotificationAndKeepsOnlyOneCheckAlert() {
        DeviceNotifications.activate(context, "member", emptyList())
        assertTrue(DeviceNotifications.test(context, "member"))
        val first = manager.activeNotifications.single().tag
        assertTrue(DeviceNotifications.test(context, "member"))
        val alert = manager.activeNotifications.single()
        assertNotEquals(first, alert.tag)
        assertEquals("notifications", shadowOf(alert.notification.contentIntent).savedIntent.getStringExtra(DeviceNotifications.ROUTE))
    }
    @Test fun syncStatusCannotLeakAcrossAccounts() {
        DeviceNotifications.activate(context, "member", emptyList())
        DeviceNotifications.recordSync(context, "member", true)
        assertTrue(DeviceNotifications.status(context, "member").lastSync>0)
        DeviceNotifications.signOut(context)
        account("other")
        DeviceNotifications.activate(context, "other", emptyList())
        assertEquals(0L, DeviceNotifications.status(context, "other").lastSync)
        DeviceNotifications.recordSync(context, "member", false)
        assertFalse(DeviceNotifications.status(context, "other").syncFailed)
    }
    @Test fun backgroundWorkerPostsAlertWithoutActivityOrForegroundSnapshot() = runBlocking {
        DeviceNotifications.activate(context, "member", emptyList())
        SupabaseTransport::class.java.getDeclaredField("foreground").apply{isAccessible = true}.setBoolean(null, false)
        val worker = TestListenableWorkerBuilder<NotificationWorker>(context, inputData = workDataOf(DeviceNotifications.USER to "member")).build()
        worker.source = {listOf(notice("background-message"))}
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
        assertEquals(1, manager.activeNotifications.size)
        assertTrue(DeviceNotifications.status(context, "member").lastSync>0)
    }
    @Test fun obsoleteWorkerDoesNotReadOrDeliverForNewlySignedInAccount() = runBlocking {
        DeviceNotifications.activate(context, "member", emptyList())
        var reads = 0
        val worker = TestListenableWorkerBuilder<NotificationWorker>(context, inputData = workDataOf(DeviceNotifications.USER to "old-account")).build()
        worker.source = {reads++
            listOf(notice())}
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
        assertEquals(0, reads)
        assertEquals(0, manager.activeNotifications.size)
    }
    @Test fun failedBackgroundFetchRetriesAndLeavesUsefulStatus() = runBlocking {
        DeviceNotifications.activate(context, "member", emptyList())
        val worker = TestListenableWorkerBuilder<NotificationWorker>(context, inputData = workDataOf(DeviceNotifications.USER to "member")).build()
        worker.source = {throw java.io.IOException("Disconnected")}
        assertEquals(ListenableWorker.Result.retry(), worker.doWork())
        assertTrue(DeviceNotifications.status(context, "member").syncFailed)
        assertTrue(DeviceNotifications.enabled(context, "member"))
    }
}
