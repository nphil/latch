import com.android.build.api.dsl.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

plugins {
	id("com.android.library")
	id("org.jetbrains.kotlin.android")
	id("org.jetbrains.kotlin.plugin.serialization")
	id("rootmgr.robolectric")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

configure<LibraryExtension> {
	// ":adapter:magisk" -> net.nateshome.rootmanager.adapter.magisk
	namespace = "net.nateshome.rootmanager" + path.replace(':', '.')
	compileSdk = 36
	defaultConfig.minSdk = 29
	compileOptions {
		sourceCompatibility = JavaVersion.VERSION_17
		targetCompatibility = JavaVersion.VERSION_17
	}
	// Screenshot harnesses read ViewModel state directly; lint guards shipped code only.
	lint.ignoreTestSources = true
}

configure<KotlinAndroidProjectExtension> {
	compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

dependencies {
	"testImplementation"(libs.findLibrary("junit").get())
}
