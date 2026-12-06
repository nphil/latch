import com.android.build.api.dsl.LibraryExtension

plugins {
	id("rootmgr.android.library")
	id("org.jetbrains.kotlin.plugin.compose")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

configure<LibraryExtension> { buildFeatures.compose = true }

dependencies {
	"implementation"(platform(libs.findLibrary("androidx-compose-bom").get()))
	for (n in listOf("ui", "foundation", "animation", "material3", "ui-tooling-preview")) {
		"implementation"(libs.findLibrary("androidx-compose-$n").get())
	}
	"debugImplementation"(libs.findLibrary("androidx-compose-ui-tooling").get())
}
