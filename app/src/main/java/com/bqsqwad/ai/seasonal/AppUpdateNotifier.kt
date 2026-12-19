package com.bqsqwad.ai.seasonal

import android.app.Activity
import android.content.Context
import android.widget.Toast
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability

/**
 * Tells people whenever a new version is published on Google Play:
 * inside the app with Google Play's own update prompt, and outside the app with a notification.
 * Builds installed from outside Google Play simply skip these checks.
 */
object AppUpdateNotifier {
    private const val REQUEST_CODE = 72_510

    fun promptIfAvailable(activity: Activity) {
        runCatching {
            val manager = AppUpdateManagerFactory.create(activity)
            manager.appUpdateInfo.addOnSuccessListener { info ->
                runCatching {
                    when {
                        info.installStatus() == InstallStatus.DOWNLOADED -> manager.completeUpdate()
                        info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS ->
                            manager.startUpdateFlowForResult(info, activity, AppUpdateOptions.defaultOptions(AppUpdateType.IMMEDIATE), REQUEST_CODE)
                        info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE -> {
                            val type = when {
                                info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> AppUpdateType.FLEXIBLE
                                info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> AppUpdateType.IMMEDIATE
                                else -> return@runCatching
                            }
                            if (type == AppUpdateType.FLEXIBLE) {
                                manager.registerListener(object : InstallStateUpdatedListener {
                                    override fun onStateUpdate(state: com.google.android.play.core.install.InstallState) {
                                        if (state.installStatus() == InstallStatus.DOWNLOADED) {
                                            runCatching {
                                                Toast.makeText(activity.applicationContext, "Update downloaded. Restarting ${SeasonalConfig.APP_NAME}…", Toast.LENGTH_SHORT).show()
                                            }
                                            manager.unregisterListener(this)
                                            manager.completeUpdate()
                                        }
                                    }
                                })
                            }
                            manager.startUpdateFlowForResult(info, activity, AppUpdateOptions.defaultOptions(type), REQUEST_CODE)
                        }
                    }
                    Unit
                }
            }
        }
    }

    fun checkInBackground(context: Context, done: () -> Unit) {
        try {
            val manager = AppUpdateManagerFactory.create(context)
            manager.appUpdateInfo
                .addOnSuccessListener { info ->
                    runCatching {
                        if (info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE) {
                            val prefs = context.getSharedPreferences(SeasonalNotifications.PREFS, Context.MODE_PRIVATE)
                            val code = info.availableVersionCode()
                            if (prefs.getInt("update_notified_code", -1) != code && !SeasonalNotifications.isAppInForeground()) {
                                SeasonalNotifications.ensureChannels(context)
                                SeasonalNotifications.postUpdateAvailable(context)
                                prefs.edit().putInt("update_notified_code", code).apply()
                            }
                        }
                    }
                }
                .addOnCompleteListener { done() }
        } catch (_: Throwable) {
            done()
        }
    }
}
