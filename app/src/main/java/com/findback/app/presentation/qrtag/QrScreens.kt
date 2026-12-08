package com.findback.app.presentation.qrtag
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.findback.app.core.ui.*
import com.findback.app.core.utils.MediaStore
import com.findback.app.domain.model.*
import com.findback.app.presentation.AppViewModel
@Composable fun ProtectedScreen(state: AppState, vm: AppViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    var add by remember { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("Others") }
    var place by rememberSaveable { mutableStateOf("") }
    var token by rememberSaveable { mutableStateOf("") }
    Page("My protected items", onBack, action = {IconButton({add = true}) { Icon(Icons.Rounded.Add, "Add a protected item") }}) {
        Info("QR tags contain a random FindBack token. Your phone, email and address are never encoded.", Icons.Rounded.QrCode2)
        if (state.myProtectedItems.isEmpty())EmptyState("Protect your belongings", "Add an item and attach its QR tag.", Icons.Rounded.QrCode2)
        state.myProtectedItems.forEach { item -> SurfaceCard(Modifier.fillMaxWidth().clickable { onNavigate("qr/${item.id}") }) { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(item.title, style = MaterialTheme.typography.titleMedium)
                        Text(item.place, style = MaterialTheme.typography.bodyMedium) }
                    Icon(Icons.Rounded.QrCode2, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary) } } }
        PrimaryButton("Add protected item") { add = true }
        SectionTitle("Found a tagged item?")
        Text(uiText("Scan with your phone's camera and open the FindBack link, or paste its token below."), style = MaterialTheme.typography.bodyMedium)
        Field(token, {token = it}, "QR token or findback:// link")
        SecondaryButton("Open tag") { val parsed = token.trim().substringAfterLast('/')
            if (!parsed.matches(Regex("[A-Za-z0-9_-]{1,160}")))vm.message("Enter a valid FindBack tag token.") else onNavigate("scan/$parsed") }
    }
    if (add)AlertDialog(onDismissRequest = {add = false}, title = {Text(uiText("Protect an item"))}, text = {Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) { Field(title, {title = it.take(100)}, "Item name");Field(place, {place = it.take(100)}, "Place label (optional)");LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(categories) { c -> FilterChip(category == c, {category = c}, {Text(uiText(c))}) } } }}, confirmButton = {TextButton({vm.action { val id = vm.repository.addProtected(title, category, place);add = false;title = "";place = "";vm.navigate("qr/$id") }}) { Text(uiText("Create QR tag")) }}, dismissButton = {TextButton({add = false}) { Text(uiText("Cancel")) }})
}
@Composable fun QrDetailScreen(id: String, state: AppState, vm: AppViewModel, onBack: () -> Unit, onNavigate: (String) -> Unit) {
    val item = state.myProtectedItems.find { it.id == id }
    val context = LocalContext.current
    var remove by remember { mutableStateOf(false) }
    Page("FindBack QR tag", onBack) {
        if (item == null) { EmptyState("Tag unavailable", "This tag may have been removed.")
            return@Page }
        Text(item.title, style = MaterialTheme.typography.headlineMedium)
        val bitmap = remember(item.token) { MediaStore.qr(item.token).asImageBitmap() }
        SurfaceCard(Modifier.fillMaxWidth()) { Image(bitmap, "QR code for ${item.title}", Modifier.fillMaxWidth().height(280.dp))
            Text("FindBack ID · ${item.token.take(8).uppercase()}", Modifier.align(Alignment.CenterHorizontally), style = MaterialTheme.typography.titleMedium) }
        Info("Attach this QR to your item. A signed-in finder can notify you and start a private conversation.", Icons.Rounded.QrCode2)
        PrimaryButton("Share / print QR") { runCatching { MediaStore.shareQr(context, item.token) }.onFailure { vm.message("Unable to open a sharing app.") } }
        TextButton({remove = true}) { Text(uiText("Remove protected item"), color = MaterialTheme.colorScheme.error) }
    }
    if (remove)ConfirmDialog("Remove QR tag?", "This code will stop connecting finders to you.", {remove = false}, {remove = false;vm.action { vm.repository.removeProtected(id);vm.navigate("protected") }})
}
@Composable fun ScanScreen(token: String, state: AppState, vm: AppViewModel, onBack: () -> Unit) {
    Page("You found someone’s item ❤️", onBack) {
        EmptyState("Bring it back home", "Connect privately with the owner. No phone number is shared.", Icons.Rounded.VolunteerActivism)
        PrimaryButton("Notify and contact owner") { vm.action { val chat = vm.repository.scanTag(token)
                vm.navigate("chat/$chat") } }
    }
}
