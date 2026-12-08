package com.findback.app.data.remote
import com.findback.app.BuildConfig
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class MapPlace(val id: String, val name: String, val address: String, val latitude: Double, val longitude: Double, val hours: String = "")
object TrackPlaces {
    private fun request(action: String, params: Map<String, String>): JsonObject {
        require(BuildConfig.TRACKASIA_API_KEY.isNotBlank()) {"TrackAsia is not configured."}
        val query = (params+mapOf("key" to BuildConfig.TRACKASIA_API_KEY, "language" to "vi", "new_admin" to "true")).entries.joinToString("&") {URLEncoder.encode(it.key, "UTF-8")+"="+URLEncoder.encode(it.value, "UTF-8")}
        val connection = URI("https://maps.track-asia.com/api/v2/place/$action/json?$query").toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 12000
            connection.readTimeout = 15000
            check(connection.responseCode == 200) {"Place search is unavailable. Check your connection or TrackAsia quota."}
            val body = connection.inputStream.bufferedReader().use {it.readText()}
            val data = JsonParser.parseString(body).asJsonObject
            check(data["status"]?.asString in setOf("OK", "ZERO_RESULTS")) {"Place search is unavailable. Try another public landmark."}
            return data
        } finally {connection.disconnect()}
    }
    private fun place(o: JsonObject): MapPlace? = runCatching {
        val point = o.getAsJsonObject("geometry").getAsJsonObject("location")
        val lat = point["lat"].asDouble
        val lon = point["lng"].asDouble
        require(lat in -90.0..90.0 && lon in -180.0..180.0)
        val hours = o.getAsJsonObject("opening_hours")?.getAsJsonArray("weekday_text")?.map {it.asString}?.joinToString("\n").orEmpty()
        MapPlace(o["place_id"]?.asString.orEmpty(), o["name"]?.asString.orEmpty(), o["formatted_address"]?.asString?:o["vicinity"]?.asString.orEmpty(), lat, lon, hours)
    }.getOrNull()
    suspend fun search(query: String): List<MapPlace> = withContext(Dispatchers.IO){
        require(query.trim().length in 2..150) {"Enter a public place name."}
        request("textsearch", mapOf("query" to query.trim())).getAsJsonArray("results")?.mapNotNull {place(it.asJsonObject)}?.take(8).orEmpty()
    }
    suspend fun nearby(lat: Double, lon: Double): List<MapPlace> = withContext(Dispatchers.IO){
        require(lat in -90.0..90.0 && lon in -180.0..180.0)
        request("nearbysearch", mapOf("location" to "$lat,$lon", "radius" to "5000", "type" to "police|local_government_office")).getAsJsonArray("results")?.mapNotNull {place(it.asJsonObject)}?.take(5).orEmpty()
    }
    suspend fun details(p: MapPlace): MapPlace = withContext(Dispatchers.IO){request("details", mapOf("place_id" to p.id)).getAsJsonObject("result")?.let(::place)?:p}
}
