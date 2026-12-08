package com.findback.app.presentation.settings
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.findback.app.BuildConfig
import com.findback.app.core.ui.*
import com.findback.app.domain.model.*
import com.findback.app.presentation.AppViewModel
import com.findback.app.presentation.profile.ProfileRow
import com.findback.app.data.local.DeviceNotifications
import com.findback.app.data.remote.SupabasePush
import com.findback.app.data.remote.PushPhase
@Composable fun SettingsScreen(state: AppState, vm: AppViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val settings by vm.settings.collectAsState()
    val context = LocalContext.current
    var edit by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(state.me?.name.orEmpty()) }
    var avatar by remember { mutableStateOf(state.me?.avatarUrl.orEmpty()) }
    var delete by remember { mutableStateOf(false) }
    var logout by remember { mutableStateOf(false) }
    var notificationEnabled by remember(state.currentUserId) { mutableStateOf(if (BuildConfig.SUPABASE_ENABLED)com.findback.app.data.local.DeviceNotifications.enabled(context, state.currentUserId) else settings.notifications) }
    val notificationRevision by DeviceNotifications.changes.collectAsState()
    var resumed by remember {mutableIntStateOf(0)}
    val latestState by rememberUpdatedState(state)
    LaunchedEffect(notificationRevision, resumed, state.currentUserId) {
        if (BuildConfig.SUPABASE_ENABLED)notificationEnabled = DeviceNotifications.enabled(context, state.currentUserId) && DeviceNotifications.permitted(context)
    }
    fun setNotifications(value: Boolean) {
        if (BuildConfig.SUPABASE_ENABLED)state.currentUserId?.let {com.findback.app.data.local.DeviceNotifications.enable(context, it, value, state.myNotifications)}
        notificationEnabled = if (BuildConfig.SUPABASE_ENABLED)com.findback.app.data.local.DeviceNotifications.enabled(context, state.currentUserId) else value
        vm.updateSettings(settings.copy(notifications = notificationEnabled))
        if (value && !notificationEnabled)vm.message("Bạn cần bật thông báo cho FindBack trong cài đặt điện thoại.")
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycle, state.currentUserId) {
        val observer = androidx.lifecycle.LifecycleEventObserver {_, event -> if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && BuildConfig.SUPABASE_ENABLED){latestState.currentUserId?.let{DeviceNotifications.activate(context, it, latestState.myNotifications)}
                resumed++}}
        lifecycle.lifecycle.addObserver(observer)
        onDispose {lifecycle.lifecycle.removeObserver(observer)}
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {granted -> setNotifications(granted)
        if (!granted)vm.message("Thông báo đang tắt. Bạn có thể bật trong cài đặt điện thoại.")}
    Page(tr("Settings", "Cài đặt"), onBack) {
        ProfileRow("Edit profile", Icons.Rounded.Edit) { name = state.me?.name.orEmpty()
            avatar = state.me?.avatarUrl.orEmpty()
            edit = true }
        if (state.me?.isVerified == false && !BuildConfig.SUPABASE_ENABLED)ProfileRow("Verify email", Icons.Rounded.MarkEmailRead) { vm.action { vm.repository.verifyEmail()
                vm.message("Verification email sent. After verifying, the next online action refreshes your email status.") } }
        SettingToggle(tr("Dark mode", "Giao diện tối"), "Light is the default", settings.dark) { vm.updateSettings(settings.copy(dark = it)) }
        SettingToggle(tr("Notifications", "Thông báo"), tr("Messages, claims and report decisions on your phone.", "Nhận tin nhắn, yêu cầu nhận đồ và kết quả báo cáo trên điện thoại."), notificationEnabled) { enabled ->
            if (enabled && Build.VERSION.SDK_INT >= 33)permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else setNotifications(enabled)
        }
        if (BuildConfig.SUPABASE_ENABLED && !com.findback.app.data.local.DeviceNotifications.permitted(context))TextButton({runCatching {context.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName))}}) {Text(tr("Open Android notification settings", "Mở cài đặt thông báo Android"))}
        if (BuildConfig.SUPABASE_ENABLED)PhoneNotificationControls(state, vm, notificationRevision+resumed)
        if (!BuildConfig.SUPABASE_ENABLED)SettingToggle("Diagnostics & analytics", "Optional crash reports and usage events", settings.analytics) { enabled ->
            vm.updateSettings(settings.copy(analytics = enabled))
        }
        Text(tr("Language", "Ngôn ngữ"), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { FilterChip(settings.language == "en", {vm.updateSettings(settings.copy(language = "en"))}, {Text(uiText("English"))})
            FilterChip(settings.language == "vi", {vm.updateSettings(settings.copy(language = "vi"))}, {Text(uiText("Tiếng Việt"))}) }
        ProfileRow("Location & app permissions", Icons.Rounded.LocationOn) { runCatching { context.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) } }
        SectionTitle("Blocked users")
        val blocked = state.blocked[state.currentUserId].orEmpty()
        if (blocked.isEmpty())Text(uiText("No blocked members"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        blocked.forEach { id -> Row(verticalAlignment = Alignment.CenterVertically) { Text(state.users.find { it.id == id }?.name ?: "Blocked member", Modifier.weight(1f))
                TextButton({vm.action { vm.repository.blockUser(id, false) }}) { Text(uiText("Unblock")) } } }
        ProfileRow("How to use FindBack", Icons.Rounded.HelpOutline) { onNavigate("legal/help") }
        ProfileRow("Privacy Policy", Icons.Rounded.PrivacyTip) { onNavigate("legal/privacy") }
        ProfileRow("Terms of Service", Icons.Rounded.Description) { onNavigate("legal/terms") }
        SecondaryButton(tr("Log out", "Đăng xuất")) { logout = true }
        TextButton({delete = true}) { Text(tr("Delete account", "Xóa tài khoản"), color = MaterialTheme.colorScheme.error) }
        Text("FindBack ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (edit)AlertDialog(onDismissRequest = {edit = false}, title = {Text(uiText("Edit profile"))}, text = {Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) { Field(name, {name = it.take(80)}, "Name");ImagePicker(if (avatar.isBlank())emptyList() else listOf(avatar), {avatar = it.firstOrNull().orEmpty()}, vm::message, max = 1) }}, confirmButton = {TextButton({vm.action { vm.repository.updateProfile(name, avatar);edit = false }}) { Text(uiText("Save")) }}, dismissButton = {TextButton({edit = false}) { Text(uiText("Cancel")) }})
    if (logout)ConfirmDialog("Log out?", "Your reports will remain available when you sign in again.", {logout = false}, {logout = false;vm.action { vm.repository.logout() }}, "Log out")
    if (delete)ConfirmDialog("Delete your account?", "This removes your account, reports, tags and related private conversations. It cannot be undone. Cloud accounts require a recent sign-in.", {delete = false}, {delete = false;vm.action { vm.repository.deleteAccount() }}, "Delete account")
}
@Composable internal fun PhoneNotificationControls(state: AppState, vm: AppViewModel, revision: Long = 0) {
    val context = LocalContext.current
    val status = remember(revision, state.currentUserId){DeviceNotifications.status(context, state.currentUserId)}
    val push = remember(revision, state.currentUserId){SupabasePush.status(context, state.currentUserId)}
    SurfaceCard(Modifier.fillMaxWidth()) {
        Text(tr("Phone notifications", "Thông báo trên điện thoại"), style = MaterialTheme.typography.titleMedium)
        Text(if (!status.permitted)tr("Android notifications are blocked.", "Android đang chặn thông báo FindBack.")else if (status.enabled)tr("Enabled for this account.", "Đã bật cho tài khoản này.")else tr("Enable notifications using the switch above.", "Bật công tắc Thông báo ở phía trên."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (status.enabled && BuildConfig.FCM_ENABLED)Text(when (push.phase){
            PushPhase.READY -> tr("Push notifications connected.", "Đã kết nối thông báo đẩy.")
            PushPhase.UNAVAILABLE -> tr("Google Play services must be available to receive push notifications.", "Thiết bị cần Google Play services hoạt động để nhận thông báo đẩy.")
            PushPhase.FAILED -> tr("Could not connect push notifications. Check your connection and retry.", "Chưa kết nối được thông báo đẩy. Kiểm tra mạng rồi thử lại.")
            else -> tr("Connecting push notifications…", "Đang kết nối thông báo đẩy…")
        }, color = if (push.phase in listOf(PushPhase.FAILED, PushPhase.UNAVAILABLE))MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        if (push.lastReceivedAt>0)Text(tr("Last push received: ", "Nhận thông báo đẩy gần nhất: ")+java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(push.lastReceivedAt)), style = MaterialTheme.typography.bodySmall)
        if (status.permitted && !status.sound)Text(tr("This notification channel is silent.", "Âm thanh của FindBack đang tắt. Mở Âm thanh và biểu ngữ để điều chỉnh."), color = MaterialTheme.colorScheme.error)
        if (status.systemSilenced)Text(tr("Your phone is silent or Do Not Disturb is enabled.", "Điện thoại đang tắt âm thanh hoặc bật Không làm phiền."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (status.permitted && !status.headsUp)Text(tr("Heads-up alerts are disabled for this channel.", "Biểu ngữ nổi đang tắt cho kênh thông báo này."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (status.backgroundRestricted || status.powerSave)Text(tr("Battery settings may delay background notifications.", "Cài đặt pin đang hạn chế đồng bộ nền; thông báo có thể đến chậm."), color = MaterialTheme.colorScheme.error)
        if (status.lastSync>0)Text(tr("Last updated: ", "Đồng bộ gần nhất: ")+java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(status.lastSync)), style = MaterialTheme.typography.bodySmall)
        if (status.syncFailed)Text(tr("Could not sync. Check your connection and retry.", "Chưa đồng bộ được. Kiểm tra mạng rồi bấm Đồng bộ ngay."), color = MaterialTheme.colorScheme.error)
        SecondaryButton(tr("Check notification", "Kiểm tra thông báo"), enabled = status.enabled && status.permitted) {state.currentUserId?.let{uid -> if (DeviceNotifications.test(context, uid))vm.message("Đã gửi thông báo kiểm tra. Kéo thanh thông báo xuống để kiểm tra âm thanh và cách hiển thị.")else vm.message("Chưa gửi được thông báo. Kiểm tra quyền thông báo Android.")}}
        if (status.enabled && BuildConfig.FCM_ENABLED){
            if (push.phase == PushPhase.READY)TextButton({vm.action{SupabasePush.requestTest(context);vm.message("Đã yêu cầu gửi thông báo đẩy. Về màn hình chính điện thoại để kiểm tra trong giây lát.")}}){Text(tr("Test push notification", "Thử thông báo đẩy"))}
            else TextButton({SupabasePush.retry(context)}){Text(tr("Reconnect push notifications", "Kết nối lại thông báo đẩy"))}
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({state.currentUserId?.let{DeviceNotifications.syncNow(context, it);vm.message("Đang kiểm tra thông báo mới.")}}, enabled = status.enabled && status.permitted){Text(tr("Sync now", "Đồng bộ ngay"))}
            TextButton({runCatching{context.startActivity(Intent(AndroidSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName).putExtra(AndroidSettings.EXTRA_CHANNEL_ID, DeviceNotifications.CHANNEL))}}){Text(tr("Sound & banner", "Âm thanh và biểu ngữ"))}
        }
        if (status.backgroundRestricted || status.powerSave)TextButton({runCatching{context.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))}}){Text(tr("Open battery settings", "Mở cài đặt pin và chạy nền"))}
    }
}

@Composable fun NotificationPermissionSetup(state: AppState, vm: AppViewModel) {
    if (!BuildConfig.SUPABASE_ENABLED || vm.repository.isDemo)return
    val context = LocalContext.current
    val latest by rememberUpdatedState(state)
    var pendingUser by remember {mutableStateOf<String?>(null)}
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted ->
        val uid = pendingUser
        pendingUser = null
        if (uid != null && latest.currentUserId == uid && com.findback.app.data.remote.SupabaseTransport.currentUserId == uid){DeviceNotifications.enable(context, uid, granted, latest.myNotifications)
            vm.updateSettings(vm.settings.value.copy(notifications = granted))}
    }
    LaunchedEffect(state.currentUserId) {
        val uid = state.currentUserId ?: return@LaunchedEffect
        DeviceNotifications.activate(context, uid, state.myNotifications)
        if (Build.VERSION.SDK_INT >= 33 && DeviceNotifications.requested(context, uid) && !DeviceNotifications.permissionRequested(context, uid) && androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED){DeviceNotifications.markPermissionRequested(context, uid)
            pendingUser = uid
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)}
    }
}
@Composable private fun SettingToggle(title: String, body: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Column(Modifier.weight(1f)) { Text(uiText(title), style = MaterialTheme.typography.titleMedium)
            Text(uiText(body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Switch(value, onChange) }
}
@Composable fun LegalScreen(kind: String, onBack: () -> Unit) {
    val title = when (kind) { "privacy" -> tr("Privacy Policy", "Quyền riêng tư")
        "terms" -> tr("Community guidelines", "Quy tắc cộng đồng")
        else -> tr("How to use FindBack", "Hướng dẫn sử dụng") }
    val sections = when (kind) {
        "privacy" -> listOf(
        tr("Information you provide", "Thông tin bạn cung cấp") to tr("FindBack stores your account name and email, reports, selected photos, ownership evidence, conversations and QR tags. Public reports display an approximate area. Exact report coordinates and hidden details are restricted to the reporter.", "FindBack lưu tên và email tài khoản, bài đăng, ảnh bạn chọn, bằng chứng sở hữu, trò chuyện và thẻ QR. Bài đăng công khai hiển thị khu vực gần đúng. Tọa độ đầy đủ và chi tiết bí mật chỉ dành cho người đăng."),
        tr("Visibility", "Ai có thể xem") to tr("Signed-in members can see public reports and public profile fields. Ownership evidence is limited to the claimant and finder; messages are limited to conversation participants. Your email and phone are not part of your public profile.", "Thành viên đã đăng nhập có thể xem bài đăng và thông tin hồ sơ công khai. Bằng chứng sở hữu chỉ dành cho người yêu cầu và người nhặt được; tin nhắn chỉ dành cho người tham gia trò chuyện. Email và số điện thoại không có trong hồ sơ công khai."),
        tr("Photo analysis", "Phân tích ảnh") to tr("Photo suggestions send the selected photo to Google Gemini after your consent. Photo matching uses public report photos only when both reporters allow it. Private evidence and chat images are excluded. Suggestions can be wrong and do not prove ownership.", "Ảnh được gửi đến Google Gemini để gợi ý thông tin khi bạn đồng ý. Ghép đồ bằng ảnh chỉ sử dụng ảnh bài đăng khi cả hai người đăng cho phép. Ảnh bằng chứng riêng tư và ảnh trong trò chuyện không được dùng để ghép đồ. Gợi ý có thể sai và không chứng minh quyền sở hữu."),
        tr("Your controls", "Quyền kiểm soát của bạn") to tr("Location is requested when you press the location button. You can select a place manually, close a report, remove a QR tag, block a member or delete your account in Settings. Notifications can be read inside FindBack.", "App yêu cầu vị trí khi bạn bấm nút định vị. Bạn có thể chọn địa điểm thủ công, đóng bài đăng, xóa thẻ QR, chặn thành viên hoặc xóa tài khoản trong Cài đặt. Bạn có thể đọc thông báo trong FindBack."),
        tr("Safety reports", "Báo cáo vi phạm") to tr("When you report a conversation, administrators can review up to 20 recent text messages attached to that report. A report about a post includes its public description. Private ownership proof is not included in moderation reports.", "Khi bạn báo cáo cuộc trò chuyện, quản trị viên có thể xem tối đa 20 tin nhắn văn bản gần nhất được đính kèm báo cáo. Báo cáo bài đăng kèm mô tả công khai. Bằng chứng sở hữu bí mật không được đính kèm báo cáo quản trị."),
        tr("Data storage", "Lưu trữ dữ liệu") to tr("Account and report data are stored on Supabase in Tokyo, Japan. A local cache supports browsing previously loaded information. Session tokens on your phone are encrypted using Android Keystore and removed when you sign out.", "Dữ liệu tài khoản và bài đăng được lưu trên Supabase tại Tokyo, Nhật Bản. Bộ nhớ trên điện thoại giúp xem lại thông tin đã tải. Phiên đăng nhập trên điện thoại được mã hóa bằng Android Keystore và xóa khi bạn đăng xuất.")
        )
        "terms" -> listOf(
        tr("Honest reports", "Đăng tin trung thực") to tr("Post items you have lost or found. Use your own photos and descriptions. Do not publish passwords, identity documents or sensitive personal information.", "Đăng đồ bạn bị mất hoặc nhặt được. Sử dụng ảnh và mô tả của bạn. Không công khai mật khẩu, giấy tờ tùy thân hoặc thông tin cá nhân nhạy cảm."),
        tr("Ownership checks", "Xác minh chủ sở hữu") to tr("A similarity score is a suggestion. The finder reviews distinctive details and evidence before approving a claim. Only confirm a return after the physical handover.", "Điểm tương đồng chỉ là gợi ý. Người nhặt được cần đối chiếu đặc điểm riêng và bằng chứng trước khi đồng ý trả đồ. Chỉ xác nhận hoàn trả sau khi đã giao nhận đồ thật."),
        tr("Meeting and rewards", "Gặp mặt và tiền thưởng") to tr("Agree on a staffed public meeting place. Do not send deposits or login codes. Rewards are arranged directly between members; FindBack does not process payments.", "Thống nhất gặp ở nơi công cộng có nhân viên. Không gửi tiền đặt cọc hoặc mã đăng nhập. Tiền thưởng do các thành viên tự thỏa thuận; FindBack không xử lý thanh toán."),
        tr("Respect other members", "Tôn trọng thành viên") to tr("Do not make fraudulent claims, send spam, threaten or harass people. You can block a member in a conversation and manage blocked members in Settings.", "Không nhận vơ đồ, gửi tin rác, đe dọa hoặc quấy rối. Bạn có thể chặn thành viên trong cuộc trò chuyện và quản lý danh sách chặn tại Cài đặt.")
        )
        else -> listOf(
        tr("Post a report", "Đăng bài tìm đồ") to tr("Choose Report Lost or Report Found on Home. Add clear photos, a category, identifying details, a date and the place where the item was lost or found. Review all details before publishing.", "Chọn Báo mất đồ hoặc Báo nhặt đồ ở Trang chủ. Thêm ảnh rõ nét, danh mục, đặc điểm, thời gian và địa điểm mất hoặc nhặt được. Kiểm tra thông tin trước khi đăng."),
        tr("Choose a location", "Chọn địa điểm") to tr("Use current location selects where your phone is now. If the item was lost elsewhere, search for that place or tap the map to select it.", "Dùng vị trí hiện tại chọn nơi điện thoại của bạn đang ở. Nếu mất đồ tại nơi khác, hãy tìm địa điểm đó hoặc chạm trên bản đồ để chọn."),
        tr("Find similar items", "Tìm đồ tương tự") to tr("Search by item name, category or place, or explore the map. Matching suggestions compare report details and optional photos. Add distinctive details to make a claim easier to review.", "Tìm theo tên đồ, danh mục hoặc địa điểm; bạn cũng có thể xem bản đồ. Gợi ý ghép đồ đối chiếu thông tin bài đăng và ảnh khi được cho phép. Thêm đặc điểm riêng để người nhặt được dễ xác minh."),
        tr("Arrange a return", "Nhận lại đồ") to tr("Open a found report and choose This might be mine. Submit private evidence, wait for the finder to review it and agree on a meeting in chat. Both participants confirm after the handover.", "Mở bài báo nhặt đồ và chọn Đây có thể là đồ của tôi. Gửi bằng chứng riêng tư, đợi người nhặt được đối chiếu và thống nhất gặp qua trò chuyện. Hai bên xác nhận sau khi giao nhận."),
        tr("Protect items with QR", "Gắn QR cho đồ vật") to tr("Add an item in QR tags and share or print its code. A finder can scan with their phone camera and open FindBack, or paste the code into QR tags to contact you.", "Thêm đồ vật trong Thẻ QR rồi chia sẻ hoặc in mã. Người nhặt được quét bằng camera điện thoại và mở FindBack, hoặc dán mã vào Thẻ QR để liên hệ với bạn.")
        )
    }
    Page(title, onBack) { sections.forEach {(heading, body) -> SurfaceCard(Modifier.fillMaxWidth()) {Text(uiText(heading), style = MaterialTheme.typography.titleMedium)
                Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant)}} }
}
