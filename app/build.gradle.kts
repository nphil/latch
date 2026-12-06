plugins { id("rootmgr.android.application") }

dependencies {
	implementation(project(":core"))
	implementation(project(":ui"))
	implementation(project(":adapter:magisk"))
	implementation(project(":adapter:vector"))
	for (f in listOf("root", "modules", "xposed", "discover", "webui", "ask", "engines")) {
		implementation(project(":feature:$f"))
	}
}
