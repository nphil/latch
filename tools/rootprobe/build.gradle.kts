import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
	id("com.android.application")
	id("org.jetbrains.kotlin.android")
}

android {
	namespace = "net.nateshome.rootmanager.probe"
	compileSdk = 36

	defaultConfig {
		applicationId = "net.nateshome.rootmanager.probe"
		minSdk = 29
		targetSdk = 36
		versionCode = 1
		versionName = "1.0"
	}

	compileOptions {
		sourceCompatibility = JavaVersion.VERSION_17
		targetCompatibility = JavaVersion.VERSION_17
	}
}

kotlin { compilerOptions.jvmTarget.set(JvmTarget.JVM_17) }

// A developer tool for trying the root prompt on a device: debug builds only, never released.
androidComponents { beforeVariants { it.enable = it.buildType == "debug" } }
