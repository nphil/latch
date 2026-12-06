package net.nateshome.rootmanager.feature.engines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.HoldToConfirmButton
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill

/** What this write does, in one sentence, for the confirm screen. */
fun consequence(op: WriteOp, partition: String): String = when (op) {
	WriteOp.DIRECT -> "Replaces $partition with a patched copy. If the patched image does not boot, restore the stock image from a computer with fastboot."
	WriteOp.INACTIVE_SLOT -> "Replaces $partition, the slot that is not running, with a patched copy. The device keeps running as it is. Magisk then tries to make that slot the next one to boot, and the result says whether that worked."
	WriteOp.RESTORE -> "Puts the saved stock $partition back. The engine stops working until it is installed again."
	WriteOp.UNINSTALL -> "Removes the engine and puts the stock $partition back, with the other images listed here when it has a backup of them, then restarts the device."
}

/**
 * D4: one boot image write on its own screen. Names the partition and slot that were read from
 * the device, shows whether a stock backup exists, and needs a deliberate hold. Nothing is written
 * until [onConfirm] fires.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BootWriteScreen(page: Page.ConfirmWrite, modifier: Modifier = Modifier, onCancel: () -> Unit = {}, onConfirm: () -> Unit = {}) {
	val w = page.write
	val image = w.image
	val slotWord = when {
		image.slot.isEmpty() -> "no slot"
		w.op == WriteOp.INACTIVE_SLOT -> "slot ${image.slot.trimStart('_')}, not running"
		else -> "slot ${image.slot.trimStart('_')}, running"
	}
	PageColumn(modifier, bottomBar = {
		if (page.busy) {
			androidx.compose.foundation.layout.Row(
				Modifier.fillMaxWidth().heightIn(min = 56.dp),
				verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(Space.S3)
			) {
				CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
				SubtleText("Checking the partitions")
			}
		} else {
			HoldToConfirmButton(label = holdLabel(w.op, image.partition), onConfirmed = onConfirm, hint = "Hold to confirm")
			TextButton(onClick = onCancel, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Cancel") }
		}
	}) {
		BackHeader(opTitle(w.op), if (page.busy) null else onCancel)
		SectionCard("Boot image") {
			LabeledValue("Partition") {
				Text(image.partition, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
				SubtleText(slotWord)
			}
			LabeledValue("Device") { MonoText(image.device) }
			LabeledValue("Stock backup") {
				if (w.plan.backup.present) {
					StatusPill(StatusKind.Ok, "Backup found")
					MonoText(w.plan.backup.location)
				} else {
					StatusPill(StatusKind.Warn, "No backup found")
				}
			}
		}
		if (!w.plan.backup.present && w.op != WriteOp.RESTORE) {
			NoteRow(StatusKind.Warn, "No stock backup was found on this device. The install makes one before it patches, but you cannot restore an image that was never saved.")
		}
		if (w.op == WriteOp.RESTORE && !w.plan.backup.present) {
			NoteRow(StatusKind.Bad, "There is no stock backup to restore. The restore will fail without writing.")
		}
		if (w.alsoWritten.isNotEmpty()) {
			SectionCard("Also written") {
				w.alsoWritten.forEach { other ->
					LabeledValue(other.partition) { MonoText(other.device) }
				}
				SubtleText("The uninstaller puts these stock images back too when it has a backup of them. Only the partitions listed here can be written.")
			}
		}
		SectionCard("Package") {
			LabeledValue("Release") { Text("${w.release.version}  ·  ${w.release.asset.name}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface) }
			LabeledValue("SHA-256") { SelectionContainer { MonoText(w.verification.sha256) } }
			FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				if (w.verification.signerPinned) StatusPill(StatusKind.Ok, "Signer matches the pin")
				if (w.verification.digestChecked) StatusPill(StatusKind.Ok, "Matches GitHub's checksum")
			}
		}
		page.card.let { card ->
			TestedRange.warning("Release", w.release.version, card.tested)?.let { NoteRow(StatusKind.Warn, it) }
		}
		NoteRow(StatusKind.Warn, consequence(w.op, image.partition))
	}
}

fun opTitle(op: WriteOp): String = when (op) {
	WriteOp.DIRECT -> "Install to this slot"
	WriteOp.INACTIVE_SLOT -> "Install to the other slot"
	WriteOp.RESTORE -> "Restore stock image"
	WriteOp.UNINSTALL -> "Uninstall"
}

fun holdLabel(op: WriteOp, partition: String): String = when (op) {
	WriteOp.DIRECT, WriteOp.INACTIVE_SLOT -> "Hold to write $partition"
	WriteOp.RESTORE -> "Hold to restore $partition"
	WriteOp.UNINSTALL -> "Hold to uninstall"
}
