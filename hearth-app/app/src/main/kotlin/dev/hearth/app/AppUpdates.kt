package dev.hearth.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import dev.hearth.data.AppPrefs
import dev.hearth.domain.AlertCenter
import dev.hearth.domain.PcRepository
import dev.hearth.integrations.BadReleaseException
import dev.hearth.integrations.Http
import dev.hearth.integrations.Release
import dev.hearth.integrations.Releases
import dev.hearth.model.AgentUpdate
import dev.hearth.model.Language
import dev.hearth.model.Link
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

enum class UpdatePhase { IDLE, CHECKING, PC, DOWNLOADING, INSTALLING }

/** [available] and [pc]'s own `available` are set only for something newer than what runs now. */
data class UpdateState(
    val version: String, val available: String? = null, val pc: AgentUpdate? = null,
    val phase: UpdatePhase = UpdatePhase.IDLE, val progress: Float = 0f, val error: String? = null, val checked: Boolean = false,
) {
    val busy get() = phase != UpdatePhase.IDLE
    val any get() = available != null || (pc?.available != null && pc.canInstall)
}

/** Finds newer versions of this app and of the PC's agent, and installs both: the PC first, since installing here ends the app. */
class AppUpdates(
    private val context: Context, private val scope: CoroutineScope, private val pc: PcRepository, private val alerts: AlertCenter,
    private val prefs: AppPrefs, private val language: () -> Language, private val releases: Releases = Releases(Http.client(20 * 60_000L)),
) {
    private val own = context.packageManager.getPackageInfo(context.packageName, 0)
    internal val state = MutableStateFlow(UpdateState(own.versionName ?: "?"))
    private var found: Release? = null
    private var watch: Job? = null
    private var job: Job? = null

    private fun t(vi: String, en: String) = if (language() == Language.VI) vi else en

    /** Looks every few hours and says so once per version. Installing waits for a tap. */
    fun start() {
        if (watch != null) return
        watch = scope.launch {
            delay(30_000)
            while (true) {
                if (!state.value.busy) { look(); tell(); state.update { it.copy(error = null) } }
                delay(EVERY_MS)
            }
        }
    }

    fun check() = run { look() }
    fun install() = run { if (look()) installBoth() }

    private fun run(block: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch {
            try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { fail(e) }
        }
    }

    private fun fail(e: Exception) = fail(
        if (e is BadReleaseException) t("File cập nhật không đúng chữ ký nên không được cài", "The update isn't signed by Hearth, so it wasn't installed")
        else t("Không tải được bản cập nhật. Kiểm tra mạng rồi thử lại", "Couldn't get the update. Check the network and try again"),
    )

    internal fun fail(message: String) = state.update { it.copy(phase = UpdatePhase.IDLE, error = message) }

    /** False when the list couldn't be read. */
    private suspend fun look(): Boolean {
        state.update { it.copy(phase = UpdatePhase.CHECKING, error = null) }
        val agent = if (pc.state.value.agent == Link.CONNECTED) pc.agentUpdate(check = true).getOrNull() ?: AgentUpdate("", canInstall = false) else null
        state.update { it.copy(pc = agent) }
        return try {
            found = releases.latest().takeIf { it.code > own.longVersionCode }
            state.update { it.copy(phase = UpdatePhase.IDLE, available = found?.version, checked = true) }
            true
        } catch (e: CancellationException) { throw e } catch (e: Exception) { fail(e); false }
    }

    private suspend fun tell() {
        val v = found?.version ?: return
        if (prefs.toldAboutUpdate() == v) return
        alerts.raise(t("Có bản Hearth mới: $v", "New Hearth version: $v"), detail = t("Cập nhật ở Tablet, trang Bảo mật.", "Update it in Tablet, on the Security page."))
        prefs.setToldAboutUpdate(v)
    }

    private suspend fun installBoth() {
        val agent = state.value.pc
        if (agent?.available != null && agent.canInstall && !installAgent(agent.version)) return
        val r = found ?: return
        if (!mayInstall()) {
            fail(t("Bật quyền cài ứng dụng cho Hearth trong màn hình vừa mở, rồi bấm Cập nhật lần nữa", "Allow Hearth to install apps on the screen that just opened, then tap Update again"))
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        state.update { it.copy(phase = UpdatePhase.DOWNLOADING, progress = 0f) }
        val apk = File(context.cacheDir, "update/hearth.apk")
        releases.downloadApk(r, apk) { p -> if (p - state.value.progress >= 0.01f || p >= 1f) state.update { it.copy(progress = p) } }
        state.update { it.copy(phase = UpdatePhase.INSTALLING) }
        withContext(Dispatchers.IO) { hand(apk) }
    }

    /** The agent goes away and comes back as the new version, or as the old one when the new one didn't start. */
    private suspend fun installAgent(from: String): Boolean {
        state.update { it.copy(phase = UpdatePhase.PC) }
        pc.installAgentUpdate().onFailure { fail(it.message ?: t("PC không cập nhật được", "The PC couldn't update")); return false }
        var refused: String? = null
        val done = withTimeoutOrNull(AGENT_MS) {
            while (true) {
                delay(2_000)
                pc.state.first { it.agent == Link.CONNECTED }
                val now = pc.agentUpdate().getOrNull() ?: continue
                if (now.version != from) return@withTimeoutOrNull now
                if (now.phase == "failed") { refused = now.error; break }
                // Back as it was: the new one didn't come up and the PC took it out again.
                if (now.phase == "idle") break
            }
            null
        }
        if (done == null) { fail(refused ?: t("PC vẫn ở bản cũ. Xem file log của Hearth Agent", "The PC is still on the old version. See Hearth Agent's log")); return false }
        state.update { it.copy(pc = done) }
        return true
    }

    private fun mayInstall() = Kiosk.isOwner(context) || context.packageManager.canRequestPackageInstalls()

    /** Android checks the signature against the installed app's once more, and keeps all data. */
    private fun hand(apk: File) {
        val installer = context.packageManager.packageInstaller
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        installer.openSession(installer.createSession(params)).use { s ->
            s.openWrite("hearth.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val answer = PendingIntent.getBroadcast(context, 0, Intent(context, InstallReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            s.commit(answer.intentSender)
        }
        apk.delete()
    }

    /** From Android's installer. Nothing comes after a success: this process is gone by then. */
    internal fun answered(intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val ask = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                ask?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> fail(t("Đã hủy cài đặt", "Installing was cancelled"))
            PackageInstaller.STATUS_FAILURE_STORAGE -> fail(t("Tablet hết chỗ trống", "The tablet is out of space"))
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> fail(t("Bản này không cài đè được lên bản đang dùng", "This version can't be installed over the current one"))
            else -> fail(t("Android không cài được bản mới", "Android couldn't install the new version"))
        }
    }

    private companion object { const val EVERY_MS = 6 * 3_600_000L; const val AGENT_MS = 10 * 60_000L }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = context.graph.updates.answered(intent)
}
