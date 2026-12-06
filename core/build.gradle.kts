import java.util.Properties

plugins { id("rootmgr.android.library") }

val brand = Properties().also { p ->
	rootProject.file("brand/brand.properties").inputStream().use { p.load(it) }
}

android {
	buildFeatures.buildConfig = true
	defaultConfig {
		fun str(key: String) = "\"" + brand.getProperty(key).replace("\\", "\\\\").replace("\"", "\\\"") + "\""
		buildConfigField("String", "BRAND_NAME", str("name"))
		buildConfigField("String", "BRAND_SLUG", str("slug"))
		buildConfigField("String", "BRAND_TAGLINE", str("tagline"))
		buildConfigField("String", "BRAND_REPO", str("repo"))
		buildConfigField("String", "BRAND_SEED_COLOR", str("seedColor"))
	}
}

dependencies {
	api(libs.kotlinx.serialization.json)
	api(libs.androidx.datastore.preferences)
	api(libs.libsu.core)
	api(libs.libsu.io)
	implementation(libs.okhttp)
}
