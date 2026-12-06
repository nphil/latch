package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.core.engine.SuNotification

/** How an allowed/denied notice reaches the person. */
enum class NoticeDelivery { NONE, TOAST, STATUS_BAR }

/** Shows notices. The Android implementation is [AndroidAskNotifier]. */
interface AskNotifier {
	/** False when the app may not post notifications (permission refused, or switched off). */
	fun canPostNotifications(): Boolean

	/** [uid] names the notification, so a newer notice from the same app replaces the older one. */
	fun show(delivery: NoticeDelivery, uid: Int, text: String)
}

/** The engine's `su_notification` setting applied to an Ask decision (MG-28). */
object AskNotice {
	/**
	 * [rawSetting] is the engine's own value (none, toast, status bar); null when it could not be read,
	 * which behaves like the engine default, a toast. A status bar notice falls back to a toast when
	 * [canPostNotifications] is false.
	 */
	fun delivery(rawSetting: Int?, canPostNotifications: Boolean): NoticeDelivery =
		when (SuNotification.entries.firstOrNull { it.raw == rawSetting } ?: SuNotification.TOAST) {
			SuNotification.NONE -> NoticeDelivery.NONE
			SuNotification.TOAST -> NoticeDelivery.TOAST
			SuNotification.STATUS_BAR -> if (canPostNotifications) NoticeDelivery.STATUS_BAR else NoticeDelivery.TOAST
		}

	/** One short line naming the app and what was decided. */
	fun text(app: AppIdentity?, uid: Int, decision: Decision): String {
		val name = app?.label ?: "uid $uid"
		return when (decision) {
			Decision.ALLOWED_10_MIN -> "Root allowed for $name this time"
			Decision.ALLOWED_ALWAYS -> "Root always allowed for $name"
			Decision.DENIED_ALWAYS -> "Root always denied for $name"
			Decision.DENIED, Decision.DENIED_DISMISSED, Decision.DENIED_TIMEOUT -> "Root denied for $name"
		}
	}
}
