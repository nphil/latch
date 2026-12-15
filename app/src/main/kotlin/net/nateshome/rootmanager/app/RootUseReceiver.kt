package net.nateshome.rootmanager.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.nateshome.rootmanager.core.data.RootUseNotice
import net.nateshome.rootmanager.feature.ask.R as AskR

/**
 * Sent by the helper module (explicit component, not exported) when the root recorder wrote a row.
 * Reads the new rows and shows a notice for each app that used root. Gives up after 8 s.
 */
class RootUseReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		val pending = goAsync()
		val graph = (context.applicationContext as RootManagerApp).graph
		CoroutineScope(Dispatchers.IO).launch {
			try {
				withTimeoutOrNull(BUDGET_MILLIS) { graph.rootUse.handle() }
			} finally {
				pending.finish()
			}
		}
	}

	private companion object {
		const val BUDGET_MILLIS = 8_000L
	}
}

/** Toast, or one quiet notification per app that updates in place. Works from the application context. */
class RootUseNotifier(context: Context) {
	private val context = context.applicationContext
	private val manager = this.context.getSystemService(NotificationManager::class.java)
	private val main = Handler(Looper.getMainLooper())

	fun show(mode: RootUseNotice, lines: List<RootUseLine>) {
		when {
			mode == RootUseNotice.OFF -> Unit
			mode == RootUseNotice.NOTIFICATION && canPost() -> notify(lines)
			else -> main.post { lines.take(MAX_TOASTS).forEach { Toast.makeText(context, it.text, Toast.LENGTH_SHORT).show() } }
		}
	}

	private fun canPost(): Boolean =
		manager.areNotificationsEnabled() &&
			(Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
				context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

	private fun notify(lines: List<RootUseLine>) {
		manager.createNotificationChannel(NotificationChannel(CHANNEL, "Root use", NotificationManager.IMPORTANCE_LOW))
		for (line in lines) {
			manager.notify(TAG, line.uid, builder().setContentTitle(line.text).setGroup(GROUP).build())
		}
		manager.notify(
			TAG, SUMMARY_ID,
			builder().setContentTitle("Root use").setGroup(GROUP).setGroupSummary(true).build()
		)
	}

	private fun builder() = Notification.Builder(context, CHANNEL)
		.setSmallIcon(AskR.drawable.ic_ask_notification)
		.setCategory(Notification.CATEGORY_STATUS)
		.setAutoCancel(true)
		.setOnlyAlertOnce(true)
		.setTimeoutAfter(TIMEOUT_MILLIS)

	private companion object {
		const val CHANNEL = "root_use"
		const val GROUP = "root_use"
		const val TAG = "root_use"
		const val SUMMARY_ID = -1
		const val MAX_TOASTS = 3
		const val TIMEOUT_MILLIS = 5 * 60_000L
	}
}
