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
	// Lets R8 see the framework's Hooker and module classes it keeps (see proguard-rules.pro). Not packaged.
	compileOnly(libs.libxposed.api)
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

// The Hardware bridge's hooks are found by name inside system_server, so the minified release dex must still hold them.
// Runs on R8's output and is part of assembleRelease; also run on its own: ./gradlew :app:checkReleaseHooks
val checkReleaseHooks by tasks.registering(Exec::class) {
	dependsOn("minifyReleaseWithR8")
	val dexDir = layout.buildDirectory.dir("intermediates/dex/release/minifyReleaseWithR8")
	val initList = file("src/main/resources/META-INF/xposed/java_init.list")
	inputs.dir(dexDir)
	inputs.file(initList)
	inputs.file(rootProject.file("tools/check-hooks.py"))
	outputs.upToDateWhen { false }
	workingDir = rootProject.projectDir
	commandLine("python3", rootProject.file("tools/check-hooks.py").path, dexDir.get().asFile.path, initList.path)
}
tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" }.configureEach { dependsOn(checkReleaseHooks) }
