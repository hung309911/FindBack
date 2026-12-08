package com.findback.app.presentation.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.findback.app.core.ui.tr
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.findback.app.BuildConfig
import com.findback.app.domain.model.*
import com.trackasia.android.TrackAsia
import com.trackasia.android.annotations.IconFactory
import com.trackasia.android.annotations.MarkerOptions
import com.trackasia.android.camera.CameraPosition
import com.trackasia.android.geometry.LatLng
import com.trackasia.android.maps.MapView
import com.trackasia.android.maps.TrackAsiaMap
import com.trackasia.android.maps.TrackAsiaMapOptions
import kotlinx.coroutines.delay

/** Native renderer with lifecycle teardown and current Compose callbacks. */
@Composable fun TrackAsiaItemMap(items: List<Item>, lat: Double, lon: Double, onSelect: (Item) -> Unit, onPin: ((Double, Double) -> Unit)?, modifier: Modifier){
    var retry by remember {mutableIntStateOf(0)}
    key(retry) {TrackAsiaMapContent(items, lat, lon, onSelect, onPin, modifier) {retry++}}
}
@Composable private fun TrackAsiaMapContent(items: List<Item>, lat: Double, lon: Double, onSelect: (Item) -> Unit, onPin: ((Double, Double) -> Unit)?, modifier: Modifier, onRetry: () -> Unit){
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val select by rememberUpdatedState(onSelect)
    val pin by rememberUpdatedState(onPin)
    val markerItems = remember {mutableMapOf<Long, Item>()}
    var map by remember {mutableStateOf<TrackAsiaMap?>(null)}
    var loaded by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf(false)}
    val view = remember(context) {TrackAsia.getInstance(context)
        MapView(context, TrackAsiaMapOptions().textureMode(true)).apply {onCreate(null)}}
    LaunchedEffect(view) {delay(20000)
        if (!loaded)error = true}
    DisposableEffect(view, lifecycle){
        var started = false
        var resumed = false
        fun sync(){
            val nextStart = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            val nextResume = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (resumed && !nextResume){view.onPause()
                resumed = false}
            if (started && !nextStart){view.onStop()
                started = false}
            if (!started && nextStart){view.onStart()
                started = true}
            if (!resumed && nextResume){view.onResume()
                resumed = true}
        }
        val observer = LifecycleEventObserver {_, _ -> sync()}
        lifecycle.addObserver(observer)
        sync()
        view.addOnDidFailLoadingMapListener {error = true}
        view.getMapAsync {native ->
            native.addOnMapClickListener {point -> pin?.invoke(point.latitude, point.longitude)
                pin != null}
            native.setOnMarkerClickListener {marker -> markerItems[marker.id]?.let(select)
                true}
            native.setStyle("https://maps.track-asia.com/styles/v2/streets.json?key=${BuildConfig.TRACKASIA_API_KEY}"){loaded = true
                error = false
                map = native}
        }
        onDispose {lifecycle.removeObserver(observer)
            if (resumed)view.onPause()
            if (started)view.onStop()
            view.onDestroy()
            markerItems.clear()
            map = null}
    }
    fun markerIcon(color: Int) = IconFactory.getInstance(context).fromBitmap(Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply {
        val canvas = Canvas(this);val paint = Paint(Paint.ANTI_ALIAS_FLAG);paint.color = android.graphics.Color.WHITE;canvas.drawCircle(24f, 24f, 22f, paint);paint.color = color;canvas.drawCircle(24f, 24f, 16f, paint)
    })
    LaunchedEffect(map, lat, lon){map?.let {native ->
            val zoom = native.cameraPosition.zoom.takeIf {it >= 3.0} ?: 14.0
            native.cameraPosition = CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).build()
    }}
    LaunchedEffect(map, items, lat, lon){map?.let {native ->
            native.markers.toList().forEach(native::removeMarker)
            markerItems.clear()
            native.addMarker(MarkerOptions().position(LatLng(lat, lon)).title("Selected area").icon(markerIcon(0xFF4285F4.toInt())))
            items.forEach {item -> val marker = native.addMarker(MarkerOptions().position(LatLng(item.latitude, item.longitude)).title(item.title).icon(markerIcon(if (item.type == ItemType.LOST)0xFFE57373.toInt() else 0xFF009688.toInt())))
                markerItems[marker.id] = item}
    }}
    Box(modifier){
        AndroidView(factory = {view}, modifier = Modifier.fillMaxSize())
        if (!loaded && !error)CircularProgressIndicator(Modifier.align(Alignment.Center))
        if (error)Surface(Modifier.align(Alignment.Center).padding(16.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface){Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {Text(tr("Map could not load", "Chưa tải được bản đồ"), style = MaterialTheme.typography.titleMedium)
                Text(tr("Check your connection and try again.", "Kiểm tra kết nối mạng rồi thử lại."), style = MaterialTheme.typography.bodyMedium)
                TextButton(onRetry) {Text(tr("Try again", "Thử lại"))}}}
    }
}
