package com.findback.app.presentation.map
import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.location.Geocoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.findback.app.BuildConfig
import com.findback.app.data.remote.TrackPlaces
import com.findback.app.data.remote.MapPlace
import com.findback.app.core.ui.*
import com.findback.app.domain.model.*
import com.findback.app.domain.usecase.MockAIMatchingService
import com.findback.app.presentation.AppViewModel
import com.findback.app.presentation.createpost.ReportViewModel
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import java.util.Locale

@Composable fun ItemMap(items: List<Item>, lat: Double, lon: Double, onSelect: (Item) -> Unit, onPin: ((Double, Double) -> Unit)? = null, modifier: Modifier = Modifier) {
    if (BuildConfig.MAPS_ENABLED)TrackAsiaItemMap(items, lat, lon, onSelect, onPin, modifier)
    else Box(modifier, contentAlignment = Alignment.Center) {EmptyState(tr("Map unavailable", "Không tải được bản đồ"), tr("Choose a place by name.", "Bạn có thể chọn địa điểm bằng tên."), Icons.Rounded.Map)}
}
@Composable fun LocationButton(onLocation: (Double, Double) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember {mutableStateOf(false)}
    var issue by remember {mutableStateOf<LocationIssue?>(null)}
    fun locate() {scope.launch {
            loading = true
            try {val point = CurrentLocation.get(context)
                onLocation(point.latitude, point.longitude)}
            catch (e: CancellationException) {throw e}
            catch (e: LocationUnavailable) {issue = e.issue}
            catch (_: Exception) {issue = LocationIssue.TIMEOUT}
            finally {loading = false}
    }}
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {if (CurrentLocation.hasPermission(context))locate() else issue = LocationIssue.PERMISSION}
    OutlinedButton({if (CurrentLocation.hasPermission(context))locate() else permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))}, enabled = !loading, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) {
        if (loading)CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.MyLocation, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (loading)tr("Finding your location…", "Đang tìm vị trí…") else tr("Use current location", "Dùng vị trí hiện tại"))
    }
    issue?.let {problem ->
        val body = when (problem) {
            LocationIssue.DISABLED -> tr("Turn on Location on your phone, then try again. You can also select a place on the map.", "Bật Vị trí trên điện thoại rồi thử lại. Bạn cũng có thể chọn địa điểm trên bản đồ.")
            LocationIssue.PERMISSION -> tr("Allow FindBack to use your location while using the app, or choose a place manually.", "Cho phép FindBack truy cập vị trí khi dùng app, hoặc chọn địa điểm thủ công.")
            LocationIssue.TIMEOUT -> tr("Your phone has not provided a recent location. Try again in an open area or choose a place on the map.", "Điện thoại chưa cung cấp được vị trí mới. Hãy thử lại ở nơi thoáng hoặc chọn địa điểm trên bản đồ.")
        }
        AlertDialog(onDismissRequest = {issue = null}, title = {Text(tr("Locate your phone", "Lấy vị trí điện thoại"))}, text = {Text(body)}, confirmButton = {TextButton({
                issue = null
                if (problem == LocationIssue.TIMEOUT)locate() else {
                    val intent = if (problem == LocationIssue.DISABLED)android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS) else android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${context.packageName}"))
                    runCatching {context.startActivity(intent)}.onFailure {onError("Mở Cài đặt điện thoại để bật vị trí và cấp quyền cho FindBack.")}
                }
            }) {Text(if (problem == LocationIssue.TIMEOUT)tr("Try again", "Thử lại") else tr("Open settings", "Mở cài đặt"))}}, dismissButton = {TextButton({issue = null}) {Text(tr("Close", "Đóng"))}})
    }
}
@Composable fun LocationPicker(vm: AppViewModel, form: ReportViewModel, onBack: () -> Unit) {
    val draft by form.draft.collectAsState()
    var lat by rememberSaveable { mutableDoubleStateOf(draft.latitude) }
    var lon by rememberSaveable { mutableDoubleStateOf(draft.longitude) }
    var name by rememberSaveable { mutableStateOf(draft.locationName) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var places by remember {mutableStateOf<List<MapPlace>>(emptyList())}
    var searching by remember {mutableStateOf(false)}
    Page(tr("Choose location", "Chọn địa điểm"), onBack) {
        Info(tr("Choose where the item was lost or found. Public reports show an approximate area.", "Chọn nơi mất hoặc nhặt được đồ. Bài đăng công khai chỉ hiển thị khu vực gần đúng."), Icons.Rounded.LocationOn)
        Field(name, {name = it.take(150)}, "Place or landmark")
        SecondaryButton(if (searching)"Searching…" else "Search place", enabled = !searching && name.trim().length >= 2) {
            scope.launch {searching = true
                try {
                    if (BuildConfig.MAPS_ENABLED){places = TrackPlaces.search(name)
                        if (places.isEmpty())vm.message("No result. Try another landmark or drop a pin.")}
                    else {@Suppress("DEPRECATION") val result = withContext(Dispatchers.IO){Geocoder(context, Locale.getDefault()).getFromLocationName(name, 1)?.firstOrNull()}
                        if (result == null)vm.message("No result. Try another landmark or drop a pin.") else {lat = result.latitude
                            lon = result.longitude
                            name = result.featureName?:name}}
                }catch (e: Exception){vm.message("Place search is unavailable. Drop a pin and enter a landmark name.")}finally{searching = false}}
        }
        places.forEach {p -> SurfaceCard(Modifier.fillMaxWidth().clickable {lat = p.latitude;lon = p.longitude;name = p.name.take(150);places = emptyList()}){Text(p.name, style = MaterialTheme.typography.titleMedium)
                Text(p.address, style = MaterialTheme.typography.bodySmall)}}
        ItemMap(emptyList(), lat, lon, {}, onPin = {a, b -> lat = a;lon = b}, modifier = Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(24.dp)))
        Meta(Icons.Rounded.TouchApp, tr("Tap the map to move the pin", "Chạm bản đồ để di chuyển ghim"))
        Text("${"%.3f".format(Locale.US,lat)}, ${"%.3f".format(Locale.US,lon)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LocationButton({a, b -> lat = a;lon = b}, vm::message)
        PrimaryButton("Use this location") { if (name.trim().length<2)vm.message("Add a public landmark name.") else {form.update(draft.copy(latitude = lat, longitude = lon, locationName = name.trim()))
                onBack()} }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun MapScreen(state: AppState, vm: AppViewModel, onNavigate: (String) -> Unit) {
    var filter by rememberSaveable { mutableStateOf("All") }
    var query by rememberSaveable { mutableStateOf("") }
    var lat by rememberSaveable { mutableDoubleStateOf(10.777) }
    var lon by rememberSaveable { mutableDoubleStateOf(106.695) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val area by vm.area.collectAsState()
    LaunchedEffect(area){area?.let {lat = it.first
            lon = it.second}}
    val list = state.items.filter { (filter == "All" || filter == "Nearby" || it.type.name.equals(filter, true)) && (filter != "Nearby" || (area != null && MockAIMatchingService.distanceKm(lat, lon, it.latitude, it.longitude) <= 5)) && (it.title+" "+it.locationName).contains(query, true) && it.status in setOf(ItemStatus.ACTIVE, ItemStatus.MATCHED) }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box { ParkBackdrop(Modifier.matchParentSize())
            Column(Modifier.padding(top = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(tr("Lost Map", "Bản đồ thất lạc"), style = MaterialTheme.typography.headlineMedium)
                Text(tr("Explore lost and found items near you", "Khám phá đồ thất lạc gần bạn"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
        Field(query, {query = it}, tr("Search items or places", "Tìm đồ vật hoặc địa điểm"))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("All", "Lost", "Found", "Nearby").forEach { f -> FilterChip(filter == f, {if (f == "Nearby" && area == null)vm.message("Bấm Dùng vị trí hiện tại để xem bài đăng trong phạm vi 5 km.") else filter = f}, {Text(uiText(if (f == "Nearby")"Within 5 km" else f))}) } }
        ItemMap(list, lat, lon, {selectedId = it.id}, modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(24.dp)))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Badge(tr("Lost", "Bị mất"), Lost)
            Badge(tr("Found", "Nhặt được"), Teal)
            Spacer(Modifier.weight(1f))
            Text(tr("${list.size} reports", "${list.size} bài đăng"), style = MaterialTheme.typography.labelSmall)
        }
        if (list.isEmpty())Text(tr("No reports match these filters.", "Chưa có bài đăng phù hợp bộ lọc."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LocationButton({a, b -> lat = a;lon = b;vm.selectArea(a, b)}, vm::message)
        Spacer(Modifier.height(4.dp))
    }
    state.items.find {it.id == selectedId}?.let { item -> ModalBottomSheet(onDismissRequest = {selectedId = null}) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Badge(item.type.name, if (item.type == ItemType.LOST)Lost else Teal)
                Text(item.title, style = MaterialTheme.typography.headlineMedium)
                Meta(Icons.Rounded.LocationOn, item.locationName+(if (area != null)" · "+distance(item, lat, lon) else ""))
                Text(item.description)
                PrimaryButton("View details") { selectedId = null
                    onNavigate("item/${item.id}") }
            }
    } }
}
