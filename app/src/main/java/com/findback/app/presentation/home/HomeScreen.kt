package com.findback.app.presentation.home
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.findback.app.core.ui.*
import com.findback.app.domain.model.*
import com.findback.app.domain.usecase.MockAIMatchingService
import com.findback.app.presentation.map.LocationButton

@Composable fun HomeContent(state: AppState, demo: Boolean, onNavigate: (String) -> Unit, onSave: (String) -> Unit, area: Pair<Double, Double>? = null, onArea: ((Double, Double) -> Unit)? = null, onError: (String) -> Unit = {}) {
    val matches = state.myMatches
    val me = state.me
    val foundItems = state.items.filter {it.type == ItemType.FOUND && it.status in setOf(ItemStatus.ACTIVE, ItemStatus.MATCHED)}.let {list -> if (area == null)list.sortedByDescending {it.createdAt} else list.filter {MockAIMatchingService.distanceKm(area.first, area.second, it.latitude, it.longitude) <= 10}.sortedBy {MockAIMatchingService.distanceKm(area.first, area.second, it.latitude, it.longitude)}}
    LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Box {
                ParkBackdrop(Modifier.matchParentSize())
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BrandLogo(Modifier.weight(1f))
                        IconButton({onNavigate("protected")}) {Icon(Icons.Rounded.QrCode2, tr("QR tags", "Thẻ QR"), tint = MaterialTheme.colorScheme.primary)}
                        IconButton({onNavigate("notifications")}) { BadgedBox(badge = {if (state.myNotifications.any { !it.read })Badge(containerColor = Lost)}) { Icon(Icons.Rounded.NotificationsNone, "Notifications") } }
                    }
                    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr("Hello, ${me?.name?.substringBefore(' ') ?: "friend"}", "Chào ${me?.name?.substringBefore(' ') ?: "bạn"}"), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
                        Text(tr("Help every lost item find its way home.", "Cùng giúp những món đồ thất lạc trở về."), modifier = Modifier.fillMaxWidth(.76f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            Surface(Modifier.fillMaxWidth().clickable { onNavigate("search") }, shape = RoundedCornerShape(16.dp), shadowElevation = 1.dp, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), color = MaterialTheme.colorScheme.surface) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(tr("What did you lose?", "Bạn đã làm mất gì?"), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(Icons.Rounded.ArrowForward, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        item {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ReportTile(tr("Report Lost", "Báo mất đồ"), tr("Let the community help you find it", "Để cộng đồng giúp bạn tìm lại"), Icons.Rounded.Backpack, Lost, Modifier.weight(1f).fillMaxHeight()) { onNavigate("create/LOST") }
                ReportTile(tr("Report Found", "Báo nhặt đồ"), tr("Help return items to their owners", "Giúp đồ vật về với chủ nhân"), Icons.Rounded.Inventory2, Teal, Modifier.weight(1f).fillMaxHeight()) { onNavigate("create/FOUND") }
            }
        }
        item { SectionTitle(tr("Possible matches", "Gợi ý ghép đồ"), tr("View all", "Xem tất cả")) { onNavigate("matches") } }
        if (matches.isEmpty())item { EmptyState(tr("No matches yet", "Chưa có kết quả"), tr("Publish a report and we’ll look for similar items.", "Đăng tin để tìm những món đồ tương tự."), Icons.Rounded.AutoAwesome) }
        else items(matches.take(1), key = {it.id}) { match ->
            val item = state.items.find { it.id == if (state.items.find { i -> i.id == match.foundId }?.ownerId == state.currentUserId)match.lostId else match.foundId }
            if (item != null)MatchCard(match, item) { onNavigate("match/${match.id}") }
        }
        item { SectionTitle(if (area == null)tr("Recently found items", "Đồ mới nhặt được") else tr("Nearby found items", "Đồ nhặt được gần bạn"), tr("View all", "Xem tất cả")) { onNavigate("search") } }
        if (onArea != null)item {LocationButton(onArea, onError)
            if (area != null)Text(tr("Reports within 10 km of your selected location", "Bài đăng trong phạm vi 10 km quanh vị trí đã chọn"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)}
        if (foundItems.isEmpty())item {EmptyState(tr("No found reports here yet", "Chưa có bài báo nhặt đồ"), tr("Explore the map or publish a report to get started.", "Bạn có thể xem bản đồ hoặc đăng bài để bắt đầu."), Icons.Rounded.Inventory2)}
        else item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(foundItems, key = {it.id}) { item ->
                    ItemCard(item, item.id in state.savedIds, {onSave(item.id)}, {onNavigate("item/${item.id}")}, Modifier.width(164.dp), area)
                }
            }
        }
    }
}
@Composable private fun ReportTile(title: String, body: String, icon: ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(modifier.clickable(onClick = onClick), color = color.copy(alpha = .065f), shape = RoundedCornerShape(17.dp)) {
        Column(Modifier.heightIn(min = 128.dp).padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, Modifier.background(color.copy(alpha = .07f), RoundedCornerShape(12.dp)).padding(7.dp).size(25.dp), tint = color)
                Spacer(Modifier.weight(1f))
                Icon(Icons.Rounded.ArrowForward, null, Modifier.size(20.dp), tint = color) }
            Text(uiText(title), style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
