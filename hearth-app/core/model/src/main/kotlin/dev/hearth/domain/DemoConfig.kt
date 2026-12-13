package dev.hearth.domain

import dev.hearth.model.WidgetSlot
import dev.hearth.model.WidgetKind
import dev.hearth.model.HomeLayout
import dev.hearth.model.ActionAuth
import dev.hearth.model.AlertLevel
import dev.hearth.model.Automation
import dev.hearth.model.AutomationAction
import dev.hearth.model.Condition
import dev.hearth.model.Confirm
import dev.hearth.model.CustomAction
import dev.hearth.model.Device
import dev.hearth.model.DeviceCommand
import dev.hearth.model.DeviceSource
import dev.hearth.model.DeviceType
import dev.hearth.model.HearthConfig
import dev.hearth.model.HttpMethod
import dev.hearth.model.LaunchItem
import dev.hearth.model.LaunchKind
import dev.hearth.model.Monitor
import dev.hearth.model.PcPowerAction
import dev.hearth.model.Requirement
import dev.hearth.model.Room
import dev.hearth.model.Scene
import dev.hearth.model.SceneButton
import dev.hearth.model.Schedule
import dev.hearth.model.SecretRef
import dev.hearth.model.Service
import dev.hearth.model.ServiceKind
import dev.hearth.model.Step
import dev.hearth.model.SunEvent
import dev.hearth.model.Tint
import dev.hearth.model.Trigger

/** Sample home used by demo mode. Shaped like Hiếu's real setup: Tuya switches, Xiaomi fan and purifier, a Tuya IR AC. */
object DemoConfig {
    val config: HearthConfig by lazy { build() }

    private fun build(): HearthConfig {
        val rooms = listOf(
            Room("desk", "Bàn làm việc", "monitor"),
            Room("living", "Phòng khách", "sofa"),
            Room("bedroom", "Phòng ngủ", "bed"),
            Room("kitchen", "Bếp", "utensils"),
            Room("outside", "Ngoài trời", "trees"),
        )
        fun ha(e: String) = DeviceSource.Ha(e)
        val devices = listOf(
            Device("desk_lamp", "Đèn bàn", "desk", DeviceType.LIGHT, ha("light.desk_lamp"), favourite = true),
            Device("desk_strip", "LED màn hình", "desk", DeviceType.STRIP, ha("light.wled_desk"), favourite = true),
            Device("speaker_plug", "Ổ cắm loa", "desk", DeviceType.PLUG, ha("switch.speaker_plug")),
            Device("desk_climate", "Nhiệt độ bàn", "desk", DeviceType.SENSOR, ha("sensor.desk_temperature")),
            Device("living_light", "Đèn trần", "living", DeviceType.LIGHT, ha("switch.living_light"), favourite = true),
            Device("tv_strip", "LED tivi", "living", DeviceType.STRIP, ha("light.wled_tv")),
            Device("living_ac", "Máy lạnh phòng khách", "living", DeviceType.SCENE_BUTTON, ha("scene.ac_living"), favourite = true,
                buttons = listOf(SceneButton("Mát 25°", "scene.ac_living_cool_25"), SceneButton("Mát 27°", "scene.ac_living_cool_27"), SceneButton("Tắt", "scene.ac_living_off"))),
            Device("purifier", "Lọc không khí", "living", DeviceType.PURIFIER, ha("fan.xiaomi_purifier"), favourite = true),
            Device("bedroom_fan", "Quạt đứng", "bedroom", DeviceType.FAN, ha("fan.xiaomi_fan"), favourite = true),
            Device("bedside", "Đèn ngủ", "bedroom", DeviceType.LIGHT, ha("switch.bedside")),
            Device("bedroom_ac", "Máy lạnh phòng ngủ", "bedroom", DeviceType.CLIMATE, ha("climate.bedroom")),
            Device("kettle", "Ổ cắm ấm đun", "kitchen", DeviceType.PLUG, ha("switch.kettle")),
            Device("cabinet", "Đèn tủ bếp", "kitchen", DeviceType.STRIP, ha("light.wled_kitchen")),
            Device("porch", "Đèn cổng", "outside", DeviceType.LIGHT, ha("switch.porch"), favourite = true),
            Device("front_cam", "Camera cổng", "outside", DeviceType.CAMERA, ha("camera.front_door")),
            Device("garage_cam", "Camera nhà xe", "outside", DeviceType.CAMERA, ha("camera.garage")),
        )
        val launch = listOf(
            LaunchItem("vscode", "VS Code", LaunchKind.APP, "code", Tint.SKY, pinned = true),
            LaunchItem("steam", "Steam", LaunchKind.APP, "gamepad", Tint.SKY, pinned = true),
            LaunchItem("chrome", "Chrome", LaunchKind.APP, "globe", Tint.SKY),
            LaunchItem("spotify", "Spotify", LaunchKind.APP, "music", Tint.MINT, pinned = true),
            LaunchItem("discord", "Discord", LaunchKind.APP, "message", Tint.SKY),
            LaunchItem("obs", "OBS Studio", LaunchKind.APP, "video", Tint.SKY),
            LaunchItem("terminal", "Terminal", LaunchKind.APP, "terminal", Tint.MINT),
            LaunchItem("notion", "Notion", LaunchKind.APP, "file-text", Tint.SKY),
            LaunchItem("youtube", "YouTube", LaunchKind.URL, "play", Tint.SKY),
            LaunchItem("github", "GitHub", LaunchKind.URL, "git-branch", Tint.SKY),
            LaunchItem("ha_dash", "HA dashboard", LaunchKind.URL, "home", Tint.SKY),
            LaunchItem("n8n_ui", "n8n editor", LaunchKind.URL, "workflow", Tint.MINT, pinned = true),
            LaunchItem("dev_env", "start-dev-env.ps1", LaunchKind.SCRIPT, "terminal", Tint.AMBER),
            LaunchItem("backup_photos", "backup-photos.ps1", LaunchKind.SCRIPT, "upload", Tint.AMBER),
            LaunchItem("clean_temp", "clean-temp.bat", LaunchKind.SCRIPT, "trash", Tint.AMBER),
            LaunchItem("gpu_profile", "gpu-oc-profile.ps1", LaunchKind.SCRIPT, "cpu", Tint.AMBER),
        )
        val weekdays = (1..5).toSet()
        val scenes = listOf(
            Scene("work", "Làm việc", "briefcase", Tint.SKY, listOf(
                Step.PcPower(PcPowerAction.ON),
                Step.DeviceSet("desk_lamp", DeviceCommand.Brightness(100)),
                Step.DeviceSet("desk_strip", DeviceCommand.Power(true)),
                Step.OpenOnPc("vscode"), Step.OpenOnPc("chrome"),
                Step.PcVolume(30),
            ), Schedule(true, 8 * 60 + 30, weekdays)),
            Scene("game", "Chơi game", "gamepad", Tint.MINT, listOf(
                Step.PcPower(PcPowerAction.ON),
                Step.DeviceSet("desk_lamp", DeviceCommand.Power(false)),
                Step.DeviceSet("desk_strip", DeviceCommand.Effect("Rainbow")),
                Step.Delay(2), Step.OpenOnPc("steam"), Step.OpenOnPc("discord"),
                Step.PcVolume(70),
            ), Schedule(false, 20 * 60, setOf(5, 6))),
            Scene("movie", "Xem phim", "film", Tint.AMBER, listOf(
                Step.DeviceSet("living_light", DeviceCommand.Power(false)),
                Step.DeviceSet("tv_strip", DeviceCommand.Power(true)),
                Step.DeviceSet("living_ac", DeviceCommand.Press("Mát 25°")),
                Step.OpenOnPc("youtube"),
                Step.TabletBrightness(15),
            ), Schedule(false, 21 * 60, setOf(6), sun = null), conditions = listOf(Condition.TimeBetween(17 * 60, 2 * 60))),
            Scene("night", "Đi ngủ", "moon", Tint.SKY, listOf(
                Step.PcPower(PcPowerAction.SLEEP),
                Step.DeviceSet("desk_lamp", DeviceCommand.Power(false)),
                Step.DeviceSet("desk_strip", DeviceCommand.Power(false)),
                Step.DeviceSet("living_light", DeviceCommand.Power(false)),
                Step.DeviceSet("bedside", DeviceCommand.Power(true)),
                Step.Delay(3),
                Step.DeviceSet("bedside", DeviceCommand.Power(false)),
                Step.TabletBrightness(10),
            ), Schedule(true, 23 * 60 + 30)),
            Scene("away", "Ra ngoài", "door", Tint.MINT, listOf(
                Step.PcPower(PcPowerAction.SLEEP),
                Step.DeviceSet("desk_lamp", DeviceCommand.Power(false)),
                Step.DeviceSet("living_light", DeviceCommand.Power(false)),
                Step.DeviceSet("living_ac", DeviceCommand.Press("Tắt")),
                Step.DeviceSet("speaker_plug", DeviceCommand.Power(false)),
                Step.RunAction("arm_cams"),
            )),
        )
        val automations = listOf(
            Automation("a_porch", "Bật đèn cổng khi hoàng hôn", trigger = Trigger.Sun(SunEvent.SUNSET),
                action = AutomationAction.RunSteps(listOf(Step.DeviceSet("porch", DeviceCommand.Power(true))))),
            Automation("a_service", "Báo khi dịch vụ sập", trigger = Trigger.ServiceDown("jellyfin"),
                action = AutomationAction.Alert("Jellyfin không phản hồi", AlertLevel.ERROR)),
            Automation("a_pc_off", "Tắt LED khi PC tắt", trigger = Trigger.PcPowerChanged(false),
                action = AutomationAction.RunSteps(listOf(Step.DeviceSet("desk_strip", DeviceCommand.Power(false))))),
            Automation("a_net", "Báo khi mất mạng", enabled = false, trigger = Trigger.InternetDown(2),
                action = AutomationAction.Alert("Mất kết nối internet", AlertLevel.WARN)),
        )
        val actions = listOf(
            CustomAction("backup_now", "Sao lưu ngay", "upload", Tint.SKY, HttpMethod.POST, "https://n8n.home.lan/webhook/backup-run",
                mapOf("Content-Type" to "application/json"), ActionAuth.Bearer(SecretRef("n8n_secret")),
                "{\n  \"target\": \"nas-01\",\n  \"mode\": \"incremental\"\n}", Confirm.ASK, "Đã bắt đầu sao lưu", "n8n không phản hồi", setOf(Requirement.INTERNET)),
            CustomAction("restart_jellyfin", "Khởi động lại Jellyfin", "rotate-ccw", Tint.AMBER, HttpMethod.POST,
                "http://nas-01:9000/api/endpoints/1/docker/containers/jellyfin/restart", emptyMap(),
                ActionAuth.ApiKeyHeader("X-API-Key", SecretRef("portainer_key")), null, Confirm.HOLD_1S,
                "Jellyfin đang khởi động lại", "Không gọi được Portainer", setOf(Requirement.TAILSCALE)),
            CustomAction("arm_cams", "Bật canh camera", "shield", Tint.MINT, HttpMethod.POST,
                "http://homeassistant.local:8123/api/services/alarm_control_panel/alarm_arm_away",
                mapOf("Content-Type" to "application/json"), ActionAuth.Bearer(SecretRef("ha_token")),
                "{ \"entity_id\": \"alarm_control_panel.home\" }", Confirm.ASK, "Đã bật canh, chế độ vắng nhà", "Home Assistant từ chối"),
            CustomAction("pause_adguard", "Tạm tắt chặn quảng cáo 10 phút", "shield-off", Tint.AMBER, HttpMethod.POST,
                "http://adguard.lan/control/protection", mapOf("Content-Type" to "application/json"),
                ActionAuth.Basic("admin", SecretRef("adguard_admin")), "{ \"enabled\": false, \"duration\": 600000 }",
                Confirm.NONE, "Đã tạm tắt 10 phút", "Không gọi được AdGuard"),
            CustomAction("rescan_photos", "Quét lại ảnh", "refresh-cw", Tint.AMBER, HttpMethod.POST,
                "http://nas-01.lan:8384/rest/db/scan?folder=photos", emptyMap(),
                ActionAuth.ApiKeyHeader("X-API-Key", SecretRef("syncthing_key")), null, Confirm.NONE, "Đã xếp lịch quét", "Không gọi được Syncthing"),
            CustomAction("ping_phone", "Gọi điện thoại", "send", Tint.SKY, HttpMethod.POST, "https://n8n.home.lan/webhook/notify",
                mapOf("Content-Type" to "application/json"), ActionAuth.None, "{ \"title\": \"Hearth\", \"body\": \"Ra bàn đi\" }",
                Confirm.NONE, "Đã gửi thông báo", "Gửi thất bại", setOf(Requirement.INTERNET)),
        )
        val services = listOf(
            Service("ha", "Home Assistant", ServiceKind.HOME_ASSISTANT, "http://homeassistant.local:8123", icon = "home"),
            Service("adguard", "AdGuard Home", ServiceKind.ADGUARD, "http://adguard.lan", ActionAuth.Basic("admin", SecretRef("adguard_admin")), "shield"),
            Service("syncthing", "Syncthing", ServiceKind.SYNCTHING, "http://nas-01.lan:8384", ActionAuth.ApiKeyHeader("X-API-Key", SecretRef("syncthing_key")), "refresh-cw"),
            Service("portainer", "Portainer", ServiceKind.PORTAINER, "http://nas-01:9000", ActionAuth.ApiKeyHeader("X-API-Key", SecretRef("portainer_key")), "box"),
            Service("n8n", "n8n", ServiceKind.N8N, "https://n8n.home.lan", icon = "workflow"),
            Service("jellyfin", "Jellyfin", ServiceKind.JELLYFIN, "http://nas-01.lan:8096", icon = "film"),
        )
        val monitors = listOf(
            Monitor("blog", "Blog", "https://blog.example.net/health"),
            Monitor("weather_api", "Weather API", "https://api.open-meteo.com/v1/forecast?latitude=10.8&longitude=106.7&current=temperature_2m", intervalSec = 300),
        )
        return HearthConfig(
            home = HomeLayout().with(10, WidgetSlot(WidgetKind.NOTE, "Thay pin cảm biến phòng ngủ\nHẹn vệ sinh máy lạnh trước Tết")),
            rooms = rooms, devices = devices, scenes = scenes, automations = automations, actions = actions,
            services = services, monitors = monitors, launch = launch,
        )
    }
}
