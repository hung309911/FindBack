package com.findback.app.presentation.profile
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.findback.app.core.ui.*
import com.findback.app.domain.model.*
@Composable fun ProfileScreen(state: AppState, onNavigate: (String) -> Unit) {
    val user = state.me ?: return
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Box { ParkBackdrop(Modifier.matchParentSize())
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text(tr("Profile", "Cá nhân"), Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
                IconButton({onNavigate("settings")}) { Icon(Icons.Rounded.Settings, "Settings") } } }
        SurfaceCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Avatar(user, 64.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(user.name, style = MaterialTheme.typography.titleLarge)
                    Meta(Icons.Rounded.Star, if (user.reviewCount>0)uiText("%.1f · %d reviews".format(user.rating, user.reviewCount)) else uiText("No reviews yet"))
                    Badge(if (user.trustScore >= 80)"Trusted member" else "Community member") } }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = .2f))
            Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = .055f), shape = RoundedCornerShape(15.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(uiText("Trust Score"), style = MaterialTheme.typography.titleMedium)
                        Text(uiText("Built through safe community returns"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Box(Modifier.size(61.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(progress = {user.trustScore.coerceIn(0, 100)/100f}, modifier = Modifier.fillMaxSize(), strokeWidth = 4.dp, trackColor = MaterialTheme.colorScheme.primary.copy(alpha = .1f))
                        Text("${user.trustScore}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Stat(user.successfulReturns, "Successful\nreturns", Icons.Rounded.History, Teal, Modifier.weight(1f).fillMaxHeight())
            Stat(state.myProtectedItems.size, "Items\nprotected", Icons.Rounded.Shield, Color(0xFF288DDB), Modifier.weight(1f).fillMaxHeight())
            Stat(user.matchesResolved, "Matches\nresolved", Icons.Rounded.PeopleOutline, Lost, Modifier.weight(1f).fillMaxHeight()) }
        SectionTitle("My protected items", "View all") { onNavigate("protected") }
        if (state.myProtectedItems.isEmpty())EmptyState("Protect your belongings", "Add a QR tag to make returning items easier.", Icons.Rounded.QrCode2)
        state.myProtectedItems.take(2).forEach { item -> SurfaceCard(Modifier.fillMaxWidth().clickable { onNavigate("qr/${item.id}") }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { ImagePlaceholder(Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)), item.category)
                    Column(Modifier.weight(1f)) { Text(item.title, style = MaterialTheme.typography.titleMedium)
                        Text(item.place, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Badge("QR protected") }
                    Icon(Icons.Rounded.QrCode2, null, tint = MaterialTheme.colorScheme.primary) }
        } }
        SecondaryButton("View QR tags") { onNavigate("protected") }
        SectionTitle("Rewards & badges")
        CommunityBadges(user)
        if (state.isAdmin)ProfileRow(tr("Report administration", "Quản trị báo cáo"), Icons.Rounded.AdminPanelSettings) { onNavigate("admin") }
        ProfileRow("My reports", Icons.Rounded.Inventory2) { onNavigate("myreports") }
        ProfileRow("Saved items", Icons.Rounded.FavoriteBorder) { onNavigate("saved") }
        ProfileRow("Ownership claims", Icons.Rounded.VerifiedUser) { onNavigate("claims") }
    }
}
@Composable private fun Stat(value: Int, label: String, icon: ImageVector, tint: Color, modifier: Modifier) {
    Surface(modifier, shape = RoundedCornerShape(15.dp), color = tint.copy(alpha = .07f)) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) { Icon(icon, null, Modifier.size(21.dp), tint = tint)
            Text("$value", style = MaterialTheme.typography.titleLarge, color = tint)
            Text(uiText(label), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
@Composable fun ProfileRow(title: String, icon: ImageVector, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) { Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Text(uiText(title), Modifier.weight(1f))
            Icon(Icons.Rounded.ChevronRight, null) } }
}

@Composable internal fun CommunityBadges(user: User, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(Triple("Helpful Citizen", 1, user.successfulReturns >= 1), Triple("Trusted Finder", 3, user.successfulReturns >= 3 && user.trustScore >= 70), Triple("Community Hero", 10, user.successfulReturns >= 10), Triple("Legend", 50, user.successfulReturns >= 50)).forEachIndexed { index, (title, goal, earned) ->
            val accent = if (earned)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            val achieved = user.successfulReturns.coerceAtLeast(0).coerceAtMost(goal)
            val progress = if (earned)1f else (achieved.toFloat()/goal).let {if (title == "Trusted Finder")minOf(it, user.trustScore.coerceIn(0, 70)/70f) else it}
            val emblem = when (index) {0 -> Icons.Rounded.FavoriteBorder
                1 -> Icons.Rounded.VerifiedUser
                2 -> Icons.Rounded.AutoAwesome
                else -> Icons.Rounded.EmojiEvents}
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, if (earned)MaterialTheme.colorScheme.primary.copy(alpha = .2f) else MaterialTheme.colorScheme.outlineVariant)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    Box(Modifier.size(50.dp).background(Brush.verticalGradient(if (earned)listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary.copy(alpha = .06f)) else listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surfaceContainerLow)), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                        Icon(emblem, null, Modifier.size(26.dp), tint = accent)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(uiText(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(uiText(if (earned)"Earned" else "${user.successfulReturns.coerceAtMost(goal)} / $goal returns"+(if (title == "Trusted Finder")" · trust 70+" else "")), style = MaterialTheme.typography.bodySmall, color = accent)
                        LinearProgressIndicator(progress = {progress}, modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape), color = if (earned)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f), trackColor = MaterialTheme.colorScheme.surfaceVariant, drawStopIndicator = {})
                    }
                    Icon(if (earned)Icons.Rounded.CheckCircle else Icons.Rounded.Lock, null, Modifier.size(19.dp), tint = if (earned)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f))
                }
            }
        }
    }
}
