package app.alarmswitch.ui

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationManager
import android.app.NotificationManager.INTERRUPTION_FILTER_NONE
import android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY
import android.app.NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/** Settings on this phone that would keep an alarm from being heard or stopped. */
internal enum class Problem(val title: String, val why: String, val fix: String, val fine: String) {
    NOTIFICATIONS(
        "Notifications are off", "A ringing alarm would have no Stop button.", "Allow",
        "Notifications are allowed",
    ),
    FULL_SCREEN(
        "Alarms can't fill the screen", "They would ring behind the lock screen.", "Open settings",
        "Alarms can fill the lock screen",
    ),
    SILENCED(
        "Do Not Disturb is blocking alarms", "Allow alarms there, or they will be silent.", "Open settings",
        "Do Not Disturb lets alarms through",
    ),
    RESTRICTED(
        "Battery use is set to Restricted", "Android could cut an alarm off halfway.", "Open settings",
        "Battery saving leaves alarms alone",
    ),
}

internal fun Context.problems(): List<Problem> = buildList {
    val notifications = getSystemService(NotificationManager::class.java)
    if (!notifications.areNotificationsEnabled()) add(Problem.NOTIFICATIONS)
    if (!notifications.canUseFullScreenIntent()) add(Problem.FULL_SCREEN)
    if (notifications.silencesAlarms()) add(Problem.SILENCED)
    if (getSystemService(ActivityManager::class.java).isBackgroundRestricted) add(Problem.RESTRICTED)
}

private fun NotificationManager.silencesAlarms() = when (currentInterruptionFilter) {
    INTERRUPTION_FILTER_NONE -> true
    INTERRUPTION_FILTER_PRIORITY ->
        consolidatedNotificationPolicy.priorityCategories and PRIORITY_CATEGORY_ALARMS == 0
    else -> false
}

/** Looks again each time the app comes back to the front, for example from a settings page. */
@Composable
internal fun <T> rememberOnReturn(look: Context.() -> T): T {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var visits by remember { mutableIntStateOf(0) }
    LaunchedEffect(owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { visits++ } }
    return remember(visits) { context.look() }
}

/** Asks for notifications, or opens their settings once Android no longer shows the question. */
@Composable
internal fun rememberNotificationRequest(): () -> Unit {
    val context = LocalContext.current
    val asked = remember { longArrayOf(0) }
    val launcher = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        // An answer faster than anyone can read means that Android did not show the question.
        val unseen = System.currentTimeMillis() - asked[0] < 400
        if (!granted && unseen) context.open(notificationSettings(context))
    }
    return {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            if (!context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) {
                context.open(notificationSettings(context))
            }
        } else {
            asked[0] = System.currentTimeMillis()
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

private fun notificationSettings(context: Context) =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

/** Opens the settings page for a problem. Notifications have their own question, see above. */
internal fun Context.fix(problem: Problem) {
    val self = Uri.fromParts("package", packageName, null)
    open(
        when (problem) {
            Problem.NOTIFICATIONS -> notificationSettings(this)
            Problem.FULL_SCREEN -> Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, self)
            Problem.SILENCED -> Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)
            Problem.RESTRICTED -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, self)
        },
    )
}

internal fun Context.openClockApp() = open(Intent(AlarmClock.ACTION_SHOW_ALARMS))

internal fun Context.openHomeScreen() =
    open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

internal fun Context.open(page: Intent) {
    try {
        startActivity(page)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, "This phone has no page for that", Toast.LENGTH_SHORT).show()
    }
}
