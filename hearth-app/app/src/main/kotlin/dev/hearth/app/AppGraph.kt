package dev.hearth.app

import android.content.Context
import dev.hearth.data.AppPrefs
import dev.hearth.data.BackupManager
import dev.hearth.data.FileAlertCenter
import dev.hearth.data.FileConfigRepository
import dev.hearth.data.FileSceneRunStore
import dev.hearth.data.HearthDb
import dev.hearth.data.RoomMonitorHistory
import dev.hearth.data.TinkSecretVault
import dev.hearth.domain.ActionRunner
import dev.hearth.domain.AlertCenter
import dev.hearth.domain.AutomationEngine
import dev.hearth.domain.ConfigRepository
import dev.hearth.domain.HomeRepository
import dev.hearth.domain.NetworkRepository
import dev.hearth.domain.PcRepository
import dev.hearth.domain.SceneEngine
import dev.hearth.domain.SecretVault
import dev.hearth.domain.WeatherRepository
import dev.hearth.domain.fake.FakeActionRunner
import dev.hearth.domain.fake.FakeHomeRepository
import dev.hearth.domain.fake.FakeNetworkRepository
import dev.hearth.domain.fake.FakePcRepository
import dev.hearth.domain.fake.FakeWeatherRepository
import dev.hearth.domain.fake.InMemoryAlertCenter
import dev.hearth.domain.fake.InMemoryConfigRepository
import dev.hearth.domain.fake.InMemorySecretVault
import dev.hearth.domain.DemoConfig
import dev.hearth.domain.InMemoryMonitorHistory
import dev.hearth.domain.InMemorySceneRunStore
import dev.hearth.integrations.Backoff
import dev.hearth.integrations.Http
import dev.hearth.integrations.HttpActionRunner
import dev.hearth.integrations.OpenMeteoWeather
import dev.hearth.integrations.ha.HaClient
import dev.hearth.integrations.ha.HaHomeRepository
import dev.hearth.integrations.net.RealNetworkRepository
import dev.hearth.integrations.net.ServiceProbe
import dev.hearth.integrations.net.SpeedTest
import dev.hearth.integrations.pc.BlynkClient
import dev.hearth.integrations.pc.RealPcRepository
import dev.hearth.model.DeviceSource
import dev.hearth.model.HearthConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Wires everything together. In demo mode every repository is a fake, so the app works
 * with nothing set up. In real mode the same screens talk to Home Assistant, Blynk and the PC agent.
 */
class AppGraph(private val context: Context, val demo: Boolean) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs = AppPrefs(context)
    val env = TabletEnv(context, scope)

    val config: ConfigRepository
    val vault: SecretVault
    val alerts: AlertCenter
    val pc: PcRepository
    val home: HomeRepository
    val network: NetworkRepository
    val actions: ActionRunner
    val weather: WeatherRepository
    val calendar: dev.hearth.domain.CalendarRepository
    val scenes: SceneEngine
    val automations: AutomationEngine
    val backup: BackupManager
    val updates: AppUpdates
    /** Whether the last change made by hand has reached the disk. */
    val saves: dev.hearth.domain.SaveTracker

    private val _haSnapshot = MutableStateFlow<(suspend (String) -> ByteArray?)?>(null)
    /** Camera snapshots: real HA in real mode, nothing in demo mode. */
    val snapshot: StateFlow<(suspend (String) -> ByteArray?)?> = _haSnapshot.asStateFlow()

    /** Reads Home Assistant's entity list: the real one in real mode, a sample in demo mode. */
    private var haStates: suspend () -> Pair<List<dev.hearth.integrations.ha.HaState>, dev.hearth.integrations.ha.HaRegistry> = { dev.hearth.integrations.ha.DemoHaStates.run { list to registry } }

    /** Home Assistant entities that could be added as tiles and aren't in a room yet. */
    suspend fun haCandidates(): List<dev.hearth.integrations.ha.HaEntity> =
        haStates().let { (states, registry) -> dev.hearth.integrations.ha.HaImport.candidates(states, config.config.value.devices, registry) }

    init {
        if (demo) {
            val cfg = InMemoryConfigRepository(DemoConfig.config)
            config = cfg
            vault = InMemorySecretVault()
            alerts = InMemoryAlertCenter().also { DemoSeed.seed(it) }
            pc = FakePcRepository(scope, { cfg.config.value.launch.associate { it.id to it.name } })
            home = FakeHomeRepository { cfg.config.value }
            network = FakeNetworkRepository(scope) { cfg.config.value }
            actions = FakeActionRunner()
            weather = FakeWeatherRepository()
            calendar = dev.hearth.domain.fake.FakeCalendarRepository()
            scenes = SceneEngine(scope, config, pc, home, network, actions, env.tabletControl, alerts, InMemorySceneRunStore(), ViStepLabeler { config.config.value })
        } else {
            val fileCfg = FileConfigRepository(context, scope) { HearthConfig() }
            config = fileCfg
            vault = TinkSecretVault(context)
            alerts = FileAlertCenter(context, scope)
            fileCfg.damaged?.let { bad ->
                val vi = fileCfg.config.value.tablet.language == dev.hearth.model.Language.VI
                alerts.raise(if (vi) "Không đọc được cấu hình cũ" else "The old setup couldn't be read", dev.hearth.model.AlertLevel.ERROR, if (vi) "File cũ được giữ lại với tên ${bad.name}. Nhập lại bản sao lưu ở Tablet, trang Bảo mật." else "It was kept as ${bad.name}. Import a backup in Tablet, on the Security page.")
            }
            val http = Http.client()
            val policy = { Backoff(config.config.value.tablet.reconnect) }
            val haClient = HaClient(http, { config.config.value.connections.haUrl }, { vault.get(config.config.value.connections.haToken.name) })
            calendar = dev.hearth.integrations.ha.HaCalendarRepository(haClient)
            val ha = HaHomeRepository(
                scope,
                haClient,
                config, vault, policy,
            )
            home = ha
            _haSnapshot.value = { id -> ha.snapshot(id) }
            haStates = { ha.entities() }
            val blynk = BlynkClient(http, { config.config.value.connections.blynkServer }, { vault.get(config.config.value.connections.blynkToken.name) })
            val realPc = RealPcRepository(scope, config, vault, blynk, env.atHome, { plugWatts() }, policy) { p, mac ->
                // Home Assistant knows its own network; only an address someone changed is passed on.
                val plain = dev.hearth.model.PcConfig()
                haClient.wake(mac, p.wolBroadcast.takeIf { it != plain.wolBroadcast }, p.wolPort.takeIf { it != plain.wolPort })
            }
            pc = realPc
            val history = RoomMonitorHistory(HearthDb.create(context).monitors())
            val net = RealNetworkRepository(scope, config, ServiceProbe(http, vault), SpeedTest(Http.client(60_000)), history, alerts, env.atHome, env.wifiName) { realPc.tailscalePeers() }
            network = net
            actions = HttpActionRunner(http, vault)
            weather = OpenMeteoWeather(http, config)
            scenes = SceneEngine(scope, config, pc, home, network, actions, env.tabletControl, alerts, FileSceneRunStore(context), ViStepLabeler { config.config.value })
            ha.start(); realPc.start(); net.start()
        }
        automations = AutomationEngine(scope, config, pc, home, network, scenes, alerts, env.lastInteractionMs, battery = env.battery)
        saves = dev.hearth.domain.SaveTracker(config)
        backup = BackupManager(config, saves)
        updates = AppUpdates(context, scope, pc, alerts, prefs, { config.config.value.tablet.language })
        env.start { config.config.value }
        if (!demo) {
            scope.launch { while (true) { kotlinx.coroutines.delay(if (calendar.state.value.stale) CALENDAR_RETRY_MS else CALENDAR_EVERY_MS); calendar.refresh() } }
            // At start, after a new token and after an outage, without waiting for the next round.
            scope.launch { home.link.collect { if (it == dev.hearth.model.Link.CONNECTED) calendar.refresh() } }
        }
        scope.launch {
            scenes.recover()
            automations.start()
            weather.refresh()
        }
    }

    /** The app is on screen again. */
    fun onForeground() { scope.launch { calendar.refresh() } }

    private companion object { const val CALENDAR_EVERY_MS = 5 * 60_000L; const val CALENDAR_RETRY_MS = 60_000L }

    /** Smart-plug watts for the PC, if a plug power sensor is set. Matched by Home Assistant's naming convention. */
    private fun plugWatts(): Double? {
        val entity = config.config.value.pc.plugPowerEntity ?: return null
        val base = entity.substringAfter('.').removeSuffix("_power")
        val dev = config.config.value.devices.firstOrNull { (it.source as? DeviceSource.Ha)?.entityId?.substringAfter('.') == base } ?: return null
        return home.devices.value[dev.id]?.powerW
    }
}
