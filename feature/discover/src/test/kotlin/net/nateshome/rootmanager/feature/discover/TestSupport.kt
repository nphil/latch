package net.nateshome.rootmanager.feature.discover

import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.engine.Module
import net.nateshome.rootmanager.core.engine.RootEngine
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** An engine whose installed modules a test can change, as an install would. Everything else is [base]. */
internal class ModulesEngine(private val base: RootEngine, var list: List<Module>) : RootEngine by base {
	override suspend fun modules(): Outcome<List<Module>> = Outcome.ok(list)
}

/** A real zip with a root `module.prop` (when [props] is not null), as a module download is. */
internal fun moduleZip(props: String?, extra: Int = 0): ByteArray {
	val out = ByteArrayOutputStream()
	ZipOutputStream(out).use { z ->
		if (props != null) {
			z.putNextEntry(ZipEntry("module.prop"))
			z.write(props.toByteArray())
			z.closeEntry()
		}
		z.putNextEntry(ZipEntry("service.sh"))
		z.write(ByteArray(extra + 8) { it.toByte() })
		z.closeEntry()
	}
	return out.toByteArray()
}
