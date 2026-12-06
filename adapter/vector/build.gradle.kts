plugins { id("rootmgr.android.library") }

android {
	// CLI JSON fixtures live with core; tests here replay them through FakeShell.
	sourceSets.getByName("test").resources.srcDir(rootProject.file("core/src/test/resources"))
}

dependencies { implementation(project(":core")) }
