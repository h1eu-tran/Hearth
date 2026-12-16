package dev.hearth.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import dev.hearth.domain.AddressChange
import dev.hearth.domain.Backup
import dev.hearth.domain.BackupAddresses
import dev.hearth.domain.ConfigIssue
import dev.hearth.domain.ConfigRepository
import dev.hearth.domain.MonitorHistory
import dev.hearth.domain.SaveTracker
import dev.hearth.model.HearthConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest

@Entity(tableName = "monitor_sample", indices = [Index("monitorId", "atMs")])
data class MonitorSample(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val monitorId: String,
    val ok: Boolean,
    val latencyMs: Int?,
    val atMs: Long,
)

@Dao
interface MonitorDao {
    @Insert suspend fun insert(s: MonitorSample)
    @Query("SELECT ok FROM monitor_sample WHERE monitorId = :id ORDER BY atMs DESC LIMIT :count") suspend fun recent(id: String, count: Int): List<Boolean>
    @Query("SELECT COUNT(*) FROM monitor_sample WHERE monitorId = :id AND atMs >= :since") suspend fun total(id: String, since: Long): Int
    @Query("SELECT COUNT(*) FROM monitor_sample WHERE monitorId = :id AND atMs >= :since AND ok = 1") suspend fun up(id: String, since: Long): Int
    @Query("DELETE FROM monitor_sample WHERE atMs < :before") suspend fun prune(before: Long)
}

@Database(entities = [MonitorSample::class], version = 1, exportSchema = false)
abstract class HearthDb : RoomDatabase() {
    abstract fun monitors(): MonitorDao

    companion object {
        fun create(context: Context): HearthDb =
            Room.databaseBuilder(context, HearthDb::class.java, "hearth.db").fallbackToDestructiveMigration(true).build()
    }
}

/** Monitor history for uptime bars and percentages. Keeps 30 days. */
class RoomMonitorHistory(private val dao: MonitorDao) : MonitorHistory {
    private var lastPrune = 0L
    override suspend fun record(monitorId: String, ok: Boolean, latencyMs: Int?, atMs: Long) {
        dao.insert(MonitorSample(monitorId = monitorId, ok = ok, latencyMs = latencyMs, atMs = atMs))
        if (atMs - lastPrune > 6 * 3600_000L) { dao.prune(atMs - 30L * 24 * 3600_000L); lastPrune = atMs }
    }
    override suspend fun recent(monitorId: String, count: Int) = dao.recent(monitorId, count).reversed()
    override suspend fun uptimePercent(monitorId: String, sinceMs: Long): Float? {
        val total = dao.total(monitorId, sinceMs)
        if (total == 0) return null
        return dao.up(monitorId, sinceMs) * 100f / total
    }
}

private val Context.prefs: DataStore<Preferences> by preferencesDataStore("hearth_prefs")

/** Small app flags. Demo mode starts on, so the app shows something before any setup. */
class AppPrefs(private val context: Context) {
    private val demoKey = booleanPreferencesKey("demo_mode")
    private val pinKey = stringPreferencesKey("kiosk_pin_sha256")
    private val toldUpdateKey = stringPreferencesKey("told_about_update")
    private val onboardedKey = booleanPreferencesKey("onboarded")

    val demoMode: Flow<Boolean> = context.prefs.data.map { it[demoKey] ?: true }
    val onboarded: Flow<Boolean> = context.prefs.data.map { it[onboardedKey] ?: false }
    val hasPin: Flow<Boolean> = context.prefs.data.map { it[pinKey] != null }

    suspend fun demoModeNow() = demoMode.first()
    suspend fun setDemoMode(on: Boolean) { context.prefs.edit { it[demoKey] = on } }
    suspend fun setOnboarded() { context.prefs.edit { it[onboardedKey] = true } }

    /** The last new version there was an alert for. */
    suspend fun toldAboutUpdate(): String? = context.prefs.data.first()[toldUpdateKey]
    suspend fun setToldAboutUpdate(version: String) { context.prefs.edit { it[toldUpdateKey] = version } }

    /** The kiosk exit PIN is stored only as a salted hash. */
    suspend fun setPin(pin: String?) {
        context.prefs.edit { if (pin.isNullOrBlank()) it.remove(pinKey) else it[pinKey] = hash(pin) }
    }
    suspend fun checkPin(pin: String): Boolean {
        val stored = context.prefs.data.first()[pinKey] ?: return true
        return MessageDigest.isEqual(stored.toByteArray(), hash(pin).toByteArray())
    }
    private fun hash(pin: String) = MessageDigest.getInstance("SHA-256").digest("hearth-pin:$pin".toByteArray()).joinToString("") { "%02x".format(it) }
}

/** Export and import of the setup as JSON. Secrets are never included. */
class BackupManager(private val config: ConfigRepository, private val saves: SaveTracker) {
    fun export(): String = Backup.encode(config.config.value)

    /** [addresses] are the new places the file would connect or send keys to. Each one needs a yes from the user. */
    data class Preview(
        val config: HearthConfig?, val issues: List<ConfigIssue>, val error: String?,
        val paused: List<String> = emptyList(), val addresses: List<AddressChange> = emptyList(),
    ) {
        val canImport get() = config != null && issues.none { it.error }
    }

    fun preview(text: String): Preview = Backup.decode(text).fold(
        onSuccess = { Backup.paused(it).let { (c, names) -> Preview(c, Backup.validate(c), null, names, BackupAddresses.changes(config.config.value, c)) } },
        onFailure = { Preview(null, emptyList(), it.message ?: "Invalid JSON") },
    )

    /** Puts the file in place, except for the addresses that are not in [confirmed]: those stay as they are now. False when it isn't on disk. */
    suspend fun import(p: Preview, confirmed: Set<AddressChange>): Boolean {
        val c = p.config ?: return false
        if (!p.canImport) return false
        return saves.update { now -> BackupAddresses.keepUnconfirmed(now, c, confirmed) }.isSuccess
    }
}
