package net.nateshome.rootmanager.app

import android.app.Application
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.File

/**
 * Start-up timestamps for checking, on a device, how long Home takes to show real values. Off unless this is a
 * debug build or the file `files/startup-trace` exists (create it as root: `touch files/startup-trace`).
 * Each line in logcat (tag [TAG]) reads `+<ms since the process started> <event>`; see `ui/DESIGN.md`.
 */
object StartupTrace {
	const val TAG = "startup-trace"
	const val FLAG_FILE = "startup-trace"

	@Volatile
	private var on = false

	fun init(app: Application) {
		on = BuildConfig.DEBUG || File(app.filesDir, FLAG_FILE).exists()
		mark("application created")
	}

	fun mark(event: String) {
		if (on) Log.i(TAG, "+${SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()} ms $event")
	}
}
