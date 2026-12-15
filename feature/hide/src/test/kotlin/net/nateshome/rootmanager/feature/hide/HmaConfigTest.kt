package net.nateshome.rootmanager.feature.hide

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HmaConfigTest {
	private val fixture = HmaConfig.parse(resourceText("hma-config-default.json"))!!
	private val tools = setOf("com.topjohnwu.magisk", "com.termux", "net.example.manager")

	private fun scope(root: JsonObject, pkg: String) = root["scope"]!!.jsonObject[pkg]!!.jsonObject

	@Test fun `adding an app writes a full rule and keeps everything else`() {
		val next = HmaConfig.addApp(fixture, "com.example.bank", tools)!!
		// Unknown fields, the user's template and the user's rules are untouched.
		assertEquals(fixture["futureTopLevelField"], next["futureTopLevelField"])
		assertEquals(fixture["templates"]!!.jsonObject["Banking"], next["templates"]!!.jsonObject["Banking"])
		assertEquals(fixture["scope"]!!.jsonObject["com.example.wallet"], scope(next, "com.example.wallet"))
		assertEquals(fixture["scope"]!!.jsonObject["com.example.allowonly"], scope(next, "com.example.allowonly"))
		assertEquals(fixture.keys.toList(), next.keys.toList())
		// The new rule has every field HMA-OSS writes, in blacklist mode, with our template and presets.
		val rule = scope(next, "com.example.bank")
		assertEquals(listOf("useWhitelist", "excludeSystemApps", "hideInstallationSource", "hideSystemInstallationSource", "excludeTargetInstallationSource",
			"invertActivityLaunchProtection", "excludeVoldIsolation", "restrictedZygotePermissions", "applyTemplates", "applyPresets", "applySettingTemplates",
			"applySettingsPresets", "extraSettings", "extraAppList", "extraOppositeAppList"), rule.keys.toList())
		assertEquals(JsonPrimitive(false), rule["useWhitelist"])
		assertEquals(JsonArray(listOf(JsonPrimitive(HmaConfig.TEMPLATE))), rule["applyTemplates"])
		assertEquals(JsonArray(HmaConfig.PRESETS.map(::JsonPrimitive)), rule["applyPresets"])
		val tpl = next["templates"]!!.jsonObject[HmaConfig.TEMPLATE]!!.jsonObject
		assertEquals(JsonPrimitive(false), tpl["isWhitelist"])
		assertEquals(JsonArray(tools.sorted().map(::JsonPrimitive)), tpl["appList"])
		assertEquals(HmaRule.HIDDEN, HmaConfig.rule(next, "com.example.bank"))
		// It round-trips through text unchanged.
		assertEquals(next, HmaConfig.parse(HmaConfig.encode(next)))
	}

	@Test fun `adding to an app that has its own blacklist rule only adds the template`() {
		val next = HmaConfig.addApp(fixture, "com.example.wallet", tools)!!
		val rule = scope(next, "com.example.wallet")
		assertEquals(JsonArray(listOf(JsonPrimitive("Banking"), JsonPrimitive(HmaConfig.TEMPLATE))), rule["applyTemplates"])
		assertEquals(JsonArray(listOf(JsonPrimitive("com.example.extra"))), rule["extraAppList"])
		assertEquals(JsonPrimitive(true), rule["hideInstallationSource"])
		assertEquals(JsonArray(emptyList()), rule["applyPresets"])
	}

	@Test fun `an allow-list rule is the user's own and is never edited`() {
		assertEquals(HmaRule.CUSTOM, HmaConfig.rule(fixture, "com.example.allowonly"))
		assertNull(HmaConfig.addApp(fixture, "com.example.allowonly", tools))
		assertEquals(fixture, HmaConfig.removeApp(fixture, "com.example.allowonly"))
	}

	@Test fun `adding twice changes nothing the second time`() {
		val once = HmaConfig.addApp(fixture, "com.example.bank", tools)!!
		assertEquals(once, HmaConfig.addApp(once, "com.example.bank", tools))
	}

	@Test fun `removing the last app restores the original config exactly`() {
		val added = HmaConfig.addApp(fixture, "com.example.bank", tools)!!
		assertEquals(fixture, HmaConfig.removeApp(added, "com.example.bank"))
		assertFalse(HmaConfig.hasTemplate(HmaConfig.removeApp(added, "com.example.bank")))
	}

	@Test fun `removing one of two keeps the template for the other`() {
		var c = HmaConfig.addApp(fixture, "com.example.bank", tools)!!
		c = HmaConfig.addApp(c, "com.example.mail", tools)!!
		val after = HmaConfig.removeApp(c, "com.example.bank")
		assertEquals(setOf("com.example.mail"), HmaConfig.hiddenApps(after))
		assertTrue(HmaConfig.hasTemplate(after))
		assertEquals(HmaRule.NONE, HmaConfig.rule(after, "com.example.bank"))
	}

	@Test fun `removing from an app with its own rule keeps that rule`() {
		val added = HmaConfig.addApp(fixture, "com.example.wallet", tools)!!
		val after = HmaConfig.removeApp(added, "com.example.wallet")
		assertEquals(fixture["scope"]!!.jsonObject["com.example.wallet"], scope(after, "com.example.wallet"))
	}

	@Test fun `a rule the user extended stays when the template is taken off`() {
		val added = HmaConfig.addApp(fixture, "com.example.bank", tools)!!
		val edited = JsonObject(added.toMutableMap().also {
			val s = added["scope"]!!.jsonObject.toMutableMap()
			s["com.example.bank"] = JsonObject(scope(added, "com.example.bank").toMutableMap().also { r -> r["hideInstallationSource"] = JsonPrimitive(true) })
			it["scope"] = JsonObject(s)
		})
		val after = HmaConfig.removeApp(edited, "com.example.bank")
		assertNotNull(after["scope"]!!.jsonObject["com.example.bank"])
		assertEquals(JsonPrimitive(true), scope(after, "com.example.bank")["hideInstallationSource"])
		assertEquals(JsonArray(emptyList()), scope(after, "com.example.bank")["applyTemplates"])
	}

	@Test fun `unreadable text is not a config`() {
		assertNull(HmaConfig.parse("not json"))
		assertNull(HmaConfig.parse("[1,2]"))
	}
}
