package com.findback.app.presentation.chat

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.findback.app.core.ui.*
import com.findback.app.data.remote.MapPlace
import com.findback.app.data.remote.TrackPlaces
import com.findback.app.domain.usecase.MockAIMatchingService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun MeetingPlaceScreen(lat: Double?, lon: Double?, onClose: () -> Unit, onSuggest: (String) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val language = LocalLanguage.current
    var query by rememberSaveable {mutableStateOf("")}
    var places by remember {mutableStateOf<List<MapPlace>>(emptyList())}
    var selected by remember {mutableStateOf<MapPlace?>(null)}
    var loading by remember {mutableStateOf(false)}
    fun search(nearby: Boolean) {
        scope.launch {
            loading = true
            selected = null
            try {
                places = if (nearby && lat != null && lon != null)TrackPlaces.nearby(lat, lon) else TrackPlaces.search(query)
                if (places.isEmpty())onError("No places found. Search for a specific staffed public landmark.")
            } catch (e: CancellationException) {throw e}
            catch (e: Exception) {onError("Place lookup is unavailable. Enter a specific public landmark or try again later.")}
            finally {loading = false}
        }
    }
    Page(tr("Choose a meeting place", "Chọn nơi gặp"), onClose) {
        Info(tr("Meet at a staffed public place and agree on a time. Confirm opening hours before travelling.", "Chọn nơi công cộng có nhân viên và thống nhất giờ gặp. Xác nhận giờ mở cửa trước khi đến."))
        Field(query, {query = it.take(150)}, tr("Public landmark or address", "Địa điểm công cộng hoặc địa chỉ"))
        PrimaryButton(tr("Search place", "Tìm địa điểm"), enabled = !loading && query.trim().length >= 2) {search(false)}
        if (lat != null && lon != null)SecondaryButton(tr("Find nearby public offices", "Tìm cơ quan công cộng gần đây"), enabled = !loading) {search(true)}
        else Text(tr("No location selected. Search for a meeting place by name or address.", "Chưa có vị trí. Tìm nơi gặp theo tên hoặc địa chỉ."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (loading)LinearProgressIndicator(Modifier.fillMaxWidth())
        places.forEach {place ->
            val isSelected = selected?.id == place.id
            val p = if (isSelected)selected!! else place
            SurfaceCard(Modifier.fillMaxWidth().clickable(enabled = !loading) {
                selected = place
                scope.launch {
                    loading = true
                    try {selected = TrackPlaces.details(place)}
                    catch (e: CancellationException) {throw e}
                    catch (e: Exception) {onError("Opening hours are unavailable. Confirm them before travelling.")}
                    finally {loading = false}
                }
            }, tint = if (isSelected)MaterialTheme.colorScheme.primary.copy(alpha = .07f) else MaterialTheme.colorScheme.surface) {
                Text(p.name, style = MaterialTheme.typography.titleMedium)
                Text(p.address, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (lat != null && lon != null)Text(tr("%.1f km from selected area", "Cách khu vực đã chọn khoảng %.1f km").format(MockAIMatchingService.distanceKm(lat, lon, p.latitude, p.longitude)), style = MaterialTheme.typography.bodySmall)
                if (isSelected) {
                    val noHours = tr("Opening hours not provided. Confirm with the location.", "Chưa có giờ mở cửa. Hãy xác nhận với địa điểm.")
                    Text(p.hours.ifBlank {noHours}, style = MaterialTheme.typography.bodySmall)
                    SecondaryButton(tr("Open in maps", "Mở trong bản đồ")) {
                        runCatching {context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${p.latitude},${p.longitude}?q=${p.latitude},${p.longitude}(${Uri.encode(p.name)})")))}.onFailure {onError("No map app is available.")}
                    }
                    PrimaryButton(tr("Suggest in chat", "Gửi gợi ý trong chat"), enabled = !loading) {
                        val body = if (language == "vi")"Gợi ý nơi gặp: ${p.name}\n${p.address}\n${p.latitude},${p.longitude}\n${p.hours.ifBlank {"Chưa có giờ mở cửa."}}\nHãy thống nhất giờ gặp và xác nhận có nhân viên trước khi đến."
                        else "Suggested meeting place: ${p.name}\n${p.address}\n${p.latitude},${p.longitude}\n${p.hours.ifBlank {"Opening hours not provided."}}\nPlease agree on a time and confirm staff availability before travelling."
                        onSuggest(body.take(2000))
                        onClose()
                    }
                }
            }
        }
    }
}
