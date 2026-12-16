package dev.hearth.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import dev.hearth.domain.AlertCenter
import dev.hearth.domain.TabletControl
import dev.hearth.domain.fake.InMemoryAlertCenter
import dev.hearth.model.ActivityEntry
import dev.hearth.model.Alert
import dev.hearth.model.AlertLevel
import dev.hearth.model.Battery
import dev.hearth.model.HearthConfig
import dev.hearth.model.Step
import dev.hearth.model.DeviceCommand
import dev.hearth.domain.StepLabeler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * What the tablet knows about itself: Wi-Fi name (so it knows it's at home), last touch,
 * and the screen brightness the schedule or a scene asks for.
 */
class TabletEnv(private val context: Context, private val scope: CoroutineScope) {
    private val _wifi = MutableStateFlow<String?>(null)
    val wifiName: StateFlow<String?> = _wifi.asStateFlow()
    private val _atHome = MutableStateFlow(true)
    val atHome: StateFlow<Boolean> = _atHome.asStateFlow()
    private val _lastTouch = MutableStateFlow(System.currentTimeMillis())
    val lastInteractionMs: StateFlow<Long> = _lastTouch.asStateFlow()

    /** Brightness 1..100 the window should use, or null to leave it to the system. */
    private val _brightness = MutableStateFlow<Int?>(null)
    val brightness: StateFlow<Int?> = _brightness.asStateFlow()
    private var manualUntil = 0L

    /** The tablet's own battery, for the rest screen. Null until Android first reports it. */
    private val _battery = MutableStateFlow<Battery?>(null)
    val battery: StateFlow<Battery?> = _battery.asStateFlow()

    val tabletControl = object : TabletControl {
        override fun setBrightness(percent: Int) {
            _brightness.value = percent.coerceIn(1, 100)
            manualUntil = System.currentTimeMillis() + 60 * 60_000L
        }
    }

    fun touched() { _lastTouch.value = System.currentTimeMillis() }

    fun start(config: () -> HearthConfig) {
        watchWifi(config)
        watchBattery()
        scope.launch {
            while (isActive) {
                val b = config().tablet.brightness
                if (b.enabled && System.currentTimeMillis() > manualUntil) {
                    val m = LocalTime.now().let { it.hour * 60 + it.minute }
                    _brightness.value = when {
                        m >= b.nightStartMinute || m < b.dayStartMinute -> b.night
                        m >= b.eveningStartMinute -> b.evening
                        else -> b.day
                    }
                } else if (!b.enabled && System.currentTimeMillis() > manualUntil) _brightness.value = null
                delay(30_000)
            }
        }
    }

    private fun watchBattery() {
        fun read(i: Intent) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            if (level >= 0) _battery.value = Battery(level * 100 / scale, status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
        }
        val receiver = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = read(i) }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        // A system broadcast, so it is the same with either flag; Android 13 and later just want one given.
        val sticky = runCatching {
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED) else context.registerReceiver(receiver, filter)
        }.getOrNull()
        sticky?.let(::read)
    }

    private fun watchWifi(config: () -> HearthConfig) {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val info = caps.transportInfo as? WifiInfo
                val ssid = info?.ssid?.trim('"')?.takeUnless { it == "<unknown ssid>" || it.isBlank() }
                _wifi.value = ssid
                val homes = config().connections.homeSsids
                // With no home Wi-Fi names set, any Wi-Fi counts as home.
                _atHome.value = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && (homes.isEmpty() || ssid == null || ssid in homes)
            }
            override fun onLost(network: Network) { _wifi.value = null; _atHome.value = false }
        }
        runCatching {
            cm.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb)
        }
    }
}

/** Vietnamese labels for scene steps. */
class ViStepLabeler(private val cfg: () -> HearthConfig) : StepLabeler {
    override fun answer(step: Step.If, held: Boolean) = (if (held) "Đúng: " else "Không đúng: ") + dev.hearth.domain.ConditionWords.all(step.conditions, cfg(), dev.hearth.model.Language.VI)

    override fun label(step: Step): String = when (step) {
        is Step.PcPower -> when (step.action) {
            dev.hearth.model.PcPowerAction.ON -> "Bật PC"
            dev.hearth.model.PcPowerAction.SHUTDOWN -> "Tắt PC"
            dev.hearth.model.PcPowerAction.RESTART -> "Khởi động lại PC"
            dev.hearth.model.PcPowerAction.SLEEP -> "Cho PC ngủ"
            dev.hearth.model.PcPowerAction.LOCK -> "Khóa PC"
            dev.hearth.model.PcPowerAction.SCREEN_OFF -> "Tắt màn hình PC"
        }
        is Step.DeviceSet -> "${cfg().device(step.deviceId)?.name ?: step.deviceId}: ${describe(step.command, cfg().device(step.deviceId)?.type == dev.hearth.model.DeviceType.CLIMATE)}"
        is Step.OpenOnPc -> "Mở ${cfg().launch.firstOrNull { it.id == step.launchId }?.name ?: step.launchId}"
        is Step.OpenApp -> "Mở ${step.name}"
        is Step.CloseApp -> "Đóng ${step.name}"
        is Step.OpenLink -> "Mở link ${step.url.substringAfter("://").removePrefix("www.").trimEnd('/')}"
        is Step.PcKeys -> "Nhấn ${step.combo} trên PC"
        is Step.PcText -> "Gõ “${step.text}” trên PC"
        is Step.PcMedia -> when (step.cmd) {
            dev.hearth.domain.MediaCmd.PLAY_PAUSE -> "Phát hoặc dừng nhạc"
            dev.hearth.domain.MediaCmd.NEXT -> "Bài tiếp theo"
            dev.hearth.domain.MediaCmd.PREV -> "Bài trước"
            dev.hearth.domain.MediaCmd.STOP -> "Dừng nhạc"
        }
        is Step.HaRun -> if (step.message != null) "Nhắn ${step.name}: ${step.message}" else "Chạy ${step.name}"
        is Step.Notice -> "Báo “${step.text}”"
        is Step.RunAction -> cfg().action(step.actionId)?.name ?: step.actionId
        is Step.Delay -> "Chờ ${step.seconds} giây"
        is Step.PcVolume -> "Âm lượng PC ${step.level}%"
        is Step.TabletBrightness -> "Độ sáng tablet ${step.percent}%"
        is Step.If -> "Nếu ${dev.hearth.domain.ConditionWords.all(step.conditions, cfg(), dev.hearth.model.Language.VI)}"
    }

    private fun describe(c: DeviceCommand, ac: Boolean) = when (c) {
        is DeviceCommand.Power -> if (c.on) "bật" else "tắt"
        DeviceCommand.Toggle -> "đảo trạng thái"
        is DeviceCommand.Brightness -> "sáng ${c.percent}%"
        is DeviceCommand.ColorTemp -> "${c.kelvin}K"
        is DeviceCommand.Color -> "đổi màu"
        is DeviceCommand.Effect -> "hiệu ứng ${c.name}"
        is DeviceCommand.Speed -> c.level?.let { "tốc độ số $it" } ?: "tốc độ ${c.percent}%"
        is DeviceCommand.Mode -> if (ac) dev.hearth.domain.DeviceWords.ac(c.name) else "chế độ ${dev.hearth.domain.DeviceWords.mode(c.name, dev.hearth.model.Language.VI).lowercase()}"
        is DeviceCommand.Preset -> "preset ${dev.hearth.domain.DeviceWords.ac(c.name)}"
        is DeviceCommand.FanMode -> "quạt ${dev.hearth.domain.DeviceWords.ac(c.name)}"
        is DeviceCommand.Temperature -> "${c.celsius}°C"
        is DeviceCommand.Press -> c.buttonLabel
        is DeviceCommand.Oscillate -> if (c.on) "bật đảo gió" else "tắt đảo gió"
        is DeviceCommand.Control -> "${dev.hearth.domain.DeviceWords.control(c.name, dev.hearth.model.Language.VI).lowercase()} ${c.valueName ?: dev.hearth.domain.DeviceWords.option(c.value, dev.hearth.model.Language.VI).lowercase()}".trim()
    }
}

/** A few alerts and activity lines so demo mode looks lived-in. */
object DemoSeed {
    fun seed(a: AlertCenter) {
        val now = System.currentTimeMillis()
        (a as? InMemoryAlertCenter)?.seed(
            listOf(
                Alert("d1", "Camera gara mất kết nối", "Không phản hồi từ 14 phút trước", AlertLevel.WARN, now - 14 * 60_000L, source = "garage_cam"),
                Alert("d2", "Sao lưu NAS xong", "412 MB, 3 phút 12 giây", AlertLevel.INFO, now - 2 * 3600_000L, read = true),
            ),
            listOf(
                ActivityEntry("Cảnh Làm việc đã chạy", now - 40 * 60_000L, "wand-sparkles"),
                ActivityEntry("Đèn phòng khách bật", now - 55 * 60_000L, "lightbulb"),
                ActivityEntry("PC đã bật qua Home Assistant", now - 3 * 3600_000L, "power"),
                ActivityEntry("Máy lọc không khí chuyển sang Tự động", now - 4 * 3600_000L, "wind"),
                ActivityEntry("Cảnh Đi ngủ đã chạy", now - 12 * 3600_000L, "moon"),
                ActivityEntry("Camera cổng thấy người", now - 15 * 3600_000L, "scan-face"),
                ActivityEntry("Đèn cổng bật khi hoàng hôn", now - 18 * 3600_000L, "sunset"),
            ),
        )
    }
}
