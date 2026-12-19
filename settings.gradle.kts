import java.util.Properties

pluginManagement {
	repositories {
		google {
			content {
				includeGroupByRegex("com\\.android.*")
				includeGroupByRegex("com\\.google.*")
				includeGroupByRegex("androidx.*")
			}
		}
		mavenCentral()
		gradlePluginPortal()
	}
}

dependencyResolutionManagement {
	repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
	repositories {
		google()
		mavenCentral()
		maven("https://jitpack.io") {
			content { includeGroup("com.github.topjohnwu.libsu") }
		}
	}
}

rootProject.name = Properties().also { p ->
	file("brand/brand.properties").inputStream().use { p.load(it) }
}.getProperty("slug")

include(
	":core", ":ui",
	":adapter:magisk", ":adapter:vector",
	":feature:root", ":feature:modules", ":feature:xposed", ":feature:discover",
	":feature:webui", ":feature:ask", ":feature:engines", ":feature:hide", ":feature:bridge",
	":tools:rootprobe",
	":app",
)
