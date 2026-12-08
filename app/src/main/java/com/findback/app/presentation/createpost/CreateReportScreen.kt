package com.findback.app.presentation.createpost
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.findback.app.core.ui.*
import com.findback.app.domain.model.*
import com.findback.app.domain.usecase.Validation
import com.findback.app.presentation.AppViewModel
import java.util.Calendar
@Composable fun CreateReportScreen(vm: AppViewModel, form: ReportViewModel, onBack: () -> Unit, onLocation: () -> Unit) {
    val draft by form.draft.collectAsState()
    val busy by vm.busy.collectAsState()
    val context = LocalContext.current
    val progress by vm.repository.uploadProgress.collectAsState()
    var suggestion by remember {mutableStateOf<PhotoSuggestion?>(null)}
    var consent by remember {mutableStateOf(false)}
    Page(tr("Create report", "Đăng tin"), onBack) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { ItemType.entries.forEach { type -> FilterChip(draft.type == type, {form.update(draft.copy(type = type))}, label = {Text(if (type == ItemType.LOST)tr("Lost", "Bị mất") else tr("Found", "Nhặt được"))}, leadingIcon = {Icon(if (type == ItemType.LOST)Icons.Rounded.Search else Icons.Rounded.Inventory2, null)}, modifier = Modifier.weight(1f)) } }
        SurfaceCard { Text(tr("Add item photos", "Thêm ảnh đồ vật"), style = MaterialTheme.typography.titleMedium)
            ImagePicker(draft.images, {form.update(draft.copy(images = it))}, vm::message)
            Text(uiText("Photos are resized and location metadata is removed."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (draft.images.isNotEmpty() && !vm.repository.isDemo) {
            SecondaryButton(tr("Suggest details with Gemini", "Gợi ý thông tin bằng Gemini"), enabled = !busy) {consent = true}
            suggestion?.let { s -> SurfaceCard {
                    Text(tr("Review photo suggestions", "Kiểm tra gợi ý từ ảnh"), style = MaterialTheme.typography.titleMedium)
                    Text("${s.title}\n${s.category} · ${s.color} · ${s.brand.ifBlank {"—"}}\n${s.description}")
                    Text(tr("AI may be wrong. You can edit every field.", "AI có thể nhận diện sai. Bạn có thể chỉnh tất cả thông tin."), style = MaterialTheme.typography.bodySmall)
                    SecondaryButton(tr("Apply suggestions", "Dùng gợi ý")) {val current = form.draft.value
                        form.update(current.copy(title = s.title, category = s.category, brand = s.brand, color = s.color, description = s.description))
                        suggestion = null}
            } }
        }
        Field(draft.title, {form.update(draft.copy(title = it.take(100)))}, tr("Item title", "Tên đồ vật"))
        Text(tr("Category", "Danh mục"), style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(categories) { category -> FilterChip(category == draft.category, {form.update(draft.copy(category = category))}, {Text(uiText(category))}) } }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Field(draft.brand, {form.update(draft.copy(brand = it.take(80)))}, tr("Brand", "Thương hiệu"), Modifier.weight(1f))
            Field(draft.color, {form.update(draft.copy(color = it.take(60)))}, tr("Color", "Màu sắc"), Modifier.weight(1f))
        }
        OutlinedButton({val c = Calendar.getInstance().apply { timeInMillis = draft.date };DatePickerDialog(context, {_, y, m, d -> c.set(y, m, d);TimePickerDialog(context, {_, h, min -> c.set(Calendar.HOUR_OF_DAY, h);c.set(Calendar.MINUTE, min);form.update(draft.copy(date = c.timeInMillis)) }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show() }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).apply { datePicker.maxDate = System.currentTimeMillis() }.show()}, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Icon(Icons.Rounded.CalendarMonth, null)
            Spacer(Modifier.width(10.dp))
            Text(formatDate(draft.date)) }
        SecondaryButton(draft.locationName.ifBlank { tr("Choose a location", "Chọn vị trí") }, onClick = onLocation)
        Field(draft.description, {form.update(draft.copy(description = it.take(2000)))}, tr("Description", "Mô tả"), multiline = true)
        SurfaceCard(tint = MaterialTheme.colorScheme.primary.copy(alpha = .06f)) {
            Meta(Icons.Rounded.Lock, tr("Private details", "Chi tiết bí mật"))
            Field(draft.privateDetails, {form.update(draft.copy(privateDetails = it.take(1000)))}, tr("A detail only the owner would know", "Chi tiết chỉ chủ nhân biết"), multiline = true)
            Text(tr("Hidden from the public. Compare these details when reviewing an ownership claim.", "Ẩn khỏi bài đăng công khai. Dùng để đối chiếu khi xác minh chủ sở hữu."), style = MaterialTheme.typography.bodyMedium)
        }
        if (draft.type == ItemType.LOST)Field(draft.reward, {form.update(draft.copy(reward = it.take(120)))}, "Reward note (optional)")
        Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(uiText("Smart matching"), style = MaterialTheme.typography.titleMedium)
                Text(uiText("Look for similar reports automatically"), style = MaterialTheme.typography.bodyMedium) }
            Switch(draft.matchEnabled, {form.update(draft.copy(matchEnabled = it))}) }
        if (!vm.repository.isDemo && draft.matchEnabled)Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {Text(tr("Compare photos with Gemini", "So sánh ảnh bằng Gemini"), style = MaterialTheme.typography.titleMedium)
                Text(tr("Allow report photos to be sent to Gemini to suggest matches. Private evidence is excluded.", "Cho phép gửi ảnh bài đăng đến Gemini để gợi ý ghép đồ. Chi tiết bí mật và ảnh bằng chứng được giữ riêng."), style = MaterialTheme.typography.bodySmall)}
            Switch(draft.aiImageMatching, {form.update(draft.copy(aiImageMatching = it))})
        }
        progress?.let {p -> LinearProgressIndicator(progress = {p}, modifier = Modifier.fillMaxWidth())
            Text(tr("Uploading photos: ${(p*100).toInt()}%", "Đang tải ảnh: ${(p*100).toInt()}%"))}
        PrimaryButton(if (busy)tr("Publishing…", "Đang đăng…") else tr("Publish report", "Đăng tin"), enabled = !busy) {
            val error = Validation.report(draft)
            if (error != null)vm.message(error) else vm.action { val id = vm.repository.publish(draft)
                form.reset(draft.type)
                vm.navigate("published/$id") }
        }
    }
    if (consent)AlertDialog(onDismissRequest = {consent = false}, title = {Text(tr("Analyze this photo?", "Phân tích ảnh này?"))}, text = {Text(tr("Your first photo will be sent to Google Gemini for analysis. Avoid documents with personal information. Suggestions are editable; the temporary upload is deleted after analysis.", "Ảnh đầu tiên sẽ được gửi đến Google Gemini để phân tích. Tránh ảnh chứa giấy tờ và thông tin cá nhân. Bạn có thể chỉnh gợi ý; ảnh tải tạm được xóa sau khi phân tích."))}, confirmButton = {TextButton({consent = false;val image = draft.images.firstOrNull();if (image != null)vm.action {suggestion = vm.repository.analyzePhoto(image)}}){Text(tr("Send photo", "Gửi ảnh"))}}, dismissButton = {TextButton({consent = false}){Text(tr("Cancel", "Hủy"))}})
}
