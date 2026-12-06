package net.nateshome.rootmanager.probe

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * One button: runs `su -c id` and shows what came back. With stock Magisk 31.1 and no allow row the
 * first run is refused, which is exactly what makes the root request window open.
 */
class ProbeActivity : Activity() {
	private val worker = Executors.newSingleThreadExecutor()

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val dp = resources.displayMetrics.density
		val pad = (24 * dp).toInt()
		val result = TextView(this).apply {
			typeface = Typeface.MONOSPACE
			textSize = 16f
			setTextIsSelectable(true)
			text = "Not run yet"
		}
		val button = Button(this).apply { text = "Run su -c id" }
		button.setOnClickListener {
			button.isEnabled = false
			result.text = "Running..."
			worker.execute {
				val text = runSu()
				runOnUiThread {
					result.text = text
					button.isEnabled = true
				}
			}
		}
		setContentView(
			LinearLayout(this).apply {
				orientation = LinearLayout.VERTICAL
				gravity = Gravity.CENTER_HORIZONTAL
				fitsSystemWindows = true
				setPadding(pad, pad, pad, pad)
				addView(button)
				addView(result, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad })
			}
		)
	}

	override fun onDestroy() {
		worker.shutdownNow()
		super.onDestroy()
	}

	private fun runSu(): String = try {
		val process = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
		if (process.waitFor(30, TimeUnit.SECONDS)) {
			"exit ${process.exitValue()}\n" + process.inputStream.bufferedReader().readText().trim()
		} else {
			process.destroyForcibly()
			"No answer after 30 s"
		}
	} catch (e: IOException) {
		"Could not run su: ${e.message}"
	}
}
