package dev.hearth.app

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import kotlinx.coroutines.runBlocking

class HearthApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        val demo = runBlocking { dev.hearth.data.AppPrefs(this@HearthApp).demoModeNow() }
        graph = AppGraph(this, demo)
    }

    /** Switching between demo and real data rebuilds everything, so the app restarts itself. */
    fun restart() {
        val intent = packageManager.getLaunchIntentForPackage(packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(intent)
        Runtime.getRuntime().exit(0)
    }
}

val Context.graph: AppGraph get() = (applicationContext as HearthApp).graph

/** Keeps connections and automations running while the panel is on, even behind the screensaver. */
class HearthService : LifecycleService() {
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Hearth", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle("Hearth")
            .setContentText("Đang kết nối nhà và PC")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        graph.updates.start()
    }

    companion object {
        private const val CHANNEL = "hearth_running"
        fun start(context: Context) = runCatching { context.startForegroundService(Intent(context, HearthService::class.java)) }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            HearthService.start(context)
            if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) UpdatedNotice.show(context)
        }
    }
}

/** Android only lets the app come back by itself when it is the home screen. Otherwise this brings the user back after an update. */
object UpdatedNotice {
    private const val CHANNEL = "hearth_updated"
    private const val ID = 2

    fun show(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val vi = context.graph.config.config.value.tablet.language == dev.hearth.model.Language.VI
        nm.createNotificationChannel(NotificationChannel(CHANNEL, if (vi) "Cập nhật" else "Updates", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(ID, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(if (vi) "Hearth đã cập nhật" else "Hearth was updated")
            .setContentText(if (vi) "Chạm để mở lại" else "Tap to open it again")
            .setContentIntent(open).setAutoCancel(true).build())
    }

    fun clear(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)
}

/** Device admin. Becomes Device Owner with `adb shell dpm set-device-owner dev.hearth/.app.HearthAdmin`. */
class HearthAdmin : DeviceAdminReceiver()

object Kiosk {
    fun admin(context: Context) = ComponentName(context, HearthAdmin::class.java)
    fun isOwner(context: Context) = context.getSystemService(DevicePolicyManager::class.java)?.isDeviceOwnerApp(context.packageName) == true

    /** As Device Owner: allow lock task for this app and keep the screen on while charging. */
    fun prepare(context: Context) {
        if (!isOwner(context)) return
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return
        runCatching {
            dpm.setLockTaskPackages(admin(context), arrayOf(context.packageName))
            dpm.setLockTaskFeatures(admin(context), DevicePolicyManager.LOCK_TASK_FEATURE_NONE)
        }
    }

    /** Gives up Device Owner, so the tablet works normally again and the app can be uninstalled. */
    fun release(context: Context) {
        if (!isOwner(context)) return
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return
        runCatching {
            dpm.setLockTaskPackages(admin(context), emptyArray())
            @Suppress("DEPRECATION") dpm.clearDeviceOwnerApp(context.packageName)
        }
    }
}
