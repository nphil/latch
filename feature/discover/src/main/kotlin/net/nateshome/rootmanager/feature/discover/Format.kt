package net.nateshome.rootmanager.feature.discover

import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Short plain-text formats shared by the screens. */
object Format {
	/** "just now", "5 min ago", "3 h ago", "2 d ago". */
	fun ago(nowMillis: Long, thenMillis: Long): String {
		if (thenMillis <= 0) return "never"
		val s = ((nowMillis - thenMillis) / 1000).coerceAtLeast(0)
		return when {
			s < 60 -> "just now"
			s < 3600 -> "${s / 60} min ago"
			s < 86_400 -> "${s / 3600} h ago"
			else -> "${s / 86_400} d ago"
		}
	}

	/** "12 KB", "3.4 MB". */
	fun bytes(n: Long): String = when {
		n < 1024 -> "$n B"
		n < 1024 * 1024 -> "${n / 1024} KB"
		n < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", n / (1024.0 * 1024.0))
		else -> String.format(Locale.US, "%.2f GB", n / (1024.0 * 1024.0 * 1024.0))
	}

	/** Date from epoch seconds, or empty for 0. */
	fun date(epochSeconds: Double): String =
		if (epochSeconds <= 0) "" else DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()).format(Date((epochSeconds * 1000).toLong()))

	/** The host of an address, for a one-line source label. */
	fun host(url: String): String = Urls.parse(url, UrlPolicy(allowHttp = true))?.host ?: url
}
