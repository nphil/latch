plugins { id("rootmgr.android.compose") }

dependencies {
	implementation(project(":core"))
	implementation(project(":ui"))
	implementation(libs.androidx.core.ktx)
	implementation(libs.androidx.activity.compose)
	implementation(libs.androidx.webkit)
}
