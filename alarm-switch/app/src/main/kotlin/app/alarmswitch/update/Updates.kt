package app.alarmswitch.update

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller.SessionParams
import android.net.Uri
import android.provider.Settings
import android.util.Log
import app.alarmswitch.Alarms
import app.alarmswitch.BuildConfig
import app.alarmswitch.Notices
import app.alarmswitch.TAG
import app.alarmswitch.Time
import app.alarmswitch.core.ringing
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** A version that is newer than this one. */
internal data class Release(val code: Long, val name: String, val notes: String)

internal sealed interface Progress {
    /** Nothing newer. [checkedAt] is null until the app has looked for the first time. */
    data class UpToDate(val checkedAt: Instant?) : Progress
    data object Looking : Progress
    data object Unreachable : Progress

    /** Downloaded. It installs itself at the next quiet moment. */
    data class Ready(val release: Release) : Progress
    data class Installing(val release: Release) : Progress
    data class Refused(val release: Release, val why: String) : Progress
}

/**
 * Keeps the app up to date without an app store. New versions are published next to its source
 * code, and Android makes sure that only one signed with this app's own key can replace it.
 */
internal class Updates(private val app: Context, private val source: String = BuildConfig.UPDATES) {
    private val alarms = Alarms.of(app)
    private val oneAtATime = Mutex()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val state = MutableStateFlow<Progress>(Progress.UpToDate(alarms.memory.checkedAt))

    val progress: StateFlow<Progress> = state.asStateFlow()

    /** Android asks once, on a page of its own, whether an app may install new versions. */
    val allowed: Boolean get() = app.packageManager.canRequestPackageInstalls()

    fun askToBeAllowed(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", app.packageName, null))

    fun lookNow() {
        background.launch { look() }
    }

    /** Someone asked for it, so it does not wait for a quiet moment. */
    fun installNow(release: Release) {
        background.launch { install(release) }
    }

    /** Several times a day in the background: finds a new version, and installs it if nobody would notice. */
    suspend fun run() {
        look()
        val ready = state.value as? Progress.Ready ?: return
        if (!allowed) announce(ready.release) else if (isQuiet()) install(ready.release)
    }

    suspend fun look() = exclusively {
        val before = state.value as? Progress.Ready
        if (before == null) state.value = Progress.Looking
        state.value = try {
            val release = newest()
            alarms.memory.checkedAt = Time.now()
            if (release.code > BuildConfig.VERSION_CODE) {
                download(release)
                Progress.Ready(release)
            } else {
                downloads().forEach(File::delete)
                Progress.UpToDate(alarms.memory.checkedAt)
            }
        } catch (e: IOException) {
            Log.w(TAG, "Could not look for a new version", e)
            before ?: Progress.Unreachable
        }
    }

    /** Android closes the app to replace it. The new version starts when something next needs it. */
    private suspend fun install(release: Release) = exclusively {
        state.value = Progress.Installing(release)
        try {
            hand(download(release))
        } catch (e: IOException) {
            Log.w(TAG, "Could not install ${release.name}", e)
            state.value = Progress.Unreachable
        }
    }

    private fun hand(file: File) {
        val installer = app.packageManager.packageInstaller
        // Any that are left were cut off half way.
        installer.mySessions.forEach { installer.abandonSession(it.sessionId) }
        val params = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setRequireUserAction(SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        installer.openSession(installer.createSession(params)).use { session ->
            session.openWrite("app", 0, file.length()).use { to ->
                file.inputStream().use { it.copyTo(to) }
                session.fsync(to)
            }
            val answer = PendingIntent.getBroadcast(
                app, 0, Intent(app, InstallReceiver::class.java),
                // Mutable, because Android adds its answer.
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(answer.intentSender)
        }
    }

    /** Android wants to hear it from the person holding the phone. */
    fun asked(question: Intent) {
        val release = (state.value as? Progress.Installing)?.release ?: return
        state.value = Progress.Ready(release)
        if (isInUse()) {
            app.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            Notices.updateAsks(app, release.name, question)
        }
    }

    /** The next look starts over, with a fresh download. */
    fun refused(why: String) {
        Log.w(TAG, "Android refused the new version: $why")
        val release = (state.value as? Progress.Installing)?.release ?: return
        downloads().forEach(File::delete)
        state.value = Progress.Refused(release, why)
    }

    /** Until Android lets the app install, somebody has to open it. Said once for each version. */
    private fun announce(release: Release) {
        if (alarms.memory.announced == release.code) return
        alarms.memory.announced = release.code
        Notices.updateWaiting(app, release.name)
    }

    /** No alarm is ringing or near, and nobody is looking at the app. */
    fun isQuiet(): Boolean {
        val now = Time.now()
        val next = alarms.book.value.ringing(now, ZoneId.systemDefault()).firstOrNull()
        return !isInUse() && (next == null || Duration.between(now, next.at) > CLEARANCE)
    }

    private fun isInUse(): Boolean {
        val me = RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        return me.importance <= RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }

    private fun newest(): Release = try {
        val json = JSONObject(open("latest.json").use { it.readBytes().decodeToString() })
        Release(json.getLong("code"), json.getString("name"), json.getString("notes"))
    } catch (e: JSONException) {
        throw IOException("The description of the newest version is damaged", e)
    }

    private fun download(release: Release): File {
        val file = File(app.cacheDir, "update-${release.code}.apk")
        if (isVersion(file, release)) return file
        downloads().forEach(File::delete)
        val part = File(app.cacheDir, "update.part")
        open("alarm-switch.apk").use { from -> part.outputStream().use { from.copyTo(it) } }
        if (!isVersion(part, release)) throw IOException("What was downloaded is not version ${release.name}")
        if (!part.renameTo(file)) throw IOException("Could not keep the download")
        return file
    }

    private fun isVersion(file: File, release: Release): Boolean {
        val found = if (file.exists()) app.packageManager.getPackageArchiveInfo(file.path, 0) else null
        return found != null && found.packageName == app.packageName && found.longVersionCode == release.code
    }

    private fun downloads(): List<File> = app.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("update") }

    private fun open(name: String): InputStream = URL(source + name).openConnection().run {
        connectTimeout = 15_000
        readTimeout = 30_000
        useCaches = false
        getInputStream()
    }

    private suspend fun exclusively(work: () -> Unit) = oneAtATime.withLock { withContext(Dispatchers.IO) { work() } }

    companion object {
        /** Installing takes seconds. This leaves room for a slow phone and an early alarm. */
        private val CLEARANCE: Duration = Duration.ofMinutes(45)

        @Volatile private var instance: Updates? = null

        fun of(context: Context): Updates = instance ?: synchronized(this) {
            instance ?: Updates(context.applicationContext).also { instance = it }
        }
    }
}
