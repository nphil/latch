plugins { `kotlin-dsl` }

dependencies {
	implementation(libs.agp.gradle.plugin)
	implementation(libs.kotlin.gradle.plugin)
	implementation(libs.kotlin.compose.gradle.plugin)
	implementation(libs.kotlin.serialization.gradle.plugin)
	implementation(libs.roborazzi.gradle.plugin)
}
