package com.findback.app.presentation.itemdetail
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.findback.app.core.ui.*
import com.findback.app.domain.model.*
import com.findback.app.presentation.AppViewModel
@Composable fun ItemDetailScreen(id: String, state: AppState, vm: AppViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val item = state.items.find { it.id == id }
    var report by remember { mutableStateOf(false) }
    var close by remember { mutableStateOf(false) }
    var privateDetail by remember { mutableStateOf("") }
    LaunchedEffect(id, state.currentUserId) { privateDetail = runCatching { vm.repository.privateDetails(id) }.getOrDefault("") }
    Page("Item details", onBack, action = {IconButton({vm.action { vm.repository.toggleFavorite(id) }}) { Icon(if (id in state.savedIds)Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Save item") }}) {
        if (item == null) { EmptyState("Item unavailable", "This report may have been removed.")
            return@Page }
        if (item.images.isNotEmpty())LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(item.images) { photo -> ItemImage(photo, Modifier.width(320.dp).height(245.dp).clip(RoundedCornerShape(24.dp)), item.title) } } else ImagePlaceholder(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(24.dp)), item.category)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Badge(item.type.name, if (item.type == ItemType.LOST)Lost else Teal)
            Badge(item.status.name) }
        Text(item.title, style = MaterialTheme.typography.headlineLarge)
        Meta(Icons.Rounded.LocationOn, item.locationName+" · approximate area")
        Meta(Icons.Rounded.Schedule, formatDate(item.lostOrFoundDate))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Badge(item.category)
            if (item.color.isNotBlank())Badge(item.color)
            if (item.brand.isNotBlank())Badge(item.brand) }
        Text(item.description)
        if (item.reward.isNotBlank())Info("Reward note: ${item.reward}. Arrange any reward directly; FindBack does not process payments.", Icons.Rounded.Redeem)
        SurfaceCard { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { val user = state.users.find { it.id == item.ownerId }
                Avatar(user)
                Column(Modifier.weight(1f)) { Text(user?.name ?: uiText("Community member"), style = MaterialTheme.typography.titleMedium)
                    Text(uiText("Trust score ${user?.trustScore ?: 0}"), color = MaterialTheme.colorScheme.primary) } } }
        if (item.ownerId == state.currentUserId) {
            if (privateDetail.isNotBlank())Info("Your private detail: $privateDetail", Icons.Rounded.Lock)
            PrimaryButton("Review claims") { onNavigate("claims") }
            if (item.status in setOf(ItemStatus.ACTIVE, ItemStatus.MATCHED))SecondaryButton("Close report") { close = true }
        } else {
            if (item.type == ItemType.FOUND && item.status in setOf(ItemStatus.ACTIVE, ItemStatus.MATCHED))PrimaryButton("This might be mine") { onNavigate("claim/$id") }
            SecondaryButton("Contact reporter") { vm.action { val chat = vm.repository.openChat(id, item.ownerId)
                    vm.navigate("chat/$chat") } }
            TextButton({report = true}) { Icon(Icons.Rounded.Flag, null)
                Spacer(Modifier.width(8.dp))
                Text(uiText("Report a concern")) }
        }
        Info("Meet in a staffed public place. Never send a deposit or share a verification code to recover an item.")
    }
    if (report)SafetyDialog({report = false}) { reason -> vm.action { vm.repository.report(id, reason)
            vm.message("Report recorded. Thank you for helping keep the community safe.") }
        report = false }
    if (close)ConfirmDialog("Close this report?", "It will stop appearing in matches. Pending claims will be declined.", {close = false}, {close = false;vm.action { vm.repository.closeItem(id) }})
}
@Composable fun SafetyDialog(onDismiss: () -> Unit, onReport: (String) -> Unit) {
    var reason by remember { mutableStateOf("Spam") }
    var detail by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = {Text(uiText("Report a concern"))}, text = {Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Spam", "Fraud", "Fake item or claim", "Harassment", "Other").forEach { s -> Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(reason == s, {reason = s});Text(uiText(s)) } };Field(detail, {detail = it.take(800)}, "Details (optional)", multiline = true) }}, confirmButton = {TextButton({onReport(reason+": "+detail)}) { Text(uiText("Submit report")) }}, dismissButton = {TextButton(onDismiss) { Text(uiText("Cancel")) }})
}
