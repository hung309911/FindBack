package com.findback.app.core.ui
import android.graphics.BitmapFactory
import android.graphics.Rect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import com.findback.app.R
import com.findback.app.domain.model.*
import com.findback.app.domain.usecase.MockAIMatchingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

@Composable fun BrandLogo(modifier: Modifier = Modifier, large: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(if (large)46.dp else 34.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.LocationOn, null, tint = Brand, modifier = Modifier.fillMaxSize())
            Icon(Icons.Rounded.Favorite, null, tint = Color.White, modifier = Modifier.size(if (large)20.dp else 15.dp).offset(y = (-3).dp))
        }
        Row { Text("Find", style = if (large)MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleLarge)
            Text("Back", color = MaterialTheme.colorScheme.primary, style = if (large)MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleLarge) }
    }
}
@Composable fun ParkBackdrop(modifier: Modifier = Modifier) {
    val bg = MaterialTheme.colorScheme.background
    Box(modifier) {
        Image(painterResource(R.drawable.park_header_v2), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alignment = Alignment.CenterEnd, alpha = if (LocalDarkTheme.current).15f else 1f)
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(bg, bg.copy(alpha = .78f), Color.Transparent))))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent, bg))))
    }
}
@Composable fun WelcomeArtwork(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.welcome_scene_v2), null, modifier, contentScale = ContentScale.Fit)
}

@Composable fun Page(title: String, onBack: () -> Unit, action: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box {
            ParkBackdrop(Modifier.matchParentSize())
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, tr("Back", "Quay lại")) }
                Text(uiText(title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                action()
            }
        }
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@Composable fun SurfaceCard(modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.surface, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = tint), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .7f)), elevation = CardDefaults.cardElevation(defaultElevation = .5.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}
@Composable fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val fill = if (enabled)listOf(Color(0xFF008975), Color(0xFF007968)) else listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surfaceVariant)
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 54.dp).shadow(if (enabled)5.dp else 0.dp, shape, ambientColor = Brand, spotColor = Brand).background(Brush.horizontalGradient(fill), shape), enabled = enabled, shape = shape, colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White, disabledContainerColor = Color.Transparent), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)) {
        Text(uiText(text), style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable fun SecondaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick, modifier.fillMaxWidth().heightIn(min = 50.dp), enabled = enabled, shape = RoundedCornerShape(15.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) { Text(uiText(text), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
}
@Composable fun Field(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, multiline: Boolean = false, password: Boolean = false, keyboard: KeyboardType = KeyboardType.Text, trailing: @Composable (() -> Unit)? = null) {
    var visible by remember { mutableStateOf(false) }
    val icon = when (label) { "Email" -> Icons.Rounded.MailOutline
        "Password", "Mật khẩu", "Confirm password", "Nhập lại mật khẩu" -> Icons.Rounded.Lock
        "Full name", "Họ tên" -> Icons.Rounded.PersonOutline
        "Item title", "Tên đồ vật", "Item name" -> Icons.Rounded.Label
        "Brand", "Thương hiệu" -> Icons.Rounded.Sell
        "Color", "Màu sắc" -> Icons.Rounded.Palette
        else -> null }
    OutlinedTextField(value, onValueChange, modifier.fillMaxWidth(), label = {Text(uiText(label))}, singleLine = !multiline, minLines = if (multiline)3 else 1, shape = RoundedCornerShape(14.dp), leadingIcon = icon?.let { value -> { Icon(value, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) } }, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = if (password)KeyboardType.Password else keyboard), visualTransformation = if (password && !visible)PasswordVisualTransformation() else VisualTransformation.None, trailingIcon = if (password)({IconButton(onClick = {visible = !visible}) { Icon(if (visible)Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (visible)"Hide password" else "Show password") }}) else trailing, colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surface, focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant))
}
@Composable fun SectionTitle(title: String, link: String? = null, onClick: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(uiText(title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (link != null)TextButton(onClick) { Text(uiText(link))
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp)) }
    }
}
@Composable fun Badge(text: String, color: Color = MaterialTheme.colorScheme.primary) {
    Surface(color = color.copy(alpha = .12f), shape = RoundedCornerShape(30.dp)) { Text(uiText(text), Modifier.padding(horizontal = 9.dp, vertical = 5.dp), color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold) }
}
@Composable fun Meta(icon: ImageVector, text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) { Icon(icon, null, Modifier.size(14.dp), tint = if (icon == Icons.Rounded.Star)Warning else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(uiText(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}
@Composable fun EmptyState(title: String, body: String, icon: ImageVector = Icons.Rounded.Search) {
    Column(Modifier.fillMaxWidth().padding(vertical = 26.dp, horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = .07f), shape = RoundedCornerShape(22.dp)) { Icon(icon, null, Modifier.padding(20.dp).size(30.dp), tint = MaterialTheme.colorScheme.primary) }
        Text(uiText(title), style = MaterialTheme.typography.titleMedium)
        Text(uiText(body), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
@Composable fun Info(text: String, icon: ImageVector = Icons.Rounded.VerifiedUser) {
    Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = .075f), shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Text(uiText(text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)) }
    }
}
@Composable fun ConfirmDialog(title: String, body: String, onDismiss: () -> Unit, onConfirm: () -> Unit, confirm: String = "Confirm") {
    AlertDialog(onDismissRequest = onDismiss, title = {Text(uiText(title))}, text = {Text(uiText(body))}, confirmButton = {TextButton(onConfirm) { Text(uiText(confirm)) }}, dismissButton = {TextButton(onDismiss) { Text(tr("Cancel", "Hủy")) }})
}
@Composable fun Avatar(user: User?, size: Dp = 48.dp) {
    if (!user?.avatarUrl.isNullOrBlank())ItemImage(user!!.avatarUrl, Modifier.size(size).clip(CircleShape), user.name)
    else Box(Modifier.size(size).background(MaterialTheme.colorScheme.primary.copy(alpha = .12f), CircleShape), contentAlignment = Alignment.Center) { Text(user?.name?.split(" ")?.mapNotNull { it.firstOrNull() }?.take(2)?.joinToString("") ?: "?", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge) }
}
@Composable fun ItemImage(source: String?, modifier: Modifier = Modifier, description: String = "Item photo") {
    val category = source?.removePrefix("demo:")
    if (source?.startsWith("demo:") == true) {
        ImagePlaceholder(modifier, category.orEmpty())
    } else if (source?.startsWith("sb://") == true) {
        var data by remember(source, com.findback.app.data.remote.SupabaseTransport.currentUserId) { mutableStateOf<ByteArray?>(null) }
        LaunchedEffect(source, com.findback.app.data.remote.SupabaseTransport.currentUserId) { data = runCatching { com.findback.app.data.remote.SupabaseTransport.media(source) }.getOrNull() }
        Box(modifier) { ImagePlaceholder(Modifier.matchParentSize(), "")
            if (data != null)AsyncImage(data, description, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
    } else if (!source.isNullOrBlank()) {
        Box(modifier) { ImagePlaceholder(Modifier.matchParentSize(), "")
            AsyncImage(source, description, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
    } else ImagePlaceholder(modifier, "")
}
@Composable fun ImagePlaceholder(modifier: Modifier = Modifier, category: String = "") {
    Box(modifier.background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer.copy(alpha = .55f), MaterialTheme.colorScheme.surfaceVariant))), contentAlignment = Alignment.Center) {
        Icon(when (category) { "Student ID" -> Icons.Rounded.Badge;"Keys" -> Icons.Rounded.Key;"Phone" -> Icons.Rounded.Smartphone;"Wallet" -> Icons.Rounded.AccountBalanceWallet;"Bag" -> Icons.Rounded.Backpack;"Laptop" -> Icons.Rounded.LaptopMac;"Headphones" -> Icons.Rounded.Headphones;else -> Icons.Rounded.Inventory2 }, category.ifBlank { "Item photo" }, Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = .65f), RoundedCornerShape(18.dp)).padding(12.dp).size(34.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = .6f))
    }
}
fun distance(item: Item, lat: Double = 10.777, lon: Double = 106.695): String { val km = MockAIMatchingService.distanceKm(lat, lon, item.latitude, item.longitude)
    return if (km<1)"${(km*1000).toInt()} m" else "%.1f km".format(km) }
fun relativeTime(time: Long): String { val min = ((System.currentTimeMillis()-time)/60000).coerceAtLeast(0)
    return when { min<1 -> "Just now"
        min<60 -> "$min min ago"
        min<1440 -> "${min/60} h ago"
        else -> "${min/1440} days ago" } }
fun formatDate(time: Long) = SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault()).format(Date(time))
@Composable fun MatchCard(match: ItemMatch, item: Item, onClick: () -> Unit) {
    SurfaceCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.width(108.dp).height(142.dp)) {
                ItemImage(item.images.firstOrNull(), Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)), item.title)
                Surface(color = Teal, shape = RoundedCornerShape(20.dp), modifier = Modifier.padding(5.dp).align(Alignment.TopStart)) { Text("✦ ${match.score}%", Modifier.padding(horizontal = 8.dp, vertical = 5.dp), color = Color.White, style = MaterialTheme.typography.labelMedium) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Meta(Icons.Rounded.LocationOn, tr("Approximate report area", "Khu vực bài đăng"))
                Meta(Icons.Rounded.Schedule, relativeTime(item.createdAt))
                Text(item.locationName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                Button(onClick, Modifier.heightIn(min = 40.dp), shape = RoundedCornerShape(20.dp), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text(tr("View match", "Xem kết quả"), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.Rounded.ArrowForward, null, Modifier.size(18.dp)) }
            }
        }
    }
}
@Composable fun ItemCard(item: Item, saved: Boolean, onSave: () -> Unit, onClick: () -> Unit, modifier: Modifier = Modifier, area: Pair<Double, Double>? = null) {
    Card(modifier.clickable(onClick = onClick), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(1.dp)) {
        Box(Modifier.fillMaxWidth().height(122.dp)) {
            ItemImage(item.images.firstOrNull(), Modifier.fillMaxSize(), item.title)
            FilledIconButton(onSave, Modifier.align(Alignment.TopEnd).padding(4.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.surface)) { Icon(if (saved)Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (saved)"Remove from saved" else "Save item", tint = if (saved)Lost else MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) { Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Meta(Icons.Rounded.LocationOn, area?.let {distance(item, it.first, it.second)+" · approx."}?:item.locationName)
            Meta(Icons.Rounded.Schedule, relativeTime(item.createdAt)) }
    }
}
@Composable fun ScoreRow(label: String, score: Int?) {
    val progress by animateFloatAsState((score?:0)/100f, label = "Match score")
    val icon = when (label) { "Category", "Danh mục" -> Icons.Rounded.Category
        "Color", "Màu sắc" -> Icons.Rounded.Palette
        "Brand", "Thương hiệu" -> Icons.Rounded.Sell
        "Location", "Vị trí" -> Icons.Rounded.LocationOn
        "Time", "Thời gian" -> Icons.Rounded.Schedule
        else -> Icons.Rounded.Image }
    Row(Modifier.fillMaxWidth().heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(color = MaterialTheme.colorScheme.primary.copy(alpha = .07f), shape = RoundedCornerShape(10.dp)) { Icon(icon, null, Modifier.padding(8.dp).size(17.dp), tint = MaterialTheme.colorScheme.primary) }
        Text(uiText(label), Modifier.weight(1.05f), style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator(progress = {progress}, modifier = Modifier.weight(1f).height(5.dp).clip(CircleShape), trackColor = MaterialTheme.colorScheme.primaryContainer)
        Text(score?.let { "$it%" } ?: tr("Not compared", "Chưa đối chiếu"), Modifier.widthIn(min = 34.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    }
}
