// Robolectric downloads the Android framework jar (android-all-instrumented) the first time a test
// needs it. On a CI runner that download fails now and then, and parallel test JVMs race for it.
// Every module that tests with Robolectric instead resolves that jar through Gradle (checksummed,
// retried, kept in the Gradle cache that CI restores) and runs Robolectric offline against it.

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

val androidAll = configurations.create("robolectricAndroidAll") {
	isCanBeConsumed = false
	isCanBeResolved = true
	isTransitive = false
}

var wired = false
configurations.matching { it.name == "testImplementation" }.configureEach {
	dependencies.configureEach {
		if (!wired && group == "org.robolectric" && name == "robolectric") {
			wired = true
			project.dependencies.add(androidAll.name, libs.findLibrary("robolectric-android-all").get())
			tasks.withType<Test>().configureEach { jvmArgumentProviders.add(RobolectricOfflineArgs(androidAll)) }
		}
	}
}
