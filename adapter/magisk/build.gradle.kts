plugins { id("rootmgr.android.library") }

android {
	testOptions.unitTests.isIncludeAndroidResources = true
	// Fixtures live with core; tests here replay them through FakeShell.
	sourceSets.getByName("test").resources.srcDir(rootProject.file("core/src/test/resources"))
}

dependencies {
	implementation(project(":core"))
	testImplementation(libs.robolectric)
}
