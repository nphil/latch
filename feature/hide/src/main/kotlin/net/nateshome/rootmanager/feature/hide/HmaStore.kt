package net.nateshome.rootmanager.feature.hide

import kotlinx.serialization.json.JsonObject
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.RootShell
import java.security.MessageDigest

/** A config read from HMA-OSS, with the text it came from (the write checks that text is still current). */
internal class HmaSnapshot(val dir: String, val sha: String, val root: JsonObject)

/**
 * Reads and rewrites HMA-OSS's `config.json` through root. A write: checks the file is the one
 * that was read, keeps a copy of the original once (`config.json.pre-edit.bak`), writes a complete
 * new file beside it, checks it, then copies it over the config in place and reads it back,
 * restoring the previous content if anything differs. In place on purpose: HMA-OSS watches the
 * file itself, and a rename would swap the file out from under that watch.
 */
class HmaStore(private val shell: RootShell, private val dataRoot: String = "/data") {
	internal suspend fun read(dir: String): Outcome<HmaSnapshot> {
		if (!isHmaDir(dir, dataRoot)) return Outcome.Err(OpError.InvalidInput("Unexpected HMA-OSS folder"))
		val f = Quote.path("$dir/config.json")
		// First line: the file's own sha256 (what a write checks); the rest is the file.
		val r = shell.run("sha256sum < $f | cut -d' ' -f1 | sed 's/^/sha:/' && cat $f")
		if (!r.isSuccess || r.stdout.isEmpty() || !r.stdout[0].startsWith("sha:")) return Outcome.Err(OpError.CommandFailed(r.exitCode, r.err))
		val root = HmaConfig.parse(r.stdout.drop(1).joinToString("\n")) ?: return Outcome.Err(OpError.BadOutput("HMA-OSS settings could not be read"))
		return Outcome.Ok(HmaSnapshot(dir, r.stdout[0].removePrefix("sha:"), root))
	}

	/** Writes [next] over [from]'s file. */
	internal suspend fun write(from: HmaSnapshot, next: JsonObject): Outcome<Unit> {
		val dir = from.dir
		if (!isHmaDir(dir, dataRoot)) return Outcome.Err(OpError.InvalidInput("Unexpected HMA-OSS folder"))
		val json = HmaConfig.encode(next)
		require('\n' !in json && '\r' !in json) { "compact JSON has no line breaks" }
		val newSha = sha256("$json\n")
		val script = Scripts.load(
			"write-config.sh",
			"DIR" to Quote.path(dir),
			"OLDSHA" to Quote.arg(from.sha),
			"NEWSHA" to Quote.arg(newSha),
			"MARK" to "HIDE_EOF_${newSha.take(16)}",
			// Last: the user's own text must never be mistaken for a slot name.
			"JSON" to json
		)
		val r = shell.run(script)
		return when (r.exitCode) {
			0 -> Outcome.unit
			3 -> Outcome.Err(OpError.Failed("HMA-OSS changed its settings meanwhile. Try again"))
			4 -> Outcome.Err(OpError.Unavailable("HMA-OSS settings file"))
			5 -> Outcome.Err(OpError.Failed("Could not back up the HMA-OSS settings, nothing changed"))
			else -> Outcome.Err(OpError.Failed("The HMA-OSS settings were not changed (${r.exitCode})"))
		}
	}

	companion object {
		fun sha256(text: String): String =
			MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

		/** The one place the data lives: `<data>/misc/hide_my_applist_<random>`. */
		fun isHmaDir(dir: String, dataRoot: String = "/data"): Boolean =
			Regex("""${Regex.escape(dataRoot.trimEnd('/'))}/misc/hide_my_applist_[a-z0-9]+""").matches(dir)
	}
}
