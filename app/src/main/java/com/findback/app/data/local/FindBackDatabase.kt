package com.findback.app.data.local
import androidx.room.*
import android.content.Context
import android.net.Uri
import java.io.File
import com.findback.app.domain.model.AppState
import com.findback.app.domain.repository.*
import com.google.gson.Gson
@Entity(tableName = "snapshot") data class Snapshot(@PrimaryKey val id: Int = 1, val json: String)
@Entity(tableName = "items") data class CachedItem(@PrimaryKey val id: String, val json: String)
@Entity(tableName = "matches") data class CachedMatch(@PrimaryKey val id: String, val json: String)
@Entity(tableName = "messages") data class CachedMessage(@PrimaryKey val id: String, val json: String)
@Entity(tableName = "profiles") data class CachedProfile(@PrimaryKey val id: String, val json: String)
@Dao interface CacheDao {
    @Query("SELECT * FROM snapshot WHERE id=1") suspend fun snapshot(): Snapshot?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun snapshot(value: Snapshot)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun items(value: List<CachedItem>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun matches(value: List<CachedMatch>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun messages(value: List<CachedMessage>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun profiles(value: List<CachedProfile>)
    @Query("DELETE FROM items") suspend fun clearItems()
    @Query("DELETE FROM matches") suspend fun clearMatches()
    @Query("DELETE FROM messages") suspend fun clearMessages()
    @Query("DELETE FROM profiles") suspend fun clearProfiles()
}
@Database(entities = [Snapshot::class, CachedItem::class, CachedMatch::class, CachedMessage::class, CachedProfile::class], version = 1, exportSchema = true)
abstract class FindBackDatabase : RoomDatabase() { abstract fun cache(): CacheDao }
class RoomPersistence(private val db: FindBackDatabase, private val context: Context) : StatePersistence {
    private val gson = Gson()
    override suspend fun load(): StoredState? = db.cache().snapshot()?.let { gson.fromJson(it.json, StoredState::class.java) }
    private fun media(state: AppState): Set<String> = (state.items.flatMap { it.images } + state.claims.flatMap { it.proofImages } + state.messages.filter { it.kind == com.findback.app.domain.model.MessageKind.IMAGE }.map { it.text } + state.users.map { it.avatarUrl }).filter { it.startsWith("file://") }.toSet()
    override suspend fun save(value: StoredState) {
        val previous = load()?.state
        db.withTransaction {
            val dao = db.cache()
            dao.snapshot(Snapshot(json = gson.toJson(value)))
            dao.clearItems()
            dao.clearMatches()
            dao.clearMessages()
            dao.clearProfiles()
            dao.items(value.state.items.map { CachedItem(it.id, gson.toJson(it)) })
            dao.matches(value.state.matches.map { CachedMatch(it.id, gson.toJson(it)) })
            dao.messages(value.state.messages.map { CachedMessage(it.id, gson.toJson(it)) })
            dao.profiles(value.state.users.map { CachedProfile(it.id, gson.toJson(it)) })
        }
        if (previous != null) {
            val root = File(context.filesDir, "media").canonicalFile
            (media(previous)-media(value.state)).forEach { uri -> runCatching { val file = File(Uri.parse(uri).path.orEmpty()).canonicalFile
                    if (file.parentFile == root)file.delete() } }
        }
    }
}
