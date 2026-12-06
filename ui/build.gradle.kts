plugins {
	id("rootmgr.android.compose")
	id("io.github.takahirom.roborazzi")
}

roborazzi { outputDir.set(file("src/test/snapshots")) }

android {
	// Icon layers live in brand/res; the debug source set lets screenshot tests render them.
	sourceSets.getByName("debug").res.srcDir(rootProject.file("brand/res"))
	testOptions.unitTests.isIncludeAndroidResources = true
	testOptions.unitTests.all { it.maxHeapSize = "2g" }
}

dependencies {
	api(project(":core"))
	api(libs.androidx.compose.material3.adaptive)
	api(libs.androidx.compose.material3.adaptive.layout)
	api(libs.androidx.compose.material3.adaptive.navigation)
	api(libs.androidx.compose.material3.navigation.suite)
	implementation(libs.coil.compose)
	implementation(libs.coil.network.okhttp)

	testImplementation(platform(libs.androidx.compose.bom))
	testImplementation(libs.androidx.compose.ui.test.junit4)
	testImplementation(libs.roborazzi)
	testImplementation(libs.roborazzi.compose)
	testImplementation(libs.robolectric)
	debugImplementation(libs.androidx.compose.ui.test.manifest)
}
