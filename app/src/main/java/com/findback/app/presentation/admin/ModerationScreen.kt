package com.findback.app.presentation.admin
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.findback.app.core.ui.*
import com.findback.app.domain.model.*
import com.findback.app.presentation.AppViewModel
import kotlinx.coroutines.CancellationException

@Composable fun ModerationScreen(state: AppState, vm: AppViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    var filter by remember {mutableStateOf("PENDING")}
    var offset by remember {mutableIntStateOf(0)}
    var page by remember(state.currentUserId) {mutableStateOf(ModerationPage())}
    var loading by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf<String?>(null)}
    var revision by remember {mutableIntStateOf(0)}
    var unban by remember {mutableStateOf<AccountRestriction?>(null)}
    var reason by remember {mutableStateOf("")}
    val busy by vm.busy.collectAsState()
    LaunchedEffect(state.currentUserId, state.isAdmin, filter, offset, revision) {
        if (!state.isAdmin)return@LaunchedEffect
        loading = true
        error = null
        try {page = vm.repository.moderation(filter, offset)}catch (e: CancellationException){throw e}catch (e: Exception){error = e.message ?: "Chưa tải được báo cáo."}finally {loading = false}
    }
    Page(tr("Report administration", "Quản trị báo cáo"), onBack) {
        if (!state.isAdmin){EmptyState(tr("Access restricted", "Không có quyền truy cập"), tr("This area is for administrators.", "Khu vực này dành cho quản trị viên."))
            return@Page}
        Text(tr("Community safety", "An toàn cộng đồng"), style = MaterialTheme.typography.headlineMedium)
        Text(tr("Review the evidence before deciding.", "Xem xét nội dung trước khi đưa ra quyết định."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("PENDING" to "Chờ duyệt", "ALL" to "Tất cả").forEach {(value, label) -> FilterChip(filter == value, {filter = value;offset = 0}, {Text(label)})}
            TextButton({revision++}, enabled = !loading){Text(tr("Refresh", "Làm mới"))}
        }
        if (loading)LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let {Info(it, Icons.Rounded.Info)
            SecondaryButton(tr("Retry", "Thử lại")){revision++}}
        if (!loading && error == null && page.reports.isEmpty())EmptyState(tr("No reports", "Chưa có báo cáo"), tr("Reports will appear here for review.", "Báo cáo mới sẽ xuất hiện ở đây để bạn xem xét."), Icons.Rounded.VerifiedUser)
        page.reports.forEach {report -> ModerationReportCard(report){onNavigate("admin/report/${report.id}")}}
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({offset = (offset-50).coerceAtLeast(0)}, enabled = offset>0 && !loading){Text(tr("Previous", "Trang trước"))}
            TextButton({offset += 50}, enabled = page.hasMore && !loading){Text(tr("Next", "Trang sau"))}
        }
        if (page.restrictions.isNotEmpty()) {
            Text(tr("Restricted accounts", "Tài khoản đang bị khóa"), style = MaterialTheme.typography.titleLarge)
            page.restrictions.forEach {account -> SurfaceCard {
                    Text(account.name, style = MaterialTheme.typography.titleMedium)
                    Text(account.reason)
                    Text(if (account.expiresAt == 0L)"Khóa đến khi quản trị viên mở lại" else "Đến "+java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(account.expiresAt)), style = MaterialTheme.typography.bodySmall)
                    TextButton({unban = account;reason = ""}, enabled = !busy){Text(tr("Unlock account", "Mở khóa tài khoản"))}
            }}
        }
    }
    unban?.let {account -> AlertDialog(onDismissRequest = {if (!busy)unban = null}, title = {Text("Mở khóa ${account.name}?")}, text = {Field(reason, {reason = it.take(1000)}, "Lý do mở khóa", multiline = true)}, confirmButton = {TextButton({vm.action{vm.repository.unrestrict(account.userId, reason.trim());unban = null;revision++}}, enabled = reason.trim().length >= 3 && !busy){Text("Xác nhận mở khóa")}}, dismissButton = {TextButton({unban = null}, enabled = !busy){Text("Hủy")}})}
}
@Composable internal fun ModerationReportCard(report: ModerationReport, onOpen: () -> Unit) {
    SurfaceCard(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween){Text(if (report.status == "PENDING")"Chờ duyệt" else if (report.status == "REJECTED")"Chưa đủ cơ sở" else "Đã xử lý", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Icon(Icons.Rounded.ChevronRight, null)}
        Text(report.targetTitle.ifBlank{"Báo cáo cộng đồng"}, style = MaterialTheme.typography.titleMedium)
        Text(report.reason, maxLines = 3)
        Text("Người gửi: ${report.authorName.ifBlank{"Thành viên"}}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable fun ModerationDetailScreen(id: String, state: AppState, vm: AppViewModel, onBack: () -> Unit) {
    var report by remember(id, state.currentUserId){mutableStateOf<ModerationReport?>(null)}
    var error by remember{mutableStateOf<String?>(null)}
    var loading by remember{mutableStateOf(true)}
    var revision by remember{mutableIntStateOf(0)}
    var note by remember(id){mutableStateOf("")}
    var decision by remember{mutableStateOf<String?>(null)}
    var days by remember{mutableIntStateOf(7)}
    val busy by vm.busy.collectAsState()
    LaunchedEffect(id, state.currentUserId, state.isAdmin, revision) {
        if (!state.isAdmin)return@LaunchedEffect
        loading = true
        error = null
        try{report = vm.repository.moderationDetail(id)}catch (e: CancellationException){throw e}catch (e: Exception){error = e.message ?: "Chưa tải được báo cáo."}finally{loading = false}
    }
    Page(tr("Review report", "Duyệt báo cáo"), onBack) {
        if (!state.isAdmin){EmptyState("Không có quyền truy cập", "Khu vực này dành cho quản trị viên.")
            return@Page}
        if (loading)LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let{Info(it)
            SecondaryButton("Thử lại"){revision++}}
        report?.let {r ->
            ModerationEvidence(r)
            if (r.status == "PENDING") {
                Field(note, {note = it.take(1000)}, "Lý do quyết định", multiline = true)
                Text("Thời hạn khóa tài khoản", style = MaterialTheme.typography.titleMedium)
                Column{listOf(7 to "7 ngày", 30 to "30 ngày", 0 to "Đến khi mở khóa").forEach{(d, label) -> FilterChip(days == d, {days = d}, {Text(label)})}}
                SecondaryButton("Chưa đủ cơ sở vi phạm", enabled = !busy && note.trim().length >= 3){decision = "DISMISS"}
                SecondaryButton("Xác nhận vi phạm", enabled = !busy && note.trim().length >= 3){decision = "CONFIRM"}
                Button(onClick = {decision = "BAN"}, modifier = Modifier.fillMaxWidth(), enabled = !busy && note.trim().length >= 3 && r.targetUserId.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)){Text("Khóa tài khoản bị báo cáo")}
            }else SurfaceCard{Text(if (r.status == "REJECTED")"Chưa đủ cơ sở vi phạm" else "Báo cáo đã được xử lý", style = MaterialTheme.typography.titleMedium)
                Text(r.adminNote)}
        }
    }
    decision?.let {value -> val r = report ?: return@let
        AlertDialog(onDismissRequest = {if (!busy)decision = null}, title = {Text(if (value == "BAN")"Khóa tài khoản ${r.targetName}?" else "Xác nhận xử lý báo cáo?")}, text = {Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)){
                if (value == "BAN")Text(if (days == 0)"Tài khoản sẽ không thể sử dụng FindBack cho đến khi được mở khóa." else "Tài khoản sẽ không thể sử dụng FindBack trong $days ngày.")
                Text(note.trim())
        }}, confirmButton = {TextButton({vm.action{vm.repository.moderate(id, value, note.trim(), days);decision = null;revision++}}, enabled = !busy){Text(if (busy)"Đang xử lý…" else "Xác nhận")}}, dismissButton = {TextButton({decision = null}, enabled = !busy){Text("Hủy")}})
    }
}
@Composable internal fun ModerationEvidence(report: ModerationReport) {
    SurfaceCard {
        Text(report.targetTitle.ifBlank{"Báo cáo cộng đồng"}, style = MaterialTheme.typography.headlineSmall)
        Text("Người gửi: ${report.authorName}")
        Text("Tài khoản bị báo cáo: ${report.targetName.ifBlank{"Không xác định"}}")
        HorizontalDivider()
        Text("Nội dung báo cáo", style = MaterialTheme.typography.titleMedium)
        Text(report.reason)
        if (report.context.isNotBlank()){Text("Nội dung bài đăng khi báo cáo", style = MaterialTheme.typography.titleMedium)
            Text(report.context)}
    }
    if (report.messages.isNotEmpty())SurfaceCard{Text("Tin nhắn kèm báo cáo", style = MaterialTheme.typography.titleMedium)
        report.messages.sortedBy{it.createdAt}.forEach{Text(it.senderName, style = MaterialTheme.typography.labelLarge)
            Text(it.text)
            HorizontalDivider()}}
}
