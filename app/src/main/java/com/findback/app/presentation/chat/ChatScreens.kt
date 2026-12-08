package com.findback.app.presentation.chat
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.findback.app.core.ui.*
import com.findback.app.domain.model.*
import com.findback.app.presentation.AppViewModel
import com.findback.app.presentation.itemdetail.SafetyDialog
import com.findback.app.presentation.map.LocationButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
@Composable fun ChatListScreen(state: AppState, onNavigate: (String) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Box { ParkBackdrop(Modifier.matchParentSize())
                Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { SectionTitle(tr("Chats", "Trò chuyện"))
                    Text(tr("A safe place to reconnect", "Kết nối an toàn để tìm lại đồ"), color = MaterialTheme.colorScheme.onSurfaceVariant) } } }
        item { SecondaryButton("View ownership claims") { onNavigate("claims") } }
        if (state.myChats.isEmpty())item { EmptyState("No conversations yet", "Start from a report or ownership claim.", Icons.Rounded.Forum) }
        items(state.myChats, key = {it.id}) { chat ->
            val other = state.users.find { it.id in chat.participantIds && it.id != state.currentUserId }
            SurfaceCard(Modifier.fillMaxWidth().clickable { onNavigate("chat/${chat.id}") }) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Avatar(other)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(other?.name ?: uiText("Community member"), style = MaterialTheme.typography.titleMedium)
                        val emptyMessage = uiText("Say hello to arrange a safe return")
                        Text(chat.lastMessage.ifBlank { emptyMessage }, maxLines = 2, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(uiText(relativeTime(chat.updatedAt)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    val unread = chat.unreadCounts[state.currentUserId]?:0
                    if (unread>0)Badge("${unread.coerceAtMost(99)}")
                    Icon(Icons.Rounded.ChevronRight, null) }
            }
        }
    }
}
@Composable fun ChatDetailScreen(id: String, state: AppState, vm: AppViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val chat = state.myChats.find { it.id == id }
    val relatedItem = state.items.find {it.id == chat?.itemId}
    val other = state.users.find { it.id in chat?.participantIds.orEmpty() && it.id != state.currentUserId }
    var text by rememberSaveable(id) { mutableStateOf("") }
    var attach by remember { mutableStateOf(false) }
    var safe by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf(false) }
    var block by remember { mutableStateOf(false) }
    val messages = state.messages.filter { it.chatId == id }.sortedBy { it.createdAt }
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val busy by vm.busy.collectAsState()
    LaunchedEffect(messages.size) { if (messages.isNotEmpty())listState.animateScrollToItem(messages.size-1) }
    LaunchedEffect(id, state.currentUserId, chat?.unreadCounts?.get(state.currentUserId)) {if ((chat?.unreadCounts?.get(state.currentUserId)?:0)>0)withContext(Dispatchers.IO){runCatching {vm.repository.markChatRead(id)}}}
    if (chat == null) { Page("Chat", onBack) { EmptyState("Conversation unavailable", "Only the chat participants can access messages.") }
        return }
    if (safe) {
        val area by vm.area.collectAsState()
        BackHandler {safe = false}
        MeetingPlaceScreen(relatedItem?.latitude?:area?.first, relatedItem?.longitude?:area?.second, {safe = false}, {body -> vm.action {vm.repository.sendMessage(id, body, MessageKind.SAFE_POINT)}}, vm::message)
        return
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = .035f)).padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.Rounded.ArrowBack, "Back") }
            Avatar(other, 40.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) { Text(other?.name ?: uiText("Community member"), style = MaterialTheme.typography.titleMedium)
                Text(uiText("Secure return conversation"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            IconButton({report = true}) { Icon(Icons.Rounded.Flag, "Report conversation") }
            IconButton({block = true}) { Icon(Icons.Rounded.Block, "Block member") }
        }
        Surface(Modifier.fillMaxWidth().then(if (relatedItem != null)Modifier.clickable { onNavigate("item/${chat.itemId}") } else Modifier), color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Inventory2, null)
                Text(state.items.find { it.id == chat.itemId }?.title ?: uiText("Protected item"), Modifier.weight(1f))
                if (relatedItem != null)Icon(Icons.Rounded.ChevronRight, null) }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (messages.isEmpty())item { EmptyState("Start a conversation", "Keep your private ownership evidence in the claim form.", Icons.Rounded.Forum) }
            items(messages, key = {it.id}) { message -> ChatBubble(message, message.senderId == state.currentUserId, onNavigate) }
        }
        if (state.isBlocked(other?.id.orEmpty()))Info("This conversation is blocked. Unblock this member in Settings to continue.", Icons.Rounded.Block)
        else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton({safe = true}) { Icon(Icons.Rounded.VerifiedUser, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(uiText("Safe return point")) }
                val relatedClaim = state.myClaims.find {it.itemId == chat.itemId && other?.id in it.participantIds}
                if (relatedClaim != null)TextButton({onNavigate("verification/${relatedClaim.id}")}) {Text(tr("Claim / return", "Xác minh / trả đồ"))}
                else if (relatedItem?.type == ItemType.FOUND && relatedItem.ownerId != state.currentUserId && relatedItem.status in setOf(ItemStatus.ACTIVE, ItemStatus.MATCHED))TextButton({onNavigate("claim/${chat.itemId}")}) {Text(tr("Start claim", "Yêu cầu nhận đồ"))}
            }
            Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton({attach = true}) { Icon(Icons.Rounded.AddCircleOutline, "Attach image or location") }
                OutlinedTextField(text, {text = it.take(2000)}, Modifier.weight(1f), placeholder = {Text(uiText("Write a message…"))}, shape = RoundedCornerShape(24.dp), maxLines = 4)
                FilledIconButton({val body = text;vm.action { vm.repository.sendMessage(id, body);text = "" }}, enabled = text.isNotBlank() && !busy) { Icon(Icons.Rounded.Send, "Send message") }
            }
        }
    }
    if (attach)AlertDialog(onDismissRequest = {attach = false}, title = {Text(uiText("Share in chat"))}, text = {Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ImagePicker(emptyList(), {images -> images.firstOrNull()?.let { uri -> vm.action { vm.repository.sendMessage(id, uri, MessageKind.IMAGE) };attach = false }}, vm::message, max = 1)
            LocationButton({lat, lon -> vm.action { vm.repository.sendMessage(id, "${"%.3f".format(java.util.Locale.US,lat)},${"%.3f".format(java.util.Locale.US,lon)}", MessageKind.LOCATION) };attach = false}, vm::message)
            if (relatedItem != null)SecondaryButton("Share this item") { vm.action { vm.repository.sendMessage(id, chat.itemId, MessageKind.ITEM) };attach = false }
    }}, confirmButton = {TextButton({attach = false}) { Text(uiText("Close")) }})
    if (report)SafetyDialog({report = false}) { vm.action { vm.repository.reportChat(id, it)
            vm.message("Report recorded.") }
        report = false }
    if (block && other != null)ConfirmDialog("Block ${other.name}?", "You will no longer be able to exchange messages.", {block = false}, {vm.action { vm.repository.blockUser(other.id, true) };block = false})
}
@Composable fun ChatBubble(message: Message, mine: Boolean, onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine)Alignment.End else Alignment.Start) {
        Surface(color = if (mine)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant, contentColor = if (mine)MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface, shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = if (mine)4.dp else 18.dp, bottomStart = if (mine)18.dp else 4.dp), shadowElevation = 0.dp, modifier = Modifier.widthIn(max = 300.dp)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when (message.kind) {
                    MessageKind.IMAGE -> ItemImage(message.text, Modifier.size(220.dp).clip(RoundedCornerShape(12.dp)), "Shared chat photo")
                    MessageKind.ITEM -> TextButton({onNavigate("item/${message.text}")}, colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)) { Icon(Icons.Rounded.Inventory2, null)
                        Spacer(Modifier.width(8.dp))
                        Text(uiText("View shared item")) }
                    MessageKind.LOCATION -> TextButton({runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${message.text}?q=${message.text}"))) }}, colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)) { Icon(Icons.Rounded.LocationOn, null)
                        Text(uiText("Open shared area")) }
                    else -> { if (message.kind == MessageKind.SAFE_POINT)Meta(Icons.Rounded.VerifiedUser, "Safe return suggestion")
                        Text(message.text) }
                }
                Text(uiText(relativeTime(message.createdAt)), style = MaterialTheme.typography.labelSmall, color = LocalContentColor.current.copy(alpha = .75f))
            }
        }
    }
}
