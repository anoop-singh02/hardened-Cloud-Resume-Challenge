package app.alarmswitch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import app.alarmswitch.core.Book
import app.alarmswitch.core.Occurrence
import app.alarmswitch.core.Stretch
import app.alarmswitch.core.Where
import app.alarmswitch.core.asks
import app.alarmswitch.core.face
import app.alarmswitch.core.look
import app.alarmswitch.ring.RingActivity
import app.alarmswitch.ui.MainActivity
import java.time.Duration
import java.time.ZoneId

/** Everything the app says outside its own screens. */
internal object Notices {
    private const val RINGING = "ringing"
    private const val BETWEEN = "between"
    private const val EVENING = "evening"
    private const val BETWEEN_ID = 2
    private const val EVENING_ID = 3
    private const val UPDATES = "updates"
    private const val UNANSWERED_ID = 4
    private const val UPDATE_ID = 5

    fun createChannels(context: Context) {
        val ringing = NotificationChannel(RINGING, "Ringing alarms", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Shows a ringing alarm over the lock screen, with its Stop button"
            // The alarm makes its own sound, at its own loudness.
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val between = NotificationChannel(BETWEEN, "Between alarms", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Says when the next one rings, with the I'm up button"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val evening = NotificationChannel(EVENING, "Evening reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Says so if tomorrow's alarms were switched off earlier and may be forgotten"
        }
        val updates = NotificationChannel(UPDATES, "Updates", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Says what is new after the app has updated itself"
        }
        context.notifications.createNotificationChannels(listOf(ringing, between, evening, updates))
    }

    /** [alarm] is null for an alarm that was switched off in the instant it went off. */
    fun ringing(context: Context, alarm: Occurrence?, rest: Stretch?): Notification {
        val words = context.wording()
        val screen = PendingIntent.getActivity(
            context, 0, Intent(context, RingActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val asks = alarm != null && rest != null && Alarms.of(context).book.value.asks(alarm)
        return build(context, RINGING) {
            setContentTitle(if (alarm == null) "Alarm" else if (asks) "Are you up?" else "${words.clock(alarm.at)} alarm")
            setContentText(rest?.let { "Next one at ${words.clock(it.first.at)}, ${it.count} left" })
            setCategory(Notification.CATEGORY_ALARM)
            setVisibility(Notification.VISIBILITY_PUBLIC)
            setOngoing(true)
            setContentIntent(screen)
            setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            if (alarm != null) {
                setFullScreenIntent(screen, true)
                // Swiping it away has to mean something, and the sound must not carry on without it.
                setDeleteIntent(tap(context, TapReceiver.STOP, Where.NOTIFICATION))
                addAction(action(context, if (asks) "Not yet" else "Stop", TapReceiver.STOP))
                if (rest != null) addAction(imUp(context))
            }
        }
    }

    /**
     * Turns the notification [id] of a ringing alarm into one that says how that ended, before it goes.
     * On a phone in use, Android keeps showing it for a few seconds after that. If the display were
     * switched off just then, Android would turn it on again for the alarm screen, unless that is gone.
     */
    fun over(context: Context, id: Int, alarm: Occurrence, how: String) = post(context, id, RINGING) {
        setContentTitle("${context.wording().clock(alarm.at)} alarm")
        setContentText(how)
        setCategory(Notification.CATEGORY_ALARM)
        setVisibility(Notification.VISIBILITY_PUBLIC)
        setOnlyAlertOnce(true)
    }

    /** One alarm was stopped and more are coming: says when, and has a button for whoever is up. */
    fun between(context: Context, rest: Stretch) {
        val words = context.wording()
        val next = rest.first.at
        val asks = Alarms.of(context).book.value.asks(rest.first)
        val text = when {
            rest.count == 1 -> "It is the last one"
            asks -> "It asks if you're really up"
            else -> "${rest.count} left until ${words.clock(rest.last.at)}"
        }
        post(context, BETWEEN_ID, BETWEEN) {
            setContentTitle("Next alarm at ${words.clock(next)}")
            setContentText(text)
            setVisibility(Notification.VISIBILITY_PUBLIC)
            setShowWhen(false)
            setTimeoutAfter(Duration.between(Time.now(), next).toMillis().coerceAtLeast(1))
            if (!asks) addAction(imUp(context))
        }
    }

    /** The same once more, if it is there, because [rest] has changed. */
    fun correctBetween(context: Context, rest: Stretch) {
        if (context.notifications.activeNotifications.any { it.id == BETWEEN_ID }) between(context, rest)
    }

    /** On the lock screen, this button is easily touched by accident. All that leads to is ten quiet minutes. */
    private fun imUp(context: Context) = action(context, "I'm up", RingActivity.ask(context, Where.NOTIFICATION))

    fun clearBetween(context: Context) = context.notifications.cancel(BETWEEN_ID)

    /** Tomorrow's alarms were switched off hours ago. Asks whether that still stands. */
    fun evening(context: Context, book: Book) {
        val now = Time.now()
        val zone = ZoneId.systemDefault()
        val look = book.look(now, zone)
        val left = look.left ?: return
        if (look.on) return
        val words = context.wording()
        val times = "${words.range(left.first.at, left.last.at)}, ${words.alarms(left.count)}"
        post(context, EVENING_ID, EVENING) {
            setContentTitle("${words.day(left.first.at, now)}'s alarms are off")
            setContentText("$times. ${book.face(now, zone, words).back}.")
            setAutoCancel(true)
            addAction(action(context, "Turn on", TapReceiver.SWITCH_ON))
            addAction(action(context, "Leave off", TapReceiver.LEAVE_OFF))
        }
    }

    fun clearEvening(context: Context) = context.notifications.cancel(EVENING_ID)

    /** The last alarm of the morning rang until it gave up. */
    fun unanswered(context: Context, alarm: Occurrence) {
        val minutes = alarm.set.ringMinutes
        post(context, UNANSWERED_ID, BETWEEN) {
            setContentTitle("Nobody stopped the ${context.wording().clock(alarm.at)} alarm")
            setContentText("It rang for ${if (minutes == 1) "a minute" else "$minutes minutes"}. Nothing else is set after it.")
            setAutoCancel(true)
        }
    }

    /** The app has just been replaced by a newer version of itself. */
    fun updated(context: Context) = post(context, UPDATE_ID, UPDATES) {
        setContentTitle("Updated to ${BuildConfig.VERSION_NAME}")
        setContentText(BuildConfig.NOTES)
        setStyle(Notification.BigTextStyle().bigText(BuildConfig.NOTES))
        setAutoCancel(true)
    }

    /** A new version is here, but Android has not been told yet that the app may install it. */
    fun updateWaiting(context: Context, version: String) = post(context, UPDATE_ID, UPDATES) {
        setContentTitle("Version $version is ready")
        setContentText("Open the app to install it")
        setOnlyAlertOnce(true)
        setAutoCancel(true)
    }

    /** Android wants to hear it from the person holding the phone. Tapping this brings up [question]. */
    fun updateAsks(context: Context, version: String, question: Intent) = post(context, UPDATE_ID, UPDATES) {
        setContentTitle("Version $version is ready")
        setContentText("Tap to install it")
        setAutoCancel(true)
        setContentIntent(
            PendingIntent.getActivity(
                context, UPDATE_ID, question, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
    }

    private fun post(context: Context, id: Int, channel: String, fill: Notification.Builder.() -> Unit) =
        context.notifications.notify(id, build(context, channel, fill))

    private fun build(context: Context, channel: String, fill: Notification.Builder.() -> Unit): Notification =
        Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_logo)
            .setColor(Alarms.of(context).palette().lit)
            .setContentIntent(
                PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .apply(fill)
            .build()

    private fun action(context: Context, label: String, action: String) =
        action(context, label, tap(context, action, Where.NOTIFICATION))

    private fun action(context: Context, label: String, onTap: PendingIntent): Notification.Action =
        Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_logo), label, onTap).build()
}

private val Context.notifications: NotificationManager get() = getSystemService(NotificationManager::class.java)
