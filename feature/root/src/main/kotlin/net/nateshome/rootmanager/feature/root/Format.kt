package net.nateshome.rootmanager.feature.root

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** "10 min", "1 h 5 min", "2 d": time left on a grant. */
fun formatRemaining(seconds: Long): String = when {
	seconds <= 0 -> "Expired"
	seconds < 60 -> "<1 min"
	seconds < 3600 -> "${(seconds + 59) / 60} min"
	seconds < 86_400 -> {
		val h = seconds / 3600
		val m = (seconds % 3600 + 59) / 60
		if (m == 0L || m == 60L) "${h + m / 60} h" else "$h h $m min"
	}
	else -> "${seconds / 86_400} d"
}

/** "just now", "5 min ago", "3 h ago", "2 d ago": how long ago something happened. */
fun formatAgo(secondsAgo: Long): String = when {
	secondsAgo < 60 -> "just now"
	secondsAgo < 3600 -> "${secondsAgo / 60} min ago"
	secondsAgo < 86_400 -> "${secondsAgo / 3600} h ago"
	else -> "${secondsAgo / 86_400} d ago"
}

private val clock = DateTimeFormatter.ofPattern("HH:mm")
private val dateClock = DateTimeFormatter.ofPattern("MM-dd HH:mm")

internal fun formatClock(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
	clock.format(Instant.ofEpochMilli(millis).atZone(zone))

internal fun formatDateClock(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
	dateClock.format(Instant.ofEpochMilli(millis).atZone(zone))
