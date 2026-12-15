package net.nateshome.rootmanager.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The look draws depth by tone alone: a shadow under a translucent or same-tone surface shows through as a
 * jagged halo. Only opaque floating windows may keep one, and they are listed here.
 */
class NoShadowTest {
	private val allowed = setOf("AskWindow.kt", "HomeScreen.kt") // the Ask window and the reboot dialog: opaque, floating
	private val banned = listOf(
		Regex("""\.shadow\("""),
		Regex("""shadowElevation\s*=\s*(?!0\.dp)"""),
		Regex("""tonalElevation\s*=\s*(?!0\.dp)"""),
		Regex("""\b(FloatingActionButton|ExtendedFloatingActionButton|ElevatedCard|ElevatedButton|ElevatedFilterChip|ElevatedAssistChip|ElevatedSuggestionChip)\("""),
		Regex("""\b(Raised|Elevated)\w*Elevation\(""")
	)

	@Test fun noShadowsOutsideTheAllowList() {
		val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() || File(it, "settings.gradle").exists() }
		val sources = root.walkTopDown()
			.onEnter { it.name != "build" && it.name != ".git" && it.name != "test" && it.name != "androidTest" }
			.filter { it.isFile && it.extension == "kt" && "src/main" in it.invariantSeparatorsPath }
			.toList()
		assertTrue("no main sources found under $root", sources.size > 50)
		val hits = sources.filter { it.name !in allowed }.flatMap { f ->
			f.readLines().withIndex().filter { (_, line) -> !line.trimStart().startsWith("//") && !line.trimStart().startsWith("*") && banned.any { it.containsMatchIn(line) } }
				.map { "${f.relativeTo(root)}:${it.index + 1}: ${it.value.trim()}" }
		}
		assertTrue("Shadows or elevation found; raise by tone instead:\n" + hits.joinToString("\n"), hits.isEmpty())
	}
}
