package net.nateshome.rootmanager.feature.engines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.HoldToConfirmButton
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.SectionCard
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill

/** What this write does, in one sentence, for the confirm screen. */
fun consequence(op: WriteOp, partition: String): String = when (op) {
	WriteOp.DIRECT -> "Replaces $partition with a patched copy. If the patched image does not boot, restore the stock image from a computer with fastboot."
	WriteOp.INACTIVE_SLOT -> "Replaces $partition, the slot that is not running, with a patched copy. The device keeps running as it is. Magisk then tries to make that slot the next one to boot, and the result says whether that worked."
	WriteOp.RESTORE -> "Puts the saved stock $partition back. The engine stops working until it is installed again."
	WriteOp.UNINSTALL -> "Removes the engine, puts the stock $partition (and the images listed below) back, then restarts."
}

/**
 * D4: one boot image write on its own screen. Names the partitions and slot that were read from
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
			Row(
				Modifier.fillMaxWidth().heightIn(min = 56.dp),
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(Space.S3)
			) {
				CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
				SubtleText("Checking the partitions")
			}
		} else {
			HoldToConfirmButton(label = holdLabel(w.op, image.partition), onConfirmed = onConfirm, hint = "Hold to confirm")
			ActionButton("Cancel", onCancel, Modifier.fillMaxWidth(), ActionStyle.Tonal)
		}
	}) {
		ScreenHeader(opTitle(w.op), onBack = if (page.busy) null else onCancel)
		Banner(consequence(w.op, image.partition), kind = BannerKind.Caution)
		SectionCard("Boot image") {
			Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
				Text(image.partition, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
				SubtleText(slotWord, Modifier.weight(1f))
			}
			MonoText(image.device)
			Text("${w.release.version}  \u00b7  ${w.release.asset.name}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
			MonoText(shortHash(w.verification.sha256))
			FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
				if (w.plan.backup.present) StatusPill(StatusKind.Ok, "Stock backup") else StatusPill(StatusKind.Warn, "No stock backup")
				when {
					w.verification.signerPinned -> StatusPill(StatusKind.Ok, "Signer verified")
					w.verification.digestChecked -> StatusPill(StatusKind.Ok, "Checksum verified")
					else -> StatusPill(StatusKind.Warn, "Not signature-checked")
				}
			}
		}
		if (w.alsoWritten.isNotEmpty()) {
			SectionCard("Also written") {
				w.alsoWritten.forEach { other ->
					Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
						Text(other.partition, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
						MonoText(other.device, Modifier.weight(1f))
					}
				}
			}
		}
		TestedRange.warning("Release", w.release.version, page.card.tested)?.let { Banner(it, kind = BannerKind.Caution) }
		if (w.op == WriteOp.RESTORE && !w.plan.backup.present) {
			Banner("There is no stock backup to restore. The restore will fail without writing.", kind = BannerKind.Blocked)
		}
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
