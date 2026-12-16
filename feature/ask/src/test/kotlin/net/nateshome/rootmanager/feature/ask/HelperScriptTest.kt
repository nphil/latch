package net.nateshome.rootmanager.feature.ask

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Runs the helper's real `service.sh` under `/bin/sh` against a fake log and a fake `am`.
 * Skipped where there is no `/bin/sh` or no GNU-style `stat -c`.
 */
class HelperScriptTest {
	@get:Rule val tmp = TemporaryFolder()

	private val service = File("src/helper/service.sh").absoluteFile
	private lateinit var base: File
	private lateinit var am: File
	private lateinit var amLog: File
	private lateinit var log: File

	private val activity = "net.nateshome.rootmanager/net.nateshome.rootmanager.feature.ask.AskActivity"

	@Before fun setUp() {
		assumeTrue("needs /bin/sh", File("/bin/sh").canExecute())
		assumeTrue("needs stat -c", ProcessBuilder("/bin/sh", "-c", "stat -c '%i %s' /bin/sh").start().waitFor() == 0)
		base = tmp.newFolder("rootmanager")
		log = File(tmp.root, "magisk.log")
		amLog = File(tmp.root, "am.log")
		am = File(tmp.root, "am").apply {
			// Drains stdin like a careless `am`: it must be given /dev/null, not the log stream.
			writeText(
				"""
				#!/bin/sh
				cat > /dev/null
				printf '%s\n' "${'$'}*" >> "${'$'}ASK_AM_LOG"
				if [ -n "${'$'}ASK_AM_TOUCH" ]; then echo x >> "${'$'}ASK_AM_TOUCH"; fi
				if [ -n "${'$'}ASK_AM_FAIL" ]; then echo "Error: Activity class does not exist"; exit 1; fi
				""".trimIndent() + "\n"
			)
			setExecutable(true)
		}
	}

	private fun env(): Map<String, String> =
		mapOf("ASK_BASE" to base.path, "ASK_AM" to am.path, "ASK_AM_LOG" to amLog.path, "ASK_POLL" to "0.1")

	/** Sources the service in library mode and runs [script] after it. */
	private fun sh(script: String, extra: Map<String, String> = emptyMap()): String {
		val pb = ProcessBuilder("/bin/sh", "-c", ". '${service.path}'\n$script").redirectErrorStream(true)
		pb.environment().putAll(env() + mapOf("ASK_LIB_ONLY" to "1") + extra)
		val p = pb.start()
		val out = p.inputStream.bufferedReader().readText()
		assertTrue("script timed out", p.waitFor(30, TimeUnit.SECONDS))
		assertEquals("script failed:\n$out", 0, p.exitValue())
		return out
	}

	private fun calls(): List<String> = if (amLog.exists()) amLog.readLines() else emptyList()
	private fun call(user: Int, uid: Int, app: String = activity) = "start --user $user -n $app --ei uid $uid"
	private fun line(uid: Any) = "12-05 15:34:53.035  1574  1596 W : su: request rejected ($uid)"
	private fun writeConf(conf: AskConf) = File(base, "ask.conf").writeText(conf.render())

	@Test fun aRefusedLineOpensTheWindowForThatUid() {
		sh("load_conf; now() { echo 1000; }; handle_line '${line(10357)}'")
		assertEquals(listOf(call(0, 10357)), calls())
		assertEquals("1000", File(base, "asked/10357").readText().trim())
	}

	@Test fun anotherAndroidUserGetsItsOwnUserFlag() {
		sh("load_conf; handle_line '${line(1010357)}'; handle_line '${line(1110358)}'")
		assertEquals(listOf(call(10, 1010357), call(11, 1110358)), calls())
	}

	@Test fun leadingZerosDoNotChangeTheUid() {
		sh("load_conf; handle_line '${line("010357")}'")
		assertEquals(listOf(call(0, 10357)), calls())
	}

	@Test fun rootAndUidsThatAreNeitherAppsNorTheShellAreSkippedBeforeAnyWindow() {
		for (uid in listOf(0, 1000, 1001, 1999, 2001, 9999, 20000, 90001, 100000, 99999999999)) sh("load_conf; handle_line '${line(uid)}'")
		assertEquals(emptyList<String>(), calls())
		assertFalse(File(base, "asked").list().orEmpty().isNotEmpty())
	}

	@Test fun theAdbShellOfAnyUserOpensTheWindow() {
		sh("load_conf; now() { echo 1000; }; handle_line '${line(2000)}'; handle_line '${line(1002000)}'; handle_line '${line("02000")}'")
		assertEquals(listOf(call(0, 2000), call(10, 1002000)), calls()) // the third line is the first uid again, inside 60 s
		assertEquals("1000", File(base, "asked/2000").readText().trim())
	}

	@Test fun theShellFollowsTheSameDenyAndModeRulesUnderItsBareAppId() {
		File(base, "multiuser").writeText("0\n")
		sh("load_conf; load_mode; handle_line '${line(1002000)}'")
		assertEquals(emptyList<String>(), calls()) // owner-only: another user's shell has no policy
		File(base, "multiuser").writeText("2\n")
		File(base, "deny").mkdirs()
		File(base, "deny/2000").writeText("0\n")
		sh("load_conf; load_mode; handle_line '${line(2000)}'; handle_line '${line(1002000)}'")
		assertEquals(emptyList<String>(), calls()) // a remembered deny of row 2000 covers the shell of every user
		File(base, "deny/2000").delete()
		File(base, "multiuser").writeText("1\n")
		sh("load_conf; load_mode; handle_line '${line(1002000)}'")
		assertEquals(listOf(call(0, 1002000)), calls())
	}

	@Test fun policyKeysOfSystemUidsAreTheBareAppId() {
		val out = sh(
			"""
			load_conf; MODE=2; policy_key 2000; policy_key 1002000; policy_key 10357; policy_key 1010357
			MODE=1; policy_key 1002000; MODE=0; policy_key 2000; policy_key 1002000 || echo none
			""".trimIndent()
		)
		assertEquals(listOf("2000", "2000", "10357", "1010357", "2000", "2000", "none"), out.lines().filter { it.isNotBlank() })
	}

	private fun proc(pid: Int, name: String, uid: Int, ppid: Int, start: Long, cmdline: String? = null) {
		val dir = File(tmp.root, "proc/$pid").apply { mkdirs() }
		File(dir, "status").writeText("Name:\t$name\nState:\tS (sleeping)\nPid:\t$pid\nPPid:\t$ppid\nUid:\t$uid\t$uid\t$uid\t$uid\nGid:\t$uid\t$uid\t$uid\t$uid\n")
		val fields = (listOf("S", "$ppid") + List(17) { "0" }).joinToString(" ")
		File(dir, "stat").writeText("$pid ($name) $fields $start 0 0\n")
		if (cmdline != null) File(dir, "cmdline").writeText(cmdline)
	}

	private fun procEnv() = mapOf("ASK_PROC" to File(tmp.root, "proc").path)

	@Test fun theParentOfTheNewestSuClientIsNamedByItsCommandLine() {
		proc(90, "sh", 2000, 1, 10, "sh\u0000-c\u0000old\u0000")
		proc(91, "sh", 2000, 1, 20, "/system/bin/sh\u0000-c\u0000su -c id\u0000")
		proc(100, "su", 2000, 90, 50)
		proc(200, "su", 2000, 91, 90)
		proc(300, "logcat", 2000, 91, 99, "logcat\u0000")
		proc(400, "su", 10357, 90, 95)
		assertEquals("/system/bin/sh -c su -c id", sh("requester_preview 2000", procEnv()).trim())
		sh("load_conf; handle_line '${line(2000)}'", procEnv())
		assertEquals(listOf(call(0, 2000) + " --es via /system/bin/sh -c su -c id"), calls())
	}

	@Test fun noSuClientOrAnUnreadableParentMeansNoExtraAtAll() {
		proc(300, "logcat", 2000, 1, 99, "logcat\u0000")
		proc(100, "su", 2000, 77, 70) // the newest client's parent is gone
		proc(101, "su", 2000, 1, 60) // an older one's parent is init
		assertEquals("", sh("requester_preview 2000", procEnv()).trim())
		sh("load_conf; handle_line '${line(2000)}'", procEnv())
		assertEquals(listOf(call(0, 2000)), calls())
		assertEquals("", sh("requester_preview 2000", mapOf("ASK_PROC" to File(tmp.root, "missing").path)).trim())
	}

	@Test fun thePreviewMasksSecretsAndStopsAtSixtyCharacters() {
		proc(91, "sh", 2000, 1, 20, "sh\u0000-c\u0000su\u0000--password\u0000hunter2\u0000API_TOKEN=abc\u0000Authorization:\u0000Bearer\u0000xyz\u0000")
		proc(100, "su", 2000, 91, 50)
		assertEquals("sh -c su --password *** API_TOKEN=*** Authorization: Bearer", sh("requester_preview 2000", procEnv()).trim())
		proc(92, "sh", 2000, 1, 30, "x".repeat(200))
		proc(101, "su", 2000, 92, 60)
		assertEquals("x".repeat(60), sh("requester_preview 2000", procEnv()).trim())
	}

	@Test fun textFromAProcessIsPassedAsOneLiteralArgumentNeverRunByTheShell() {
		val marker = File(tmp.root, "pwned")
		proc(91, "sh", 2000, 1, 20, "x\u0000;touch ${marker.path};\u0000`touch ${marker.path}`\u0000\$(touch ${marker.path})\u0000*\u0000'q\u0000")
		proc(100, "su", 2000, 91, 50)
		sh("load_conf; handle_line '${line(2000)}'", procEnv())
		assertFalse(marker.exists())
		assertEquals(1, calls().size)
		assertTrue(calls().single().startsWith(call(0, 2000) + " --es via x ;touch "))
	}

	@Test fun globsAndSubstitutionsInTheCommandLineStayLiteralText() {
		proc(91, "sh", 2000, 1, 20, "ls\u0000*\u0000`id`\u0000\$(id)\u0000'q\u0000")
		proc(100, "su", 2000, 91, 50)
		assertEquals("ls * `id` \$(id) 'q", sh("requester_preview 2000", procEnv()).trim())
	}

	@Test fun linesThatAreNotARefusedAttemptAreIgnored() {
		val lines = listOf(
			"12-05 15:34:50.001  1574  1574 I : Magisk 31.1(31100) daemon started",
			"su: request rejected (10357",
			"su: request rejected (abc)",
			"su: request rejected ()",
			"su: request rejected (10357x)",
			"su: request granted (10357)",
			"",
		)
		for (l in lines) sh("load_conf; handle_line '$l'")
		assertEquals(emptyList<String>(), calls())
	}

	@Test fun aRememberedDenySkipsTheWindow() {
		File(base, "deny").mkdirs()
		File(base, "deny/10357").writeText("")
		sh("load_conf; handle_line '${line(10357)}'; handle_line '${line(10358)}'")
		assertEquals(listOf(call(0, 10358)), calls())
	}

	@Test fun aDenyMarkerThatHasEndedIsIgnoredAndRemoved() {
		File(base, "deny").mkdirs()
		File(base, "deny/10357").writeText("2000\n")
		File(base, "deny/10358").writeText("2000\n")
		File(base, "deny/10359").writeText("0\n")
		sh(
			"""
			load_conf
			now() { echo 1999; }; handle_line '${line(10357)}'; handle_line '${line(10359)}'
			now() { echo 2000; }; handle_line '${line(10358)}'
			""".trimIndent()
		)
		// 10357 was still denied a second before its end; at 2000 the deny of 10358 is over, and 0 never ends.
		assertEquals(listOf(call(0, 10358)), calls())
		assertFalse(File(base, "deny/10358").exists())
		assertTrue(File(base, "deny/10357").exists())
	}

	@Test fun ownerOnlyIgnoresOtherUsersApps() {
		File(base, "multiuser").writeText("0\n")
		sh("load_conf; load_mode; handle_line '${line(1010357)}'; handle_line '${line(10357)}'")
		assertEquals(listOf(call(0, 10357)), calls())
	}

	@Test fun ownerManagedKeysDeniesByAppIdAndAsksTheOwner() {
		File(base, "multiuser").writeText("1\n")
		File(base, "deny").mkdirs()
		File(base, "deny/10357").writeText("0\n")
		sh("load_conf; load_mode; handle_line '${line(1010357)}'; handle_line '${line(1010358)}'")
		assertEquals(listOf(call(0, 1010358)), calls())
	}

	@Test fun userIndependentKeysByTheFullUidAndAsksThatUser() {
		File(base, "multiuser").writeText("2\n")
		File(base, "deny").mkdirs()
		File(base, "deny/10357").writeText("0\n")
		sh("load_conf; load_mode; handle_line '${line(1010357)}'")
		assertEquals(listOf(call(10, 1010357)), calls())
	}

	@Test fun aUidAskedInTheLastSixtySecondsIsSkipped() {
		sh(
			"""
			load_conf
			now() { echo 1000; }; handle_line '${line(10357)}'
			now() { echo 1059; }; handle_line '${line(10357)}'
			now() { echo 1001; }; handle_line '${line(10358)}'
			now() { echo 1060; }; handle_line '${line(10357)}'
			now() { echo 900; }; handle_line '${line(10357)}'
			""".trimIndent()
		)
		assertEquals(listOf(call(0, 10357), call(0, 10358), call(0, 10357), call(0, 10357)), calls())
	}

	@Test fun aBurstOfRefusalsOpensOneWindow() {
		val burst = log.apply { writeText(File("../../core/src/test/resources/fixtures/magisk_log.txt").readText()) }
		sh("load_conf; now() { echo 1000; }; while IFS= read -r l; do handle_line \"\$l\"; done < '${burst.path}'")
		assertEquals(listOf(call(0, 10357)), calls())
	}

	@Test fun aFailedStartIsNotRememberedSoTheNextAttemptTriesAgain() {
		sh("load_conf; now() { echo 1000; }; handle_line '${line(10357)}'; handle_line '${line(10357)}'", mapOf("ASK_AM_FAIL" to "1"))
		assertEquals(2, calls().size)
		assertFalse(File(base, "asked/10357").exists())
		assertTrue(File(base, "helper.log").readText().contains("start failed uid=10357 user=0"))
	}

	@Test fun theConfigNamesTheLogLineAndTheApp() {
		val conf = AskConf(logPath = "/data/x/su.log", pattern = "denied uid <uid> for su", appPackage = "net.nateshome.rootmanager.debug")
		writeConf(conf)
		assertEquals("/data/x/su.log|denied uid <uid> for su|net.nateshome.rootmanager.debug", sh("load_conf; echo \"\$LOG|\$PATTERN|\$APP\"").trim())
		sh("load_conf; handle_line 'x denied uid 10400 for su y'; handle_line '${line(10401)}'; handle_line 'denied uid 10402 for ls'")
		assertEquals(listOf(call(0, 10400, "net.nateshome.rootmanager.debug/net.nateshome.rootmanager.feature.ask.AskActivity")), calls())
	}

	@Test fun missingOrInvalidConfigKeepsTheMagiskDefaults() {
		assertEquals("/cache/magisk.log|su: request rejected (<uid>)|net.nateshome.rootmanager", sh("load_conf; echo \"\$LOG|\$PATTERN|\$APP\"").trim())
		File(base, "ask.conf").writeText("log=relative/path\npattern=no placeholder\napp=bad name;touch x\nunknown=1\n")
		assertEquals("/cache/magisk.log|su: request rejected (<uid>)|net.nateshome.rootmanager", sh("load_conf; echo \"\$LOG|\$PATTERN|\$APP\"").trim())
	}

	@Test fun followingTheLogHandlesNewLinesRotationAndTruncation() {
		writeConf(AskConf(logPath = log.path))
		log.writeText("${line(10401)}\n")
		sh(
			"""
			load_conf
			now() { echo 1000; }
			follow_once
			printf '%s\n' '${line(10402)}' '${line(10403)}' >> '${log.path}'
			follow_once
			follow_once
			mv '${log.path}' '${log.path}.1'
			printf '%s\n' '${line(10404)}' > '${log.path}'
			follow_once
			: > '${log.path}'
			printf '%s\n' 'su: request rejected (10405)' >> '${log.path}'
			follow_once
			""".trimIndent()
		)
		// 10401 was in the log before the helper started: history is not replayed.
		assertEquals(listOf(call(0, 10402), call(0, 10403), call(0, 10404), call(0, 10405)), calls())
	}

	@Test fun aLogThatAppearsLaterIsReadFromItsFirstLine() {
		writeConf(AskConf(logPath = log.path))
		sh(
			"""
			load_conf
			follow_once
			printf '%s\n' '${line(10401)}' > '${log.path}'
			follow_once
			""".trimIndent()
		)
		assertEquals(listOf(call(0, 10401)), calls())
	}

	@Test fun theRunningHelperFollowsTheLogAndSurvivesRotationAndASecondCopy() {
		writeConf(AskConf(logPath = log.path))
		log.writeText("")
		val copy = File(tmp.newFolder("modules", "rootmanager_helper"), "service.sh").also { service.copyTo(it) }
		fun start(): Process = ProcessBuilder("/bin/sh", copy.path).redirectErrorStream(true).apply { environment().putAll(env() + ("ASK_PM" to "/bin/false")) }.start()
		val first = start()
		try {
			waitFor("helper.pid") { File(base, "helper.pid").exists() }
			// The sweep runs right after the first poll (its failed package list is noted), so the log's starting position is taken.
			waitFor("the first poll") { File(base, "helper.log").takeIf { it.exists() }?.readText()?.contains("sweep skipped") == true }
			log.appendText("${line(10401)}\n")
			waitFor("first window") { calls() == listOf(call(0, 10401)) }

			log.renameTo(File(tmp.root, "magisk.log.bak"))
			log.writeText("${line(10402)}\n")
			waitFor("window after rotation") { calls().size == 2 }
			assertEquals(call(0, 10402), calls()[1])

			File(base, "deny").mkdirs()
			File(base, "deny/10403").writeText("")
			log.appendText("${line(10403)}\n${line(10404)}\n")
			waitFor("window after a skipped uid") { calls().size == 3 }
			assertEquals(call(0, 10404), calls()[2])

			val second = start()
			assertTrue("a second copy must exit", second.waitFor(10, TimeUnit.SECONDS))
			assertEquals(0, second.exitValue())
			assertTrue(first.isAlive)
		} finally {
			first.destroyForcibly()
		}
	}

	private fun waitFor(what: String, check: () -> Boolean) {
		val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
		while (!check()) {
			assertTrue("timed out waiting for $what; am calls: ${calls()}", System.nanoTime() < end)
			Thread.sleep(50)
		}
	}

	private fun sweepSetup(pmOut: String, pmRc: Int = 0, rows: String = "uid=10357\nuid=10400\nuid=1010500\nuid=2000\n"): Map<String, String> {
		val pm = File(tmp.root, "pm").apply { writeText("#!/bin/sh\nprintf '%s' '$pmOut'\nexit $pmRc\n"); setExecutable(true) }
		val mg = File(tmp.root, "magisk").apply {
			writeText("#!/bin/sh\ncase \"\$2\" in SELECT*) printf '$rows' ;; *) echo \"\$2\" >> '${File(tmp.root, "sql.log").path}' ;; esac\n")
			setExecutable(true)
		}
		return mapOf("ASK_PM" to pm.path, "ASK_MAGISK" to mg.path)
	}

	private fun sql(): List<String> = File(tmp.root, "sql.log").let { if (it.exists()) it.readLines() else emptyList() }

	@Test fun sweepDeletesOnlyRowsWithNoPackageInAnyUser() {
		sh("sweep_orphans", sweepSetup("package:a uid:10357\npackage:b uid:1010500\n"))
		assertEquals(listOf("DELETE FROM policies WHERE uid=10400"), sql())
		assertTrue(File(base, "helper.log").readText().contains("uid=10400"))
	}

	@Test fun sweepSkipsWhenThePackageListFailsOrIsEmpty() {
		sh("sweep_orphans", sweepSetup("package:a uid:10357\n", pmRc = 1))
		sh("sweep_orphans", sweepSetup(""))
		assertEquals(emptyList<String>(), sql())
	}

	private val receiver = "net.nateshome.rootmanager/net.nateshome.rootmanager.app.RootUseReceiver"
	private val broadcast = "broadcast --user 0 -n $receiver -f 0x20"

	/** A fake recorder folder (database + log) and a fake app folder for the copy. */
	private lateinit var recorder: File
	private lateinit var appDir: File
	private val wal get() = File(recorder, "sulogs.db-wal")

	private fun fakeRecorder() {
		recorder = tmp.newFolder("databases")
		appDir = tmp.newFolder("app")
		File(recorder, "sulogs.db").writeText("db")
		wal.writeText("w")
	}

	private fun ruEnv(vararg extra: Pair<String, String>) = mapOf(
		"ASK_RU_DIR" to recorder.path, "ASK_APPDIR" to appDir.path, "ASK_RU_DEBOUNCE" to "0.2",
		"ASK_RU_QUIET" to "1", "ASK_RU_RETRY" to "0.3", "ASK_RU_POLL" to "0.2"
	) + extra

	/** Polls [check] until it holds; the deadline is generous because a loaded machine is slow, not wrong. */
	private fun awaitTrue(what: String, seconds: Long = 20, check: () -> Boolean) {
		val end = System.nanoTime() + seconds * 1_000_000_000L
		while (!check()) {
			assertTrue("timed out waiting for $what", System.nanoTime() < end)
			Thread.sleep(25)
		}
	}

	/** Runs `root_use_watch` in the background while [during] drives it; stops it and everything it started after. */
	private fun watching(env: Map<String, String>, during: () -> Unit) {
		val pb = ProcessBuilder("/bin/sh", "-c", "echo \$\$ > '${File(tmp.root, "watch.pid").path}'\n. '${service.path}'\nroot_use_watch").redirectErrorStream(true)
		pb.environment().putAll(env() + mapOf("ASK_LIB_ONLY" to "1") + env)
		pb.redirectOutput(File("/dev/null"))
		val p = pb.start()
		try {
			during()
		} finally {
			val pid = File(tmp.root, "watch.pid").takeIf { it.exists() }?.readText()?.trim().orEmpty()
			if (pid.isNotEmpty()) {
				ProcessBuilder("/bin/sh", "-c", "k() { for c in \$(pgrep -P \$1); do k \$c; done; kill -9 \$1; }; k $pid").start().waitFor()
			}
			p.destroyForcibly()
			p.waitFor(10, TimeUnit.SECONDS)
		}
	}

	/** Changes the log's size, as a recorded row does. */
	private fun write(more: String = "more") = wal.appendText(more)

	@Test fun aBurstOfWatcherEventsCopiesTheHistoryOnceThenBroadcastsOnce() {
		fakeRecorder()
		val events = "c\t/db\tsulogs.db-wal\n".repeat(5)
		sh("load_conf; printf '$events' | root_use_events", ruEnv())
		awaitTrue("the broadcast") { calls().isNotEmpty() }
		assertEquals(listOf(broadcast), calls())
		val drop = File(appDir, "cache/sulog")
		assertEquals("db", File(drop, "sulogs.db").readText())
		assertEquals("w", File(drop, "sulogs.db-wal").readText())
		assertTrue(File(drop, "seq").readText().trim().matches(Regex("\\d+ .*")))
		assertTrue(drop.listFiles().none { it.name.startsWith(".t.") })
	}

	@Test fun anUnchangedHistoryIsNotCopiedOrBroadcastAgain() {
		fakeRecorder()
		sh("root_use_fire; root_use_fire", ruEnv("ASK_RU_QUIET" to "0"))
		assertEquals(listOf(broadcast), calls())
	}

	@Test fun aNewRowAfterTheQuietTimeIsBroadcastAgain() {
		fakeRecorder()
		sh("root_use_fire", ruEnv())
		write()
		Thread.sleep(1_200)
		sh("root_use_fire", ruEnv())
		assertEquals(listOf(broadcast, broadcast), calls())
		assertEquals("wmore", File(appDir, "cache/sulog/sulogs.db-wal").readText())
	}

	@Test fun eventsInsideTheQuietTimeAreTheEchoAndAreIgnored() {
		fakeRecorder()
		sh("root_use_fire", ruEnv("ASK_RU_QUIET" to "30"))
		write()
		sh("load_conf; printf 'c\\td\\tf\\n' | root_use_events; sleep 0.6", ruEnv("ASK_RU_QUIET" to "30"))
		assertEquals(listOf(broadcast), calls())
	}

	@Test fun aWatcherWhoseBroadcastsCauseMoreWritesSettlesToOneBroadcast() {
		fakeRecorder()
		val ready = File(tmp.root, "ino.ready")
		val events = File(tmp.root, "ino.events")
		val ino = File(tmp.root, "inotifyd").apply {
			// Reports a modification whenever the log's size changes, like the kernel would; keeps a count of what it reported.
			writeText(
				"#!/bin/sh\nd=\"\${2%:c}\"\nl=\"\$(stat -c %s \"\$d/sulogs.db-wal\")\"\n: > '${ready.path}'\n" +
					"while :; do c=\"\$(stat -c %s \"\$d/sulogs.db-wal\")\"; " +
					"if [ \"\$c\" != \"\$l\" ]; then l=\$c; echo e >> '${events.path}'; printf 'c\\t%s\\tsulogs.db-wal\\n' \"\$d\"; fi; sleep 0.05; done\n"
			)
			setExecutable(true)
		}
		// Every broadcast makes the fake `am` write to the log again (the app's own root request). The quiet time
		// is far longer than the echo can be late, so the test never depends on how fast the machine is.
		val env = ruEnv("ASK_INOTIFYD" to ino.path, "ASK_RU_QUIET" to "30", "ASK_RU_TIMEOUT" to "600", "ASK_AM_TOUCH" to wal.path)
		watching(env) {
			awaitTrue("the watcher to start") { ready.exists() }
			write("user")
			awaitTrue("the first broadcast") { calls().isNotEmpty() }
			// Wait for the echo to be reported (the user's write and the echo are two events), then let it be handled.
			awaitTrue("the echo write to be reported") { events.exists() && events.readLines().size >= 2 }
			Thread.sleep(1_000)
		}
		assertEquals(listOf(broadcast), calls())
	}

	@Test fun atMostTwelveBroadcastsAMinuteThenAQuietBackoff() {
		fakeRecorder()
		val loop = (1..15).joinToString("; ") { "echo r >> '${wal.path}'; root_use_fire" }
		sh(loop, ruEnv("ASK_RU_QUIET" to "0", "ASK_RU_BACKOFF" to "3600"))
		assertEquals(12, calls().size)
		val until = File(base, "ru.quiet").readText().trim().toLong()
		assertTrue(until > System.currentTimeMillis() / 1000 + 1800)
	}

	@Test fun withNoticesOffNothingIsCopiedOrBroadcast() {
		fakeRecorder()
		File(base, "ask.conf").writeText("app=net.nateshome.rootmanager\nrootuse=0\n")
		sh("root_use_fire", ruEnv())
		assertEquals(emptyList<String>(), calls())
		assertFalse(File(appDir, "cache/sulog/seq").exists())
	}

	@Test fun aTooBigHistoryIsNotCopiedAndNothingIsBroadcast() {
		fakeRecorder()
		sh("root_use_fire", ruEnv("ASK_RU_MAX" to "1"))
		assertEquals(emptyList<String>(), calls())
		assertFalse(File(appDir, "cache/sulog/seq").exists())
	}

	@Test fun theWatcherWaitsForTheRecorderFolderThenWatchesIt() {
		fakeRecorder()
		val missing = File(tmp.root, "later")
		val ino = File(tmp.root, "inotifyd2").apply {
			writeText("#!/bin/sh\nprintf 'c\\t%s\\tsulogs.db-wal\\n' \"\${2%:c}\"\nsleep 5\n")
			setExecutable(true)
		}
		val env = ruEnv("ASK_RU_DIR" to missing.path, "ASK_INOTIFYD" to ino.path, "ASK_RU_TIMEOUT" to "1")
		watching(env) {
			missing.mkdirs()
			File(missing, "sulogs.db").writeText("db")
			awaitTrue("a broadcast once the folder exists") { calls().isNotEmpty() }
		}
		assertTrue(calls().isNotEmpty())
		assertTrue(calls().all { it == broadcast })
	}

	@Test fun withoutInotifydThePollNoticesAChangedLog() {
		fakeRecorder()
		watching(ruEnv("ASK_INOTIFYD" to "no-such-inotifyd")) {
			// The poll takes its starting stamp when it starts; keep changing the log until it notices.
			awaitTrue("the poll to notice a change") { write(); Thread.sleep(100); calls().isNotEmpty() }
		}
		assertTrue(calls().all { it == broadcast })
	}
}
