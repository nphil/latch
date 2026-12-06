import org.gradle.process.CommandLineArgumentProvider
import javax.inject.Inject

plugins {
	id("rootmgr.android.compose")
	id("io.github.takahirom.roborazzi")
}

roborazzi { outputDir.set(file("src/test/snapshots")) }

// The helper module (src/helper) as a flashable module zip. It ships inside the app as an asset
// (`rootmanager_helper.zip`) that the app installs through the root engine. One zip task per variant,
// wired into that variant's assets the way AGP wants (it also tells lint and the merge tasks about it).
class HelperZipArgument(@get:InputFile @get:PathSensitive(PathSensitivity.NONE) val zip: Provider<RegularFile>) : CommandLineArgumentProvider {
	override fun asArguments() = listOf("-Dhelper.zip=${zip.get().asFile.path}")
}

// Gradle sees an archive task's folder as untracked, so AGP's generated-assets hook needs a task
// that declares the folder itself: this one places the built zip there.
abstract class PlaceHelperZip : DefaultTask() {
	@get:InputFile
	@get:PathSensitive(PathSensitivity.NONE)
	abstract val zip: RegularFileProperty

	@get:OutputDirectory
	abstract val outputDir: DirectoryProperty

	@get:Inject
	abstract val files: FileSystemOperations

	@TaskAction
	fun place() {
		files.sync {
			from(zip)
			into(outputDir)
		}
	}
}

androidComponents {
	onVariants { variant ->
		val name = variant.name.replaceFirstChar { it.uppercase() }
		val zipTask = tasks.register<Zip>("build${name}HelperZip") {
			archiveFileName.set("rootmanager_helper.zip")
			destinationDirectory.set(layout.buildDirectory.dir("helper-zip/${variant.name}"))
			from("src/helper")
			filesMatching(listOf("**/*.sh", "**/update-binary")) { permissions { unix("rwxr-xr-x") } }
			isReproducibleFileOrder = true
			isPreserveFileTimestamps = false
		}
		val placeTask = tasks.register<PlaceHelperZip>("package${name}HelperModule") {
			zip.set(zipTask.flatMap { it.archiveFile })
		}
		variant.sources.assets?.addGeneratedSourceDirectory(placeTask, PlaceHelperZip::outputDir)
		if (variant.buildType == "debug") {
			// Unit tests inspect the zip the debug build ships.
			tasks.withType<Test>().configureEach {
				dependsOn(placeTask)
				jvmArgumentProviders += HelperZipArgument(zipTask.flatMap { it.archiveFile })
			}
		}
	}
}

android {
	testOptions.unitTests.isIncludeAndroidResources = true
	testOptions.unitTests.all { it.maxHeapSize = "2g" }
}

dependencies {
	implementation(project(":core"))
	implementation(project(":ui"))
	implementation(libs.androidx.activity.compose)
	implementation(libs.androidx.lifecycle.viewmodel.compose)

	testImplementation(platform(libs.androidx.compose.bom))
	testImplementation(libs.androidx.compose.ui.test.junit4)
	testImplementation(libs.roborazzi)
	testImplementation(libs.roborazzi.compose)
	testImplementation(libs.robolectric)
	debugImplementation(libs.androidx.compose.ui.test.manifest)
}
