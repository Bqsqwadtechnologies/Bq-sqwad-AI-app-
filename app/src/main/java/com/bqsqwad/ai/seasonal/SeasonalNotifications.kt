package com.bqsqwad.ai.seasonal

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.Calendar

/**
 * Seasonal letters and New Year countdown notifications for people who are not inside the app,
 * plus the background "a new update is out" reminder. Everything is scheduled on the device,
 * so it follows each user's own time zone.
 */
object SeasonalNotifications {
    const val CHANNEL_ID = "bq_seasonal_greetings"
    const val UPDATE_CHANNEL_ID = "bq_app_updates"
    const val PREFS = "bq_seasonal"

    internal const val ACTION_CHRISTMAS = "com.bqsqwad.ai.seasonal.CHRISTMAS_LETTER"
    internal const val ACTION_COUNTDOWN = "com.bqsqwad.ai.seasonal.NEW_YEAR_COUNTDOWN"
    internal const val ACTION_NEW_YEAR = "com.bqsqwad.ai.seasonal.HAPPY_NEW_YEAR"
    internal const val ACTION_UPDATE_CHECK = "com.bqsqwad.ai.seasonal.UPDATE_CHECK"

    private const val ID_CHRISTMAS = 72_501
    private const val ID_COUNTDOWN = 72_502
    private const val ID_NEW_YEAR = 72_503
    internal const val ID_UPDATE = 72_504

    fun christmasLetter(year: Int): String =
        "Dear friend,\n\nAs the joy of Christmas $year fills the air, on behalf of the ${SeasonalConfig.APP_NAME} team, " +
            "Bq Sqwad Technologies and Bq Sqwad as a whole, we wish you a Merry Christmas and a prosperous New Year. " +
            "Thank you for being part of our story this year.\n\nWith love,\nThe ${SeasonalConfig.APP_NAME} team"

    fun newYearLetter(year: Int): String =
        "Happy New Year $year!\n\nOn behalf of the ${SeasonalConfig.APP_NAME} team, Bq Sqwad Technologies and Bq Sqwad " +
            "as a whole, we wish you a prosperous New Year $year filled with peace, growth and good things.\n\n" +
            "With love,\nThe ${SeasonalConfig.APP_NAME} team"

    /** Safe to call on every app start, after boot and after each alarm. */
    fun scheduleAll(context: Context) {
        val app = context.applicationContext
        runCatching { ensureChannels(app) }
        runCatching { scheduleSeasonal(app) }
        runCatching { scheduleDailyUpdateCheck(app) }
    }

    private fun scheduleSeasonal(context: Context) {
        val now = System.currentTimeMillis()
        val year = SeasonalCalendar.yearOf(now)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        // Christmas letter: 15 December 09:00 each year. If the season is already running and the
        // letter has not reached this person yet, send it at the next full hour.
        var christmasAt = SeasonalCalendar.christmasLetterMillis(year)
        if (christmasAt <= now) {
            christmasAt = if (SeasonalCalendar.isChristmasLook(SeasonalCalendar.phaseAt(now)) &&
                !prefs.getBoolean("notified_christmas_$year", false)
            ) nextFullHour(now) else SeasonalCalendar.christmasLetterMillis(year + 1)
        }
        setAlarm(context, ACTION_CHRISTMAS, christmasAt, windowMillis = 10 * 60_000L)

        // Countdown: 20 seconds before midnight on 31 December.
        var countdownAt = SeasonalCalendar.nextNewYearMillis(now) - SeasonalCalendar.COUNTDOWN_SECONDS * 1000L
        if (countdownAt <= now) {
            countdownAt = SeasonalCalendar.nextNewYearMillis(now + 60_000L) - SeasonalCalendar.COUNTDOWN_SECONDS * 1000L
        }
        setAlarm(context, ACTION_COUNTDOWN, countdownAt, windowMillis = 2_000L)

        // Happy New Year: exactly at midnight, or later on 1-7 January if the phone was off.
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val inFirstWeek = cal.get(Calendar.MONTH) == Calendar.JANUARY && cal.get(Calendar.DAY_OF_MONTH) <= 7
        val newYearAt = if (inFirstWeek && !prefs.getBoolean("notified_newyear_$year", false)) {
            nextFullHour(now)
        } else {
            SeasonalCalendar.nextNewYearMillis(now)
        }
        setAlarm(context, ACTION_NEW_YEAR, newYearAt, windowMillis = 3_000L)
    }

    private fun scheduleDailyUpdateCheck(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val existing = PendingIntent.getBroadcast(
            context, ACTION_UPDATE_CHECK.hashCode(), receiverIntent(context, ACTION_UPDATE_CHECK),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (existing != null) return
        alarm.setInexactRepeating(
            AlarmManager.RTC,
            System.currentTimeMillis() + 3 * 60 * 60_000L,
            AlarmManager.INTERVAL_HALF_DAY,
            pendingBroadcast(context, ACTION_UPDATE_CHECK)
        )
    }

    private fun nextFullHour(now: Long): Long =
        Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            add(Calendar.HOUR_OF_DAY, 1)
        }.timeInMillis

    private fun receiverIntent(context: Context, action: String) =
        Intent(context, SeasonalReceiver::class.java).setAction(action)

    private fun pendingBroadcast(context: Context, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context, action.hashCode(), receiverIntent(context, action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun setAlarm(context: Context, action: String, atMillis: Long, windowMillis: Long) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = pendingBroadcast(context, action)
        try {
            val canExact = if (Build.VERSION.SDK_INT >= 31) alarm.canScheduleExactAlarms() else true
            if (canExact) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
            } else {
                alarm.setWindow(AlarmManager.RTC_WAKEUP, atMillis, windowMillis, pending)
            }
        } catch (_: SecurityException) {
            alarm.setWindow(AlarmManager.RTC_WAKEUP, atMillis, windowMillis, pending)
        }
    }

    internal fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Season's greetings", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Christmas letters, the New Year countdown and New Year wishes from the ${SeasonalConfig.APP_NAME} team."
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(UPDATE_CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Tells you when a new version of ${SeasonalConfig.APP_NAME} is out."
            }
        )
    }

    /** True while one of the app's screens is on top, so we do not duplicate what the screen already shows. */
    internal fun isAppInForeground(): Boolean = runCatching {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }.getOrDefault(false)

    internal fun canNotify(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    private fun openAppIntent(context: Context, requestCode: Int): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, requestCode, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    @SuppressLint("MissingPermission")
    private fun post(context: Context, id: Int, builder: NotificationCompat.Builder) {
        if (!canNotify(context)) return
        runCatching { NotificationManagerCompat.from(context).notify(id, builder.build()) }
    }

    internal fun postChristmasLetter(context: Context) {
        val now = System.currentTimeMillis()
        if (!SeasonalCalendar.isChristmasLook(SeasonalCalendar.phaseAt(now))) return
        val year = SeasonalCalendar.yearOf(now)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "notified_christmas_$year"
        if (prefs.getBoolean(key, false)) return
        prefs.edit().putBoolean(key, true).apply()
        if (isAppInForeground()) return
        val letter = christmasLetter(year)
        post(
            context, ID_CHRISTMAS,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(SeasonalConfig.SMALL_ICON)
                .setContentTitle("\uD83C\uDF84 A Christmas letter from ${SeasonalConfig.APP_NAME}")
                .setContentText("Merry Christmas and a prosperous New Year from Bq Sqwad Technologies.")
                .setStyle(NotificationCompat.BigTextStyle().bigText(letter))
                .setColor(SeasonalConfig.ACCENT_ARGB)
                .setContentIntent(openAppIntent(context, ID_CHRISTMAS))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
        )
    }

    internal fun postCountdown(context: Context) {
        val now = System.currentTimeMillis()
        val newYear = SeasonalCalendar.nextNewYearMillis(now)
        val remaining = newYear - now
        if (remaining <= 0 || remaining > 60_000L) return
        if (isAppInForeground()) return
        val year = SeasonalCalendar.yearOf(newYear)
        post(
            context, ID_COUNTDOWN,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(SeasonalConfig.SMALL_ICON)
                .setContentTitle("\uD83C\uDF86 Countdown to $year has started!")
                .setContentText("20… 19… 18… ${SeasonalConfig.APP_NAME} is counting down to the New Year with you.")
                .setWhen(newYear)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setTimeoutAfter(remaining + 1_000L)
                .setColor(SeasonalConfig.ACCENT_ARGB)
                .setContentIntent(openAppIntent(context, ID_COUNTDOWN))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_EVENT)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
        )
    }

    internal fun postNewYear(context: Context) {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        if (cal.get(Calendar.MONTH) != Calendar.JANUARY || cal.get(Calendar.DAY_OF_MONTH) > 7) return
        val year = cal.get(Calendar.YEAR)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "notified_newyear_$year"
        if (prefs.getBoolean(key, false)) return
        prefs.edit().putBoolean(key, true).apply()
        if (isAppInForeground()) return
        post(
            context, ID_NEW_YEAR,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(SeasonalConfig.SMALL_ICON)
                .setContentTitle("\uD83C\uDF89 Happy New Year $year!")
                .setContentText("A New Year wish from the ${SeasonalConfig.APP_NAME} team, Bq Sqwad Technologies and Bq Sqwad.")
                .setStyle(NotificationCompat.BigTextStyle().bigText(newYearLetter(year)))
                .setColor(SeasonalConfig.ACCENT_ARGB)
                .setContentIntent(openAppIntent(context, ID_NEW_YEAR))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_SOCIAL)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
        )
    }

    @SuppressLint("MissingPermission")
    internal fun postUpdateAvailable(context: Context) {
        if (!canNotify(context)) return
        val store = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${context.packageName}"))
            .setPackage("com.android.vending")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val target = if (store.resolveActivity(context.packageManager) != null) store
        else Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(context, ID_UPDATE, target, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            NotificationManagerCompat.from(context).notify(
                ID_UPDATE,
                NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
                    .setSmallIcon(SeasonalConfig.SMALL_ICON)
                    .setContentTitle("A new ${SeasonalConfig.APP_NAME} update is out")
                    .setContentText("Tap to update and get the latest features and fixes.")
                    .setColor(SeasonalConfig.ACCENT_ARGB)
                    .setContentIntent(pending)
                    .setAutoCancel(true)
                    .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                    .build()
            )
        }
    }
}

/** Receives the seasonal alarms, re-arms them after a reboot or an app update. */
class SeasonalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            SeasonalNotifications.ACTION_CHRISTMAS -> SeasonalNotifications.postChristmasLetter(app)
            SeasonalNotifications.ACTION_COUNTDOWN -> SeasonalNotifications.postCountdown(app)
            SeasonalNotifications.ACTION_NEW_YEAR -> SeasonalNotifications.postNewYear(app)
            SeasonalNotifications.ACTION_UPDATE_CHECK -> {
                val pending = goAsync()
                AppUpdateNotifier.checkInBackground(app) { runCatching { pending.finish() } }
            }
        }
        SeasonalNotifications.scheduleAll(app)
    }
}
