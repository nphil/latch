package net.nateshome.rootmanager.feature.root

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.icons.AppIcons

/** "Owner" for Android user 0, "User 10" otherwise. */
internal fun userText(userId: Int): String = if (userId == 0) "Owner (user 0)" else "User $userId"

/**
 * Who would get root, before it is granted: every package name on the uid (a label alone can be
 * faked), the Android user, whether other apps share the uid, and for how long. Nothing is written until Allow.
 */
@Composable
internal fun GrantConfirmDialog(confirm: GrantConfirm, onConfirm: () -> Unit, onCancel: () -> Unit) {
	val owner = confirm.owner
	AlertDialog(
		onDismissRequest = onCancel,
		icon = { Icon(AppIcons.Root, null) },
		title = { Text(if (owner.isShared) "Allow root for ${owner.packages.size} apps?" else "Allow root?") },
		text = {
			Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
				Text("Package${if (owner.isShared) "s" else ""}", style = MaterialTheme.typography.titleSmall)
				owner.packages.forEachIndexed { i, pkg ->
					Column {
						Text(pkg, style = MaterialTheme.typography.bodyLarge)
						owner.labels.getOrNull(i)?.takeIf { it != pkg }?.let {
							Text("Calls itself $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
						}
					}
				}
				if (owner.isShared) {
					Text(
						"These apps share one uid, so all of them get root.",
						style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error
					)
				}
				Text("Android user: ${userText(owner.userId)} · uid ${owner.uid}", style = MaterialTheme.typography.bodyMedium)
				Text("Duration: ${confirm.durationText}", style = MaterialTheme.typography.bodyMedium)
			}
		},
		confirmButton = { TextButton(onClick = onConfirm, Modifier.heightIn(min = Space.Target)) { Text("Allow") } },
		dismissButton = { TextButton(onClick = onCancel, Modifier.heightIn(min = Space.Target)) { Text("Cancel") } }
	)
}

/** Why the last change did nothing, until dismissed. */
@Composable
internal fun MessageDialog(message: String?, onDismiss: () -> Unit) {
	if (message == null) return
	AlertDialog(
		onDismissRequest = onDismiss,
		icon = { Icon(AppIcons.Warning, null) },
		title = { Text("Nothing was changed") },
		text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
		confirmButton = { TextButton(onClick = onDismiss, Modifier.heightIn(min = Space.Target)) { Text("OK") } }
	)
}
