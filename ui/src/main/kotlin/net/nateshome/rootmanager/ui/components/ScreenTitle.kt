package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** Page title with an optional one-line summary and a trailing action. */
@Composable
fun ScreenTitle(
	title: String,
	modifier: Modifier = Modifier,
	summary: String? = null,
	trailing: (@Composable () -> Unit)? = null
) {
	Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
			Text(title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
			if (summary != null) {
				Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
			}
		}
		trailing?.invoke()
	}
}
