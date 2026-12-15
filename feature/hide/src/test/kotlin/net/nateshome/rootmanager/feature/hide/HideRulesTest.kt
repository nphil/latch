package net.nateshome.rootmanager.feature.hide

import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.DenyEntry
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeInstalledApps
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HideRulesTest {
	@get:Rule val tmp = TemporaryFolder()

	private val text = resourceText("hma-config-default.json").trim()
	private val bank = AppInfo("com.example.bank", "Bank", 10400, processes = listOf("com.example.bank", "com.example.bank:service"))
	private val mail = AppInfo("com.example.mail", "Mail", 10403)
	private val termux = AppInfo("com.termux", "Terminal", 10350)
	private val gms = AppInfo("com.google.android.gms", "Play services", 10100)
	private val own = AppInfo("net.example.manager", "Manager", 10101)
	private val sys = AppInfo("com.android.settings", "Settings", 1000, isSystem = true)

	private class Rig(val engine: FakeEngine, val rules: HideRules, val config: java.io.File?, val audit: AuditLog, val shell: MeddlingShell? = null)

	private fun rig(
		hma: Boolean = true,
		config: String = text,
		engine: FakeEngine = FakeEngine(grants = listOf(Grant(10350, listOf("com.termux"), Policy.ALLOW)), denyList = emptyList()),
		meddle: Int = 0,
		extra: List<AppInfo> = emptyList()
	): Rig {
		val d = DeviceDir(tmp.newFolder())
		var file: java.io.File? = null
		if (hma) { d.module("hma_oss_zygisk", "oss-179"); file = d.hma(config, 1).resolve("config.json") }
		val audit = AuditLog(tmp.newFile())
		val shell = file?.let { MeddlingShell(LocalSh(), it, meddle) }
		val rules = HideRules(
			engine, shell ?: LocalSh(), FakeInstalledApps(listOf(bank, mail, termux, gms, own, sys) + extra), audit,
			"net.example.manager", HideCatalog.bundled(), d.root.path, { 1_000L }, retryDelayMillis = 0
		)
		return Rig(engine, rules, file, audit, shell)
	}

	private fun denied(r: Rig) = (blocking { r.engine.denyList() } as Outcome.Ok).value.toSet()
	private fun root(r: Rig) = HmaConfig.parse(r.config!!.readText())!!

	@Test fun `HMA-OSS running without a settings file asks for setup and hiding still uses the DenyList`() = blocking {
		val d = DeviceDir(tmp.newFolder()); d.module("hma_oss_zygisk", "oss-179"); val dir = d.hma(null, 1)
		val engine = FakeEngine(grants = emptyList(), denyList = emptyList())
		val rules = HideRules(
			engine, LocalSh(), FakeInstalledApps(listOf(bank)), AuditLog(tmp.newFile()),
			"net.example.manager", HideCatalog.bundled(), d.root.path, { 1_000L }
		)
		val access = rules.hmaAccess()
		assertTrue(access is HmaAccess.Closed && access.needsSetup)
		assertTrue(rules.setHidden(bank, true).isOk)
		assertEquals(2, denied(Rig(engine, rules, null, AuditLog(tmp.newFile()))).size)
		assertFalse(java.io.File(dir, "config.json").exists())
	}

	/** What HMA-OSS writes when the user adds an app inside it: an entry of its own, none of our template. */
	private val madeInHma = text.replace(
		"\"scope\":{",
		"\"scope\":{\"com.example.mail\":{\"useWhitelist\":false,\"hideInstallationSource\":true,\"applyTemplates\":[],\"applyPresets\":[\"xposed\"]},"
	)

	@Test fun `an app added inside HMA-OSS counts as hidden there, shows what is missing, and one tap completes it`() = blocking {
		val r = rig(config = madeInHma)
		val row = r.rules.apps().rows.first { it.app == mail }
		assertEquals(HmaRule.SCOPED, row.hma)
		assertTrue(row.any); assertTrue(row.partial); assertFalse(row.hidden)
		assertEquals(HideGap.APP_LIST_ONLY, row.gap)
		assertTrue(denied(r).isEmpty())
		assertTrue(r.rules.setHidden(mail, true).isOk)
		val done = r.rules.apps().rows.first { it.app == mail }
		assertTrue(done.hidden); assertNull(done.gap)
		assertEquals(setOf(DenyEntry(mail.packageName, "com.example.mail")), denied(r))
		// His other settings for the app stay; only our template is added to it.
		val scope = root(r)["scope"] as kotlinx.serialization.json.JsonObject
		val entry = scope["com.example.mail"] as kotlinx.serialization.json.JsonObject
		fun names(key: String) = (entry[key] as kotlinx.serialization.json.JsonArray).map { (it as kotlinx.serialization.json.JsonPrimitive).content }
		assertEquals(listOf("xposed"), names("applyPresets"))
		assertEquals(listOf("Hide root tools"), names("applyTemplates"))
		assertEquals(kotlinx.serialization.json.JsonPrimitive(true), entry["hideInstallationSource"])
	}

	@Test fun `the other half is shown too, and turning off leaves an HMA-OSS rule it did not write`() = blocking {
		val r = rig(config = madeInHma)
		r.engine.addDeny(DenyEntry(bank.packageName, "com.example.bank"))
		assertEquals(HideGap.SOME_PROCESSES, r.rules.apps().rows.first { it.app == bank }.gap)
		r.engine.addDeny(DenyEntry(bank.packageName, "com.example.bank:service"))
		assertEquals(HideGap.TRACES_ONLY, r.rules.apps().rows.first { it.app == bank }.gap)
		val off = r.rules.setHidden(mail, false) as Outcome.Ok
		assertTrue(off.value!!.contains("own rule"))
		assertEquals(HmaRule.SCOPED, HmaConfig.rule(root(r), mail.packageName))
	}

	@Test fun `hiding an app adds it to the DenyList and to HMA-OSS together`() = blocking {
		val r = rig()
		assertTrue(r.rules.setHidden(bank, true).isOk)
		assertEquals(setOf(DenyEntry(bank.packageName, "com.example.bank"), DenyEntry(bank.packageName, "com.example.bank:service")), denied(r))
		assertEquals(HmaRule.HIDDEN, HmaConfig.rule(root(r), bank.packageName))
		// The template carries the root tools: this app, Magisk, the HMA manager and the app that holds root.
		val tools = HmaConfig.templateApps(root(r))
		assertTrue(tools.containsAll(setOf("net.example.manager", "com.topjohnwu.magisk", "org.frknkrc44.hma_oss", "com.termux")))
		assertEquals(listOf("hide", "hide", "hide"), r.audit.entries().map { it.action })
		assertTrue(r.audit.entries().all { it.source == "hide" && it.ok })
		// A backup of the original exists next to the config.
		assertEquals(text, r.config!!.resolveSibling("config.json.pre-edit.bak").readText().trim())
	}

	@Test fun `unhiding puts both back as they were`() = blocking {
		val r = rig()
		r.rules.setHidden(bank, true)
		assertTrue(r.rules.setHidden(bank, false).isOk)
		assertTrue(denied(r).isEmpty())
		assertEquals(HmaConfig.parse(text), root(r))
	}

	@Test fun `the second tap changes nothing and writes nothing`() = blocking {
		val r = rig()
		r.rules.setHidden(mail, true)
		val before = r.config!!.readText(); val n = r.audit.entries().size
		assertTrue(r.rules.setHidden(mail, true).isOk)
		assertEquals(before, r.config.readText())
		assertEquals(n, r.audit.entries().size)
	}

	@Test fun `Google Play services and this app are never hidden from`() = blocking {
		val r = rig()
		for (app in listOf(gms, own, AppInfo("com.android.vending", "Play Store", 10102), AppInfo("com.google.android.gsf", "GSF", 10103))) {
			assertFalse(app.packageName, r.rules.setHidden(app, true).isOk)
		}
		assertTrue(denied(r).isEmpty())
		assertEquals(text, r.config!!.readText().trim())
		assertFalse("gms never in the template", "com.google.android.gms" in blocking { r.rules.rootTools() })
	}

	@Test fun `an app that holds root cannot be hidden from, because it would lose root`() = blocking {
		val r = rig()
		val result = r.rules.setHidden(termux, true)
		assertFalse(result.isOk)
		assertTrue(denied(r).isEmpty())
		assertEquals(text, r.config!!.readText().trim())
	}

	@Test fun `without HMA-OSS only the DenyList changes and the note says why`() = blocking {
		val r = rig(hma = false)
		val result = r.rules.setHidden(bank, true) as Outcome.Ok
		assertEquals("HMA-OSS is not installed", result.value)
		assertEquals(2, denied(r).size)
	}

	@Test fun `a config format this app does not know is left alone`() = blocking {
		val r = rig(config = text.replace("\"configVersion\":95", "\"configVersion\":96"))
		val result = r.rules.setHidden(bank, true) as Outcome.Ok
		assertTrue(result.value!!.contains("96"))
		assertEquals(2, denied(r).size)
		assertTrue(r.config!!.readText().contains("\"configVersion\":96"))
		assertFalse(r.config.resolveSibling("config.json.pre-edit.bak").exists())
	}

	@Test fun `a rule the user wrote is not replaced`() = blocking {
		val r = rig()
		val custom = AppInfo("com.example.allowonly", "Allow only", 10500)
		val result = r.rules.setHidden(custom, true) as Outcome.Ok
		assertTrue(result.value!!.contains("own rule"))
		assertEquals(HmaRule.CUSTOM, HmaConfig.rule(root(r), custom.packageName))
	}

	@Test fun `an engine without a DenyList still hides in HMA-OSS`() = blocking {
		val engine = FakeEngine(capabilities = Capability.entries.toSet() - Capability.DENYLIST)
		val r = rig(engine = engine)
		val result = r.rules.setHidden(mail, true) as Outcome.Ok
		assertTrue(result.value!!.contains("DenyList"))
		assertEquals(HmaRule.HIDDEN, HmaConfig.rule(root(r), mail.packageName))
	}

	@Test fun `syncing follows the apps that hold root, and does nothing before the first app is hidden`() = blocking {
		val r = rig()
		assertEquals(Outcome.Ok(false), r.rules.syncGrants())
		assertEquals(text, r.config!!.readText().trim())
		r.rules.setHidden(bank, true)
		assertEquals(Outcome.Ok(false), r.rules.syncGrants())
		r.engine.setGrant(Grant(10600, listOf("com.example.newtool"), Policy.ALLOW))
		assertEquals(Outcome.Ok(true), r.rules.syncGrants())
		assertTrue("com.example.newtool" in HmaConfig.templateApps(root(r)))
		// A grant that is only denied does not count.
		r.engine.setGrant(Grant(10601, listOf("com.example.denied"), Policy.DENY))
		assertEquals(Outcome.Ok(false), r.rules.syncGrants())
		assertFalse("com.example.denied" in HmaConfig.templateApps(root(r)))
	}

	@Test fun `the app list shows user apps, where each is hidden, and keeps hidden ones on top`() = blocking {
		val r = rig()
		r.rules.setHidden(mail, true)
		r.engine.addDeny(DenyEntry(bank.packageName, "com.example.bank"))
		val apps = r.rules.apps()
		assertEquals(listOf("com.example.bank", "com.example.mail", "com.termux"), apps.rows.map { it.app.packageName })
		val (b, m, t) = apps.rows
		assertTrue(m.hidden); assertFalse(m.partial)
		assertTrue(b.partial); assertFalse(b.hidden)
		assertTrue(t.holdsRoot)
		assertTrue(apps.layers.denyList && apps.layers.appList)
	}

	@Test fun `without HMA-OSS the switch means the DenyList alone`() = blocking {
		val r = rig(hma = false)
		r.rules.setHidden(mail, true)
		val row = r.rules.apps().rows.first { it.app == mail }
		assertTrue(row.hidden)
		assertNotNull(r.rules.apps().layers.appListNote)
	}

	@Test fun `the self-test input reads this device`() = blocking {
		val r = rig()
		r.rules.setHidden(mail, true)
		val input = r.rules.selfTestInput(mail)
		assertTrue(input.denyListed); assertEquals(HmaRule.HIDDEN, input.hmaRule); assertTrue(input.hmaInstalled)
		assertTrue("com.termux" in input.rootPackages || "com.termux" in input.hiddenPackages)
		assertEquals(HmaRule.NONE, rig().rules.selfTestInput(bank).hmaRule)
		assertNull(rig(hma = false).rules.selfTestInput(bank).hmaRule)
		assertEquals(FakeData.magiskStatus.zygisk, input.zygisk)
	}

	@Test fun `a settings file that changed since it was read is read again and the switch still lands`() = blocking {
		for (moves in 1..2) {
			val r = rig(meddle = moves)
			assertTrue("moved $moves time(s)", r.rules.setHidden(mail, true).isOk)
			assertEquals(moves + 1, r.shell!!.writes)
			assertEquals(HmaRule.HIDDEN, HmaConfig.rule(root(r), mail.packageName))
			assertEquals(setOf(DenyEntry(mail.packageName, "com.example.mail")), denied(r))
			assertTrue(r.audit.entries().none { !it.ok })
		}
	}

	@Test fun `a file that keeps changing fails cleanly with a plain message and the DenyList change is undone`() = blocking {
		val r = rig(meddle = Int.MAX_VALUE)
		val out = r.rules.setHidden(bank, true)
		val message = (out as Outcome.Err).error.message
		assertEquals("Couldn't update HMA-OSS. Try again", message)
		assertEquals("three tries, no more", 3, r.shell!!.writes)
		assertTrue("the DenyList is back as it was", denied(r).isEmpty())
		assertEquals(HmaRule.NONE, HmaConfig.rule(root(r), bank.packageName))
		// Turning off fails the same way and puts the entries back.
		r.shell.times = 0
		assertTrue(r.rules.setHidden(bank, true).isOk)
		r.shell.times = Int.MAX_VALUE
		assertTrue(r.rules.setHidden(bank, false) is Outcome.Err)
		assertEquals(setOf(DenyEntry(bank.packageName, "com.example.bank"), DenyEntry(bank.packageName, "com.example.bank:service")), denied(r))
		assertTrue(r.rules.apps().rows.first { it.app == bank }.hidden)
	}

	@Test fun `quick taps on three apps all land, one after the other, in the order they were tapped`() = blocking {
		val wallet = AppInfo("com.example.wallet", "Wallet", 10404)
		val r = rig(meddle = 1, extra = listOf(wallet))
		val rules = r.rules
		kotlinx.coroutines.coroutineScope {
			for (app in listOf(wallet, mail, bank)) launch { assertTrue(rules.setHidden(app, true).isOk) }
		}
		val config = root(r)
		for (app in listOf(wallet, mail, bank)) assertEquals(app.label, HmaRule.HIDDEN, HmaConfig.rule(config, app.packageName))
		val order = r.audit.entries().filter { it.detail == "hma" }.map { it.target }
		assertEquals(listOf("com.example.wallet", "com.example.mail", "com.example.bank"), order)
	}
}
