plugins { id("rootmgr.android.library") }

dependencies {
	api(libs.kotlinx.serialization.json)
	api(libs.androidx.datastore.preferences)
	api(libs.libsu.core)
	api(libs.libsu.io)
	implementation(libs.okhttp)
}
