plugins { id("rootmgr.android.compose") }

dependencies {
	api(libs.androidx.compose.material3.adaptive)
	implementation(libs.coil.compose)
	implementation(libs.coil.network.okhttp)
}
