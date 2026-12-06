package net.nateshome.rootmanager.feature.ask

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/**
 * Toast or status bar notice for an Ask decision. The notification channel belongs to this module.
 * Works from the application context, so a notice outlives the Ask window that caused it.
 */
internal class AndroidAskNotifier(context: Context) : AskNotifier {
	private val context = context.applicationContext
	private val manager = this.context.getSystemService(NotificationManager::class.java)
	private val main = Handler(Looper.getMainLooper())

	override fun canPostNotifications(): Boolean =
		manager.areNotificationsEnabled() &&
			(Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
				context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

	override fun show(delivery: NoticeDelivery, uid: Int, text: String) {
		when (delivery) {
			NoticeDelivery.NONE -> Unit
			NoticeDelivery.TOAST -> main.post { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
			NoticeDelivery.STATUS_BAR -> {
				manager.createNotificationChannel(
					NotificationChannel(CHANNEL, "Root request results", NotificationManager.IMPORTANCE_LOW)
				)
				manager.notify(
					TAG,
					uid,
					Notification.Builder(context, CHANNEL)
						.setSmallIcon(R.drawable.ic_ask_notification)
						.setContentTitle("Root request")
						.setContentText(text)
						.setCategory(Notification.CATEGORY_STATUS)
						.setAutoCancel(true)
						.setTimeoutAfter(TIMEOUT_MILLIS)
						.build()
				)
			}
		}
	}

	private companion object {
		const val CHANNEL = "ask_results"
		const val TAG = "ask"
		const val TIMEOUT_MILLIS = 10_000L
	}
}
