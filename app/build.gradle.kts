plugins {
	id("rootmgr.android.application")
	id("io.github.takahirom.roborazzi")
}

roborazzi { outputDir.set(file("src/test/snapshots")) }

android {
	testOptions.unitTests.isIncludeAndroidResources = true
	testOptions.unitTests.all { it.maxHeapSize = "2g" }
}

dependencies {
	implementation(project(":core"))
	implementation(project(":ui"))
	implementation(project(":adapter:magisk"))
	implementation(project(":adapter:vector"))
	for (f in listOf("root", "modules", "xposed", "discover", "webui", "ask", "engines", "hide", "bridge")) {
		implementation(project(":feature:$f"))
	}
	implementation(libs.okhttp)
	implementation(libs.androidx.lifecycle.viewmodel.compose)
	implementation(libs.androidx.lifecycle.runtime.compose)
	// Device-credential prompt before grants change (BiometricPrompt needs a FragmentActivity).
	implementation(libs.androidx.biometric)
	implementation(libs.androidx.fragment)

	testImplementation(platform(libs.androidx.compose.bom))
	testImplementation(libs.androidx.compose.ui.test.junit4)
	testImplementation(libs.roborazzi)
	testImplementation(libs.roborazzi.compose)
	testImplementation(libs.robolectric)
	debugImplementation(libs.androidx.compose.ui.test.manifest)
}
