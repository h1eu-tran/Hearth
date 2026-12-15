package dev.hearth.data

import android.content.Context
import android.util.Base64
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import dev.hearth.domain.AlertCenter
import dev.hearth.domain.Backup
import dev.hearth.domain.Clock
import dev.hearth.domain.ConfigRepository
import dev.hearth.domain.DemoConfig
import dev.hearth.domain.HearthJson
import dev.hearth.domain.SceneRunStore
import dev.hearth.domain.SecretVault
import dev.hearth.domain.SystemClock
import dev.hearth.model.ActivityEntry
import dev.hearth.model.Alert
import dev.hearth.model.AlertLevel
import dev.hearth.model.HearthConfig
import dev.hearth.model.SceneRunState
import dev.hearth.model.StepRun
import dev.hearth.model.StepStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Writes to a temp file, then renames, so a crash never leaves half a file. */
internal object AtomicFile {
    fun write(file: File, text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        // On disk for real before it takes the old file's place, or a power cut could leave an empty one.
        FileOutputStream(tmp).use { it.write(text.encodeToByteArray()); it.fd.sync() }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
    fun read(file: File): String? = if (file.exists()) runCatching { file.readText() }.getOrNull() else null
}

/** Reads the setup file. One that can't be read is kept beside it as ".bad" instead of being overwritten by an empty setup. */
internal object ConfigFile {
    class Loaded(val config: HearthConfig?, val damaged: File? = null)

    fun load(file: File): Loaded {
        if (!file.exists()) return Loaded(null)
        AtomicFile.read(file)?.let { Backup.decode(it).getOrNull() }?.let { return Loaded(it) }
        val bad = File(file.parentFile, "${file.name}.${System.currentTimeMillis()}.bad")
        val kept = runCatching { Files.move(file.toPath(), bad.toPath()) }.isSuccess
        val spare = AtomicFile.read(File(file.parentFile, file.name + ".tmp"))?.let { Backup.decode(it).getOrNull() }
        return Loaded(spare, bad.takeIf { kept })
    }
}

/**
 * The whole setup lives in one JSON file, the same format as a backup.
 * It holds no secrets: those are only names that point into [TinkSecretVault].
 */
class FileConfigRepository(context: Context, private val io: CoroutineScope, seed: () -> HearthConfig = { DemoConfig.config }) : ConfigRepository {
    private val file = File(context.filesDir, "hearth-config.json")
    private val lock = Mutex()
    private val loaded = ConfigFile.load(file)
    /** Where the old setup was kept when it couldn't be read at start. */
    val damaged: File? get() = loaded.damaged
    private val _config = MutableStateFlow(loaded.config ?: seed().also { c -> runCatching { save(c) } })
    override val config: StateFlow<HearthConfig> = _config.asStateFlow()

    private fun save(c: HearthConfig) = AtomicFile.write(file, Backup.encode(c))

    override suspend fun update(transform: (HearthConfig) -> HearthConfig) {
        lock.withLock {
            val next = transform(_config.value)
            _config.value = next
            withContext(Dispatchers.IO) { save(next) }
        }
    }
}

/**
 * Secrets encrypted with Tink AES-256-GCM. The key is wrapped by the Android Keystore,
 * so the file is useless if copied off the tablet. Secrets never go into backups.
 */
class TinkSecretVault(context: Context) : SecretVault {
    private val file = File(context.noBackupFilesDir, "hearth-secrets.json")
    private val aead: Aead
    private val values: MutableMap<String, String>

    init {
        AeadConfig.register()
        val handle = AndroidKeysetManager.Builder()
            .withSharedPref(context, "hearth_keyset", "hearth_keys")
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri("android-keystore://hearth_master_key")
            .build()
            .keysetHandle
        @Suppress("DEPRECATION")
        aead = handle.getPrimitive(Aead::class.java)
        values = decrypt()
    }

    private fun decrypt(): MutableMap<String, String> {
        val raw = AtomicFile.read(file) ?: return mutableMapOf()
        return runCatching {
            val bytes = aead.decrypt(Base64.decode(raw, Base64.NO_WRAP), AD)
            HearthJson.decodeFromString(MapSerializer(String.serializer(), String.serializer()), bytes.decodeToString()).toMutableMap()
        }.getOrElse { mutableMapOf() }
    }

    @Synchronized private fun persist() {
        val json = HearthJson.encodeToString(MapSerializer(String.serializer(), String.serializer()), values)
        AtomicFile.write(file, Base64.encodeToString(aead.encrypt(json.encodeToByteArray(), AD), Base64.NO_WRAP))
    }

    @Synchronized override fun get(name: String): String? = values[name]?.takeIf { it.isNotEmpty() }
    @Synchronized override fun put(name: String, value: String) { values[name] = value.trim(); persist() }
    @Synchronized override fun remove(name: String) { values.remove(name); persist() }
    @Synchronized override fun names(): Set<String> = values.keys.toSet()

    private companion object { val AD = "hearth-vault-v1".encodeToByteArray() }
}

@Serializable
private data class ActivityDto(val text: String, val atMs: Long, val icon: String)

@Serializable
private data class AlertFile(val alerts: List<Alert> = emptyList(), val activity: List<ActivityDto> = emptyList())

/** Alerts and the activity log, kept in a small JSON file so they survive restarts. */
class FileAlertCenter(context: Context, private val io: CoroutineScope, private val clock: Clock = SystemClock) : AlertCenter {
    private val file = File(context.filesDir, "hearth-alerts.json")
    private val _alerts: MutableStateFlow<List<Alert>>
    private val _activity: MutableStateFlow<List<ActivityEntry>>
    override val alerts: StateFlow<List<Alert>> get() = _alerts
    override val activity: StateFlow<List<ActivityEntry>> get() = _activity
    private val writeLock = Mutex()

    init {
        val f = AtomicFile.read(file)?.let { runCatching { HearthJson.decodeFromString(AlertFile.serializer(), it) }.getOrNull() } ?: AlertFile()
        _alerts = MutableStateFlow(f.alerts)
        _activity = MutableStateFlow(f.activity.map { ActivityEntry(it.text, it.atMs, it.icon) })
    }

    private fun persist() = io.launch(Dispatchers.IO) {
        writeLock.withLock {
            val f = AlertFile(_alerts.value, _activity.value.map { ActivityDto(it.text, it.atMs, it.icon) })
            // A full disk must not close the app over a log entry.
            runCatching { AtomicFile.write(file, HearthJson.encodeToString(AlertFile.serializer(), f)) }
        }
    }

    override fun raise(title: String, level: AlertLevel, detail: String?, source: String?) {
        _alerts.update { (listOf(Alert(UUID.randomUUID().toString(), title, detail, level, clock.nowMs(), source = source)) + it).take(100) }
        log(title, if (level == AlertLevel.INFO) "info" else "triangle-alert")
    }
    override fun log(text: String, icon: String) { _activity.update { (listOf(ActivityEntry(text, clock.nowMs(), icon)) + it).take(120) }; persist() }
    override fun markAllRead() { _alerts.update { l -> l.map { it.copy(read = true) } }; persist() }
    override fun dismiss(id: String) { _alerts.update { l -> l.filterNot { it.id == id } }; persist() }
    override fun clear() { _alerts.value = emptyList(); persist() }
}

@Serializable
private data class StepDto(val label: String, val status: String, val detail: String? = null, val depth: Int = 0)

@Serializable
private data class RunDto(val runId: String, val sceneId: String, val sceneName: String, val steps: List<StepDto>, val finished: Boolean, val cancelled: Boolean, val startedMs: Long)

/** Keeps each scene run on disk while it runs, so a crash or reboot can resume or report it. */
class FileSceneRunStore(context: Context) : SceneRunStore {
    private val file = File(context.filesDir, "hearth-scene-runs.json")
    private val lock = Mutex()
    private val ser = ListSerializer(RunDto.serializer())

    private fun readAll(): MutableList<RunDto> =
        AtomicFile.read(file)?.let { runCatching { HearthJson.decodeFromString(ser, it) }.getOrNull() }?.toMutableList() ?: mutableListOf()

    override suspend fun save(run: SceneRunState) = lock.withLock {
        withContext(Dispatchers.IO) {
            val all = readAll().filterNot { it.runId == run.runId }.toMutableList()
            all += RunDto(run.runId, run.sceneId, run.sceneName, run.steps.map { StepDto(it.label, it.status.name, it.detail, it.depth) }, run.finished, run.cancelled, run.startedMs)
            AtomicFile.write(file, HearthJson.encodeToString(ser, all.takeLast(10)))
        }
    }

    override suspend fun unfinished(): List<SceneRunState> = lock.withLock {
        withContext(Dispatchers.IO) {
            readAll().filter { !it.finished }.map { d ->
                SceneRunState(d.runId, d.sceneId, d.sceneName, d.steps.map { StepRun(it.label, runCatching { StepStatus.valueOf(it.status) }.getOrDefault(StepStatus.PENDING), it.detail, it.depth) }, d.finished, d.cancelled, d.startedMs)
            }
        }
    }

    override suspend fun clear(runId: String) = lock.withLock {
        withContext(Dispatchers.IO) { AtomicFile.write(file, HearthJson.encodeToString(ser, readAll().filterNot { it.runId == runId })) }
    }
}
