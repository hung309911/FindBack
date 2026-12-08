package com.findback.app.data.remote

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.findback.app.BuildConfig
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SupabaseHttpException(val status: Int, message: String, val code: String? = null): Exception(message)
/** Public project key + user JWT. Server secrets never belong in this class. */
object SupabaseTransport {
    private val gson = Gson()
    private val refreshLock = Mutex()
    private lateinit var context: Context
    @Volatile private var session: JsonObject? = null
    @Volatile var foreground = false
    private set
    val currentUserId: String? get() = session?.getAsJsonObject("user")?.get("id")?.asString
    @Synchronized fun initialize(value: Context){
        if (::context.isInitialized)return
        context = value.applicationContext
        require(BuildConfig.SUPABASE_URL.startsWith("https://") && BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()){ "Thiếu cấu hình Supabase." }
        runCatching{context.getSharedPreferences("supabase_session", 0).getString("encrypted", null)?.let {encoded ->
                val bytes = Base64.decode(encoded, Base64.NO_WRAP)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
                session = JsonParser.parseString(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)).asJsonObject
        }}.onFailure{clear()}
        (context as? Application)?.registerActivityLifecycleCallbacks(object: Application.ActivityLifecycleCallbacks {
            private var active = 0
            override fun onActivityStarted(a: Activity){active++;foreground = true}
            override fun onActivityStopped(a: Activity){active = (active-1).coerceAtLeast(0);foreground = active>0}
            override fun onActivityCreated(a: Activity, b: Bundle?){};override fun onActivityResumed(a: Activity){};override fun onActivityPaused(a: Activity){};override fun onActivitySaveInstanceState(a: Activity, b: Bundle){};override fun onActivityDestroyed(a: Activity){}
        })
    }
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey("findback_session", null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply{init(KeyGenParameterSpec.Builder("findback_session", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())}.generateKey()
    }
    @Synchronized fun saveSession(value: JsonObject){
        val copy = value.deepCopy()
        copy.addProperty("expires_at", System.currentTimeMillis()/1000+(copy.get("expires_in")?.asLong?:3600))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.iv+cipher.doFinal(gson.toJson(copy).toByteArray())
        context.getSharedPreferences("supabase_session", 0).edit().putString("encrypted", Base64.encodeToString(data, Base64.NO_WRAP)).apply()
        session = copy
    }
    @Synchronized fun clear(){session = null
        if (::context.isInitialized)context.getSharedPreferences("supabase_session", 0).edit().clear().apply()}
    private suspend fun token(): String = refreshLock.withLock {
        var current = session ?: error("Vui lòng đăng nhập.")
        if ((current.get("expires_at")?.asLong?:0) <= System.currentTimeMillis()/1000+60){
            try{val next = json("/auth/v1/token?grant_type=refresh_token", mapOf("refresh_token" to current.get("refresh_token").asString), authenticated = false).asJsonObject
                if (session !== current)error("Phiên đăng nhập đã thay đổi.")
                saveSession(next)
                current = next}
            catch (e: SupabaseHttpException){if (session === current && e.status in listOf(400, 401))clear()
                throw e}
        }
        current.get("access_token").asString
    }
    suspend fun json(path: String, args: Any = emptyMap<String, Any>(), method: String = "POST", authenticated: Boolean = true): JsonElement {
        val bytes = request(path, if (method == "GET")null else gson.toJson(args).toByteArray(), method, authenticated, "application/json")
        return if (bytes.isEmpty())JsonObject() else JsonParser.parseString(String(bytes, Charsets.UTF_8))
    }
    suspend fun media(source: String): ByteArray {
        require(source.matches(Regex("sb://findback-media/[-a-zA-Z0-9_/]+\\.jpg")) && !source.contains("..")){"Đường dẫn ảnh không hợp lệ."}
        return request("/storage/v1/object/authenticated/findback-media/"+source.removePrefix("sb://findback-media/"), method = "GET")
    }
    suspend fun request(path: String, body: ByteArray? = null, method: String = "POST", authenticated: Boolean = true, contentType: String = "application/json", progress: (Float) -> Unit = {}): ByteArray {
        require(path.startsWith('/') && !path.startsWith("//"))
        val requestUser = if (authenticated)currentUserId else null
        val bearer = if (authenticated)token() else null
        if (authenticated && currentUserId != requestUser)error("Phiên đăng nhập đã thay đổi.")
        return withContext(Dispatchers.IO){
            val connection = URI(BuildConfig.SUPABASE_URL.trimEnd('/')+path).toURL().openConnection() as HttpURLConnection
            try{
                connection.requestMethod = method
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 20000
                connection.readTimeout = 150000
                connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                connection.setRequestProperty("Content-Type", contentType)
                bearer?.let{connection.setRequestProperty("Authorization", "Bearer $it")}
                if (body != null){connection.doOutput = true
                    connection.setFixedLengthStreamingMode(body.size)
                    connection.outputStream.use{out -> var offset = 0
                        while (offset<body.size){ensureActive()
                            val n = minOf(65536, body.size-offset)
                            out.write(body, offset, n)
                            offset += n
                            progress(offset.toFloat()/body.size)}}}
                val status = connection.responseCode
                val input = if (status in 200..299)connection.inputStream else connection.errorStream
                val bytes = input?.use{stream -> val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(65536)
                    while (true){ensureActive()
                        val n = stream.read(buffer)
                        if (n<0)break
                        out.write(buffer, 0, n)
                        require(out.size() <= 8*1024*1024){"Dữ liệu phản hồi quá lớn."}}
                    out.toByteArray()}?:ByteArray(0)
                if (status !in 200..299){val code = runCatching{JsonParser.parseString(String(bytes, Charsets.UTF_8)).asJsonObject.get("code")?.asString}.getOrNull()
                    if (authenticated && currentUserId == requestUser && session?.get("access_token")?.asString == bearer && (code == "PT403" || status == 401))clear()
                    val error = runCatching{val obj = JsonParser.parseString(String(bytes, Charsets.UTF_8)).asJsonObject
                        listOf("error_description", "message", "msg", "error").firstNotNullOfOrNull {k -> obj.get(k)?.takeIf{it.isJsonPrimitive}?.asString}}.getOrNull()
                    throw SupabaseHttpException(status, error?:"Máy chủ trả lỗi $status. Vui lòng thử lại.", code)}
                bytes
            }finally{connection.disconnect()}
        }
    }
}
