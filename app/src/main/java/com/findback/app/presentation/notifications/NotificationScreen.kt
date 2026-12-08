package com.findback.app.presentation.notifications

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.findback.app.core.ui.*
import com.findback.app.domain.model.*
import com.findback.app.presentation.AppViewModel

@Composable fun NotificationScreen(state: AppState, vm: AppViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val busy by vm.busy.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize()) {
        if (com.findback.app.BuildConfig.SUPABASE_ENABLED && (!com.findback.app.data.local.DeviceNotifications.enabled(context, state.currentUserId) || !com.findback.app.data.local.DeviceNotifications.permitted(context)))TextButton({onNavigate("settings")}, Modifier.fillMaxWidth()) {Icon(Icons.Rounded.NotificationsActive, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(tr("Enable phone notifications", "Bật thông báo trên điện thoại"))}
        Box(Modifier.weight(1f)) {NotificationContent(state, onBack, onNavigate, {vm.action {vm.repository.markNotificationsRead()}}, !busy)}
    }
}

@Composable fun NotificationContent(state: AppState, onBack: () -> Unit, onNavigate: (String) -> Unit, onReadAll: () -> Unit, readAllEnabled: Boolean = true) {
    val notifications = state.myNotifications
    Column(Modifier.fillMaxSize()) {
        Box {
            ParkBackdrop(Modifier.matchParentSize())
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack) {Icon(Icons.Rounded.ArrowBack, tr("Back", "Quay lại"))}
                Text(uiText("Notifications"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (notifications.any {!it.read})FilledTonalButton(onReadAll, Modifier.widthIn(max = 128.dp), enabled = readAllEnabled, shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                    Icon(Icons.Rounded.DoneAll, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(uiText("Read all"), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                }
            }
        }
        if (notifications.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
                Column(Modifier.widthIn(max = 340.dp).verticalScroll(rememberScrollState()).padding(bottom = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(88.dp).background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.surfaceVariant)), RoundedCornerShape(28.dp)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.NotificationsNone, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Text(uiText("You’re all caught up"), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    Text(uiText("Matches, claims, chat messages and QR alerts will appear here."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(notifications, key = {it.id}) { notification -> NotificationCard(notification) {onNavigate(notification.route)} }
        }
    }
}

@Composable private fun NotificationCard(notification: AppNotification, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val icon = when (notification.route.substringBefore('/')) {
        "match", "matches" -> Icons.Rounded.AutoAwesome
        "claim", "claims", "verification" -> Icons.Rounded.VerifiedUser
        "chat", "chats" -> Icons.Rounded.Forum
        "qr", "protected", "scan" -> Icons.Rounded.QrCode2
        else -> Icons.Rounded.NotificationsNone
    }
    Surface(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, if (notification.read)MaterialTheme.colorScheme.outlineVariant else primary.copy(alpha = .22f)), shadowElevation = if (notification.read)0.dp else 1.dp) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(if (notification.read)Color.Transparent else primary))
            Row(Modifier.weight(1f).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Surface(shape = RoundedCornerShape(13.dp), color = primary.copy(alpha = if (notification.read).055f else .11f)) {
                    Icon(icon, null, Modifier.padding(10.dp).size(21.dp), tint = if (notification.read)MaterialTheme.colorScheme.onSurfaceVariant else primary)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(uiText(notification.title), style = MaterialTheme.typography.titleMedium, fontWeight = if (notification.read)FontWeight.Medium else FontWeight.SemiBold)
                    Text(uiText(notification.body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(uiText(relativeTime(notification.createdAt)), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!notification.read)Badge("New")
                        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
