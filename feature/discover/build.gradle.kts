plugins {
	id("rootmgr.android.compose")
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
	implementation(libs.androidx.activity.compose)
	implementation(libs.androidx.lifecycle.viewmodel.compose)
	implementation(libs.okhttp)
	implementation(libs.coil.compose)
	implementation(libs.coil.network.okhttp)

	testImplementation(platform(libs.androidx.compose.bom))
	testImplementation(libs.androidx.compose.ui.test.junit4)
	testImplementation(libs.roborazzi)
	testImplementation(libs.roborazzi.compose)
	testImplementation(libs.robolectric)
	testImplementation(libs.mockwebserver)
	debugImplementation(libs.androidx.compose.ui.test.manifest)
}
