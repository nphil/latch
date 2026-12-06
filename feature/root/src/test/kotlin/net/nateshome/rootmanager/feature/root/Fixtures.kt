package net.nateshome.rootmanager.feature.root

import kotlinx.coroutines.Dispatchers
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.EngineStatus
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeInstalledApps
import java.io.File

val FakeApps = FakeInstalledApps()

const val NOW_MILLIS = FakeData.NOW_MILLIS

/** A view model's scope that runs inline: fake engines never suspend, so every action finishes before the call returns. */
val Inline = Dispatchers.Unconfined

fun newAudit(dir: File) = AuditLog(File(dir, "audit.jsonl"))

val zygiskPending: EngineStatus = FakeData.magiskStatus.copy(zygisk = false)

fun fakeEngine(status: EngineStatus = FakeData.magiskStatus) = FakeEngine(status = status)
