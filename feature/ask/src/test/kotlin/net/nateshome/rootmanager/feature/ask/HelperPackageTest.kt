package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.core.parse.ModuleProp
import net.nateshome.rootmanager.core.shell.Quote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

/** The zip the Gradle task builds is what the app installs: check its contents. */
class HelperPackageTest {
	private val zip = File(requireNotNull(System.getProperty("helper.zip")) { "helper.zip not set" })

	@Test fun theZipIsNamedForTheAsset() {
		assertEquals(HelperState.ASSET_NAME, zip.name)
	}

	@Test fun theZipHoldsAModuleThatMagiskStyleInstallersAccept() {
		ZipFile(zip).use { z ->
			val names = z.entries().asSequence().map { it.name }.toSet()
			for (needed in listOf("module.prop", "service.sh", "customize.sh", "uninstall.sh", "META-INF/com/google/android/update-binary", "META-INF/com/google/android/updater-script")) {
				assertTrue("$needed missing from $names", needed in names)
			}
			val props = ModuleProp.parse(z.getInputStream(z.getEntry("module.prop")).bufferedReader().readText())
			assertEquals(HelperState.MODULE_ID, props["id"])
			assertTrue(Quote.isValidModuleId(props.getValue("id")))
			assertNotNull(props["versionCode"]?.toIntOrNull())
			assertTrue(z.getInputStream(z.getEntry("service.sh")).bufferedReader().readText().startsWith("#!/system/bin/sh"))
		}
	}

	@Test fun theHelperStartsTheActivityTheManifestDeclares() {
		val script = File("src/helper/service.sh").readText()
		assertTrue(script.contains("ACTIVITY=${HelperState.ACTIVITY}"))
		assertTrue(File("src/main/AndroidManifest.xml").readText().contains("android:name=\".AskActivity\""))
		assertTrue(File("src/main/AndroidManifest.xml").readText().contains("android:exported=\"false\""))
		assertEquals(AskActivity::class.java.name, HelperState.ACTIVITY)
	}
}
