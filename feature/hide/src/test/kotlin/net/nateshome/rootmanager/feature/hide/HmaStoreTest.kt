package net.nateshome.rootmanager.feature.hide

import kotlinx.serialization.json.JsonPrimitive
import net.nateshome.rootmanager.core.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class HmaStoreTest {
	@get:Rule val tmp = TemporaryFolder()

	private val text = resourceText("hma-config-default.json").trim()
	private fun device() = DeviceDir(tmp.newFolder("data"))
	private fun store(d: DeviceDir) = HmaStore(LocalSh(), d.root.path)
	private fun inode(f: java.io.File) = Files.getAttribute(f.toPath(), "unix:ino")

	@Test fun `a write backs up the original once, changes the file in place and leaves no temp files`() = blocking {
		val d = device(); val dir = d.hma(text, 1); val config = dir.resolve("config.json")
		val s = store(d)
		val before = inode(config)
		val snap = (s.read(dir.path) as Outcome.Ok).value
		val one = HmaConfig.addApp(snap.root, "com.example.bank", setOf("com.termux"))!!
		assertTrue(s.write(snap, one).isOk)
		assertEquals(HmaConfig.encode(one), config.readText().trim())
		assertEquals(text, dir.resolve("config.json.pre-edit.bak").readText().trim())
		assertEquals("same file, so HMA-OSS's watch on it survives", before, inode(config))
		// A second write keeps the very first backup.
		val snap2 = (s.read(dir.path) as Outcome.Ok).value
		assertTrue(s.write(snap2, HmaConfig.removeApp(snap2.root, "com.example.bank")).isOk)
		assertEquals(text, dir.resolve("config.json.pre-edit.bak").readText().trim())
		assertEquals(before, inode(config))
		assertEquals(setOf("config.json", "config.json.pre-edit.bak", "status.json"), dir.list()!!.toSet())
	}

	@Test fun `a write is refused when HMA-OSS changed the file since it was read`() = blocking {
		val d = device(); val dir = d.hma(text, 1); val config = dir.resolve("config.json")
		val s = store(d)
		val snap = (s.read(dir.path) as Outcome.Ok).value
		config.writeText(text.replace("\"maxLogSize\":512", "\"maxLogSize\":1024"))
		val r = s.write(snap, HmaConfig.addApp(snap.root, "com.example.bank", setOf("com.termux"))!!)
		assertFalse(r.isOk)
		assertTrue(config.readText().contains("1024"))
		assertFalse(dir.resolve("config.json.pre-edit.bak").exists())
		assertFalse(dir.resolve("config.json.edit").exists())
	}

	@Test fun `values with quotes, dollars and slot names survive the shell`() = blocking {
		val d = device(); val dir = d.hma(text, 1)
		val s = store(d)
		val snap = (s.read(dir.path) as Outcome.Ok).value
		val tricky = JsonPrimitive("it's \$HOME `x` %JSON% %DIR% \\n \"q\"")
		val next = kotlinx.serialization.json.JsonObject(snap.root + ("note" to tricky))
		assertTrue(s.write(snap, next).isOk)
		assertEquals(next, HmaConfig.parse(dir.resolve("config.json").readText()))
	}

	@Test fun `only the real HMA-OSS folder is accepted`() = blocking {
		val d = device()
		val s = store(d)
		assertFalse(s.read("${d.root}/misc/other").isOk)
		assertFalse(s.read("${d.root}/misc/hide_my_applist_x/../../etc").isOk)
		assertTrue(HmaStore.isHmaDir("/data/misc/hide_my_applist_a1b2c3"))
		assertFalse(HmaStore.isHmaDir("/data/misc/hide_my_applist_a1b2c3/log"))
		assertFalse(HmaStore.isHmaDir("/data/misc/hide_my_applist_"))
	}
}
