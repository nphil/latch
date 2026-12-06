import com.android.build.gradle.internal.api.BaseVariantOutputImpl
import com.android.build.gradle.internal.dsl.BaseAppModuleExtension
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

plugins {
	id("com.android.application")
	id("org.jetbrains.kotlin.android")
	id("org.jetbrains.kotlin.plugin.serialization")
	id("org.jetbrains.kotlin.plugin.compose")
	id("rootmgr.robolectric")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

// Everything branded comes from brand/brand.properties.
val brand = Properties().also { p ->
	rootProject.file("brand/brand.properties").inputStream().use { p.load(it) }
}
fun brand(key: String): String = brand.getProperty(key)

// versionName: env override, else version.properties. versionCode: env override,
// else commit count (falls back to 1 outside git).
val versionProps = Properties().also { p ->
	rootProject.file("version.properties").takeIf { it.exists() }?.inputStream()?.use { p.load(it) }
}
val appVersionName = (System.getenv("ROOTMGR_VERSION_NAME")
	?: versionProps.getProperty("version") ?: "0.1.0").trim()
val appVersionCode = System.getenv("ROOTMGR_VERSION_CODE")?.toIntOrNull()
	?: runCatching {
		providers.exec {
			commandLine("git", "rev-list", "--count", "HEAD")
			workingDir = rootProject.projectDir
			isIgnoreExitValue = true
		}.standardOutput.asText.get().trim().toInt()
	}.getOrDefault(1)

configure<BaseAppModuleExtension> {
	namespace = "net.nateshome.rootmanager.app"
	compileSdk = 36

	defaultConfig {
		applicationId = "net.nateshome.rootmanager"
		minSdk = 29
		targetSdk = 36
		versionCode = appVersionCode
		versionName = appVersionName
		androidResources { localeFilters += listOf("en") }
		resValue("string", "app_name", brand("name"))
		buildConfigField("String", "BRAND_NAME", "\"${brand("name")}\"")
		buildConfigField("String", "BRAND_SLUG", "\"${brand("slug")}\"")
		buildConfigField("String", "BRAND_TAGLINE", "\"${brand("tagline")}\"")
		buildConfigField("String", "BRAND_REPO", "\"${brand("repo")}\"")
		buildConfigField("String", "BRAND_SEED_COLOR", "\"${brand("seedColor")}\"")
	}

	sourceSets.getByName("main").res.srcDir(rootProject.file("brand/res"))

	// CI passes the keystore through env vars. Without them release assembly
	// fails (see packageRelease below): there is no debug-key fallback, because
	// an APK under the wrong signer identity must never be sideloaded as a release.
	val ksPath = System.getenv("ROOTMGR_KEYSTORE")
	val ksPassword = System.getenv("ROOTMGR_KEYSTORE_PASSWORD")
	signingConfigs {
		if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
			create("release") {
				storeFile = file(ksPath)
				storePassword = ksPassword
				keyAlias = System.getenv("ROOTMGR_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "release"
				keyPassword = System.getenv("ROOTMGR_KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: ksPassword
				enableV1Signing = false
				enableV2Signing = true
				enableV3Signing = true
				enableV4Signing = false
			}
		}
	}

	buildTypes {
		debug {
			applicationIdSuffix = ".debug"
			versionNameSuffix = "-debug"
		}
		release {
			isMinifyEnabled = true
			isShrinkResources = true
			proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
			signingConfig = signingConfigs.findByName("release")
		}
	}

	compileOptions {
		sourceCompatibility = JavaVersion.VERSION_17
		targetCompatibility = JavaVersion.VERSION_17
	}
	buildFeatures {
		compose = true
		buildConfig = true
	}
	packaging {
		resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "DebugProbesKt.bin", "kotlin-tooling-metadata.json")
	}
	lint {
		checkReleaseBuilds = false
		ignoreTestSources = true
	}
	applicationVariants.all {
		outputs.all {
			(this as BaseVariantOutputImpl).outputFileName = "${brand("slug")}-$name-$appVersionName.apk"
		}
	}
}

// Debug builds, tests and lint need no key; only packaging a release APK does.
val hasReleaseKey = System.getenv("ROOTMGR_KEYSTORE")?.let { it.isNotBlank() && file(it).exists() } == true
gradle.taskGraph.whenReady {
	val packagesRelease = allTasks.any { it.project == project && it.name in setOf("packageRelease", "bundleRelease") }
	if (packagesRelease && !hasReleaseKey) {
		throw GradleException(
			"Release assembly needs the release keystore: set ROOTMGR_KEYSTORE (existing file) and " +
				"ROOTMGR_KEYSTORE_PASSWORD. There is no debug-key fallback.",
		)
	}
}

configure<KotlinAndroidProjectExtension> {
	compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

dependencies {
	"implementation"(platform(libs.findLibrary("androidx-compose-bom").get()))
	for (n in listOf("androidx-core-ktx", "androidx-activity-compose", "androidx-compose-ui", "androidx-compose-foundation", "androidx-compose-material3")) {
		"implementation"(libs.findLibrary(n).get())
	}
	"testImplementation"(libs.findLibrary("junit").get())
}
