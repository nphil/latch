import org.gradle.api.file.FileCollection
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.CommandLineArgumentProvider

/**
 * Points Robolectric at the android-all-instrumented jar Gradle resolved, and stops it from
 * downloading anything itself. Robolectric looks the jar up as `<dir>/<artifact>-<version>.jar`,
 * which is exactly the file name of a Gradle-resolved Maven artifact. The folder is read at run
 * time from the resolved file, so the build cache key never depends on where the Gradle cache is.
 */
class RobolectricOfflineArgs(
	@get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) val androidAll: FileCollection,
) : CommandLineArgumentProvider {
	override fun asArguments() = listOf(
		"-Drobolectric.offline=true",
		"-Drobolectric.dependency.dir=${androidAll.singleFile.parent}",
	)
}
