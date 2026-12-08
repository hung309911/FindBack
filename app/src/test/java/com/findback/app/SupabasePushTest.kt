package com.findback.app

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.work.*
import androidx.work.testing.*
import com.findback.app.data.local.DeviceNotifications
import com.findback.app.data.remote.*
import com.findback.app.domain.model.AppNotification
import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SupabasePushTest {
    private val c get() = RuntimeEnvironment.getApplication()
    private val manager get() = c.getSystemService(NotificationManager::class.java)
    private fun account(uid:String?){SupabaseTransport::class.java.getDeclaredField("session").apply{isAccessible = true}.set(null, uid?.let{JsonObject().apply{add("user", JsonObject().apply{addProperty("id", it)})}})}
    @Before fun setup(){
        WorkManagerTestInitHelper.initializeTestWorkManager(c, Configuration.Builder().setExecutor(java.util.concurrent.Executor{it.run()}).build())
        c.getSharedPreferences("device_notifications_v1", 0).edit().clear().commit()
        c.getSharedPreferences("supabase_push_v1", 0).edit().clear().commit()
        shadowOf(c).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        account("member")
        DeviceNotifications.activate(c, "member", listOf(AppNotification(id = "history", userId = "member", createdAt = 1000)))
    }
    @After fun cleanup(){DeviceNotifications.signOut(c)
        account(null)}
    private fun payload(id:String = "push-note") = mapOf("type" to "findback.notification.v1", "id" to id, "userId" to "member", "binding" to SupabasePush.binding(c)!!.binding, "createdAt" to "2000", "route" to "chat/one", "title" to "Tin nhắn mới", "body" to "Bạn có tin nhắn mới. Mở FindBack để xem.")
    private fun worker(b:PushBinding = SupabasePush.binding(c)!!) = TestListenableWorkerBuilder<PushRegistrationWorker>(c, inputData = workDataOf("user" to b.user, "binding" to b.binding, "revision" to b.revision)).build().apply{available = {true}
        tokenSource = {"fixture-fcm-token-"+"a".repeat(80)}
        register = {_, _, _ -> }}
    @Test fun enabledAccountHasPrivateInstallationProofAndConnectingStatus(){val b = SupabasePush.binding(c)!!
        assertTrue(b.proof.matches(Regex("[a-f0-9]{64}")))
        assertEquals("member", b.user)
        assertEquals(PushPhase.CONNECTING, SupabasePush.status(c, "member").phase)}
    @Test fun dataMessageCreatesAndroidAlertWithoutOpenActivity(){
        SupabaseTransport::class.java.getDeclaredField("foreground").apply{isAccessible = true}.setBoolean(null, false)
        assertTrue(SupabasePush.receive(c, BuildConfig.FCM_SENDER_ID, payload()))
        assertEquals(1, manager.activeNotifications.size)
        assertTrue(SupabasePush.status(c, "member").lastReceivedAt>0)
    }
    @Test fun wrongSenderRecipientBindingAndExternalRoutesCannotDisplay(){
        val p = payload()
        assertFalse(SupabasePush.receive(c, "wrong-project", p))
        assertFalse(SupabasePush.receive(c, BuildConfig.FCM_SENDER_ID, p+("userId" to "other")))
        assertFalse(SupabasePush.receive(c, BuildConfig.FCM_SENDER_ID, p+("binding" to "old-binding")))
        assertFalse(SupabasePush.receive(c, BuildConfig.FCM_SENDER_ID, p+("route" to "https://evil.example")))
        assertEquals(0, manager.activeNotifications.size)
    }
    @Test fun pushAndPollingShareDeduplication(){
        SupabasePush.receive(c, BuildConfig.FCM_SENDER_ID, payload())
        SupabasePush.receive(c, BuildConfig.FCM_SENDER_ID, payload())
        DeviceNotifications.receive(c, "member", listOf(AppNotification(id = "push-note", userId = "member", createdAt = 2000, route = "chat/one")))
        assertEquals(1, manager.activeNotifications.size)
    }
    @Test fun delayedPushFromEarlierLoginIsRejectedEvenForSameAccount(){
        val old = payload()
        val revision = SupabasePush.binding(c)!!.revision
        DeviceNotifications.signOut(c)
        assertFalse(SupabasePush.receive(c, BuildConfig.FCM_SENDER_ID, old))
        DeviceNotifications.activate(c, "member", emptyList())
        assertTrue(SupabasePush.binding(c)!!.revision>revision)
        assertFalse(SupabasePush.receive(c, BuildConfig.FCM_SENDER_ID, old))
        assertTrue(SupabasePush.receive(c, BuildConfig.FCM_SENDER_ID, payload("new-login")))
    }
    @Test fun optOutInvalidatesBindingBeforeAnyPendingRegistrationCompletes() = runBlocking {
        val w = worker()
        val old = payload()
        w.register = {_, _, _ -> DeviceNotifications.enable(c, "member", false, emptyList())}
        assertEquals(ListenableWorker.Result.success(), w.doWork())
        assertEquals(PushPhase.OFF, SupabasePush.status(c, "member").phase)
        assertFalse(SupabasePush.receive(c, BuildConfig.FCM_SENDER_ID, old))
    }
    @Test fun backgroundRegistrationUsesCurrentIdentityAndReachesReady() = runBlocking {
        val w = worker()
        var sent:PushBinding? = null
        w.register = {b, token, generation -> sent = b
            assertTrue(token.length>30)
            assertTrue(generation>0)}
        assertEquals(ListenableWorker.Result.success(), w.doWork())
        assertEquals("member", sent?.user)
        assertEquals(PushPhase.READY, SupabasePush.status(c, "member").phase)
    }
    @Test fun obsoleteRegistrationDoesNotFetchTokenForAnotherAccount() = runBlocking {
        val w = worker()
        var called = false
        w.tokenSource = {called = true
            "a".repeat(80)}
        DeviceNotifications.signOut(c)
        account("other")
        DeviceNotifications.activate(c, "other", emptyList())
        assertEquals(ListenableWorker.Result.success(), w.doWork())
        assertFalse(called)
        assertEquals(PushPhase.CONNECTING, SupabasePush.status(c, "other").phase)
    }
    @Test fun tokenRotationDuringRegistrationRetriesBeforeReportingReady() = runBlocking {
        val w = worker()
        w.register = {_, _, _ -> SupabasePush.newToken(c, "replacement-token-"+"b".repeat(80))}
        assertEquals(ListenableWorker.Result.retry(), w.doWork())
        assertNotEquals(PushPhase.READY, SupabasePush.status(c, "member").phase)
        val next = worker()
        next.tokenSource = {"replacement-token-"+"b".repeat(80)}
        assertEquals(ListenableWorker.Result.success(), next.doWork())
        assertEquals(PushPhase.READY, SupabasePush.status(c, "member").phase)
    }
    @Test fun registrationNetworkFailureRetriesAndExplainsStatus() = runBlocking {
        val w = worker()
        w.register = {_, _, _ -> throw java.io.IOException("Disconnected")}
        assertEquals(ListenableWorker.Result.retry(), w.doWork())
        assertEquals(PushPhase.FAILED, SupabasePush.status(c, "member").phase)
    }
    @Test fun missingGooglePlayServicesIsReportedWithoutTokenRequest() = runBlocking {
        val w = worker()
        var called = false
        w.available = {false}
        w.tokenSource = {called = true
            "a".repeat(80)}
        assertEquals(ListenableWorker.Result.failure(), w.doWork())
        assertFalse(called)
        assertEquals(PushPhase.UNAVAILABLE, SupabasePush.status(c, "member").phase)
    }
    @Test fun revokedAndroidPermissionStopsPushDisplay(){val p = payload()
        shadowOf(c).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(SupabasePush.receive(c, BuildConfig.FCM_SENDER_ID, p))
        assertEquals(0, manager.activeNotifications.size)}
}
