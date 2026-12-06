package net.nateshome.rootmanager.feature.ask

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.parse.ModuleProp
import net.nateshome.rootmanager.core.shell.FakeShell
import net.nateshome.rootmanager.core.shell.ShellEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HelperModuleTest {
	@get:Rule val tmp = TemporaryFolder()

	private val zip = File(requireNotNull(System.getProperty("helper.zip")))
	private val shell = FakeShell()
	private val conf = AskConf()

	private fun module(engine: FakeEngine = FakeEngine()) = HelperModule(engine, shell, { zip.inputStream() }, File(tmp.root, "work"))
	private fun status(engine: FakeEngine) = runBlocking { module(engine).status().getOrNull() }
	private fun helper(versionCode: Int, pendingRemove: Boolean = false) =
		Module(HelperState.MODULE_ID, "Root request helper", versionCode = versionCode, pendingRemove = pendingRemove)

	@Test fun theBundledVersionIsTheOneInModuleProp() {
		val props = ModuleProp.parse(File("src/helper/module.prop").readText())
		assertEquals(props.getValue("versionCode").toInt(), module().bundledVersionCode)
	}

	@Test fun statusTellsMissingOutdatedAndCurrent() {
		val bundled = module().bundledVersionCode
		assertEquals(HelperStatus.NOT_INSTALLED, status(FakeEngine()))
		assertEquals(HelperStatus.OUTDATED, status(FakeEngine(modules = listOf(helper(bundled - 1)))))
		assertEquals(HelperStatus.CURRENT, status(FakeEngine(modules = listOf(helper(bundled)))))
		assertEquals(HelperStatus.NOT_INSTALLED, status(FakeEngine(modules = listOf(helper(bundled, pendingRemove = true)))))
	}

	@Test fun installWritesTheConfigThenInstallsTheZipAndCleansUp() {
		shell.reply(conf.writeCommand(), "")
		val engine = FakeEngine()
		val events = runBlocking { module(engine).install(conf).toList() }
		assertEquals(ShellEvent.Exit(0), events.last())
		assertEquals(listOf(conf.writeCommand()), shell.commands)
		val installed = engine.operations.single { it.startsWith("installModule:") }.removePrefix("installModule:")
		assertEquals(File(tmp.root, "work/${HelperState.ASSET_NAME}").path, installed)
		assertFalse(File(installed).exists())
	}

	@Test fun noInstallWhenTheConfigCannotBeWritten() {
		val engine = FakeEngine()
		val events = runBlocking { module(engine).install(conf).toList() }
		assertEquals(ShellEvent.Exit(1), events.last())
		assertTrue((events.first() as ShellEvent.Line).isError)
		assertTrue(engine.operations.none { it.startsWith("installModule:") })
	}
}
