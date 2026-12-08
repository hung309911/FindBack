package com.findback.app.core.ui
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import com.findback.app.core.utils.MediaStore
import kotlinx.coroutines.*
@Composable fun ImagePicker(images: List<String>, onChange: (List<String>) -> Unit, onError: (String) -> Unit, max: Int = 5) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var camera by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    fun add(uris: List<Uri>) {
        scope.launch { loading = true
            try { val imported = withContext(Dispatchers.IO) { uris.take((max-images.size).coerceAtLeast(0)).map { MediaStore.importImage(context, it) } }
                onChange((images+imported).take(max)) }
            catch (e: Exception) { onError(e.message ?: "Photo import failed.") }
            finally { loading = false }
        }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { add(it) }
    val capture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success -> if (success && camera.isNotBlank())add(listOf(Uri.parse(camera))) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (images.isNotEmpty())LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(images, key = {it}) { uri -> Box(Modifier.size(106.dp)) {
                    ItemImage(uri, Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)))
                    FilledIconButton({onChange(images-uri)}, Modifier.align(Alignment.TopEnd).size(48.dp)) { Icon(Icons.Rounded.Close, "Remove photo", Modifier.size(20.dp)) }
            } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton({gallery.launch(arrayOf("image/*"))}, enabled = images.size<max && !loading, modifier = Modifier.weight(1f)) { Icon(Icons.Rounded.AddPhotoAlternate, null)
                Spacer(Modifier.width(6.dp))
                Text(uiText("Photos ${images.size}/$max")) }
            OutlinedButton({runCatching { camera = MediaStore.cameraUri(context).toString();capture.launch(Uri.parse(camera)) }.onFailure { onError("No camera app is available. Choose a photo instead.") }}, enabled = images.size<max && !loading, modifier = Modifier.weight(1f)) { Icon(Icons.Rounded.PhotoCamera, null)
                Spacer(Modifier.width(6.dp))
                Text(uiText("Camera")) }
        }
        if (loading)LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}
