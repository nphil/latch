package net.nateshome.rootmanager.feature.hide

/** Shell scripts kept as resources (the `hide` resource folder) so they read as shell, with `%NAME%` slots filled in by code. */
internal object Scripts {
	fun load(name: String, vararg slots: Pair<String, String>): String {
		val stream = Scripts::class.java.classLoader?.getResourceAsStream("hide/$name")
			?: throw IllegalStateException("hide/$name missing from the hide resources")
		var text = stream.use { it.readBytes().decodeToString() }
		for ((k, v) in slots) text = text.replace("%$k%", v)
		return text.trimEnd() + "\n"
	}
}
