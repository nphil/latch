package net.nateshome.rootmanager.feature.modules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.filter
import net.nateshome.rootmanager.ui.components.ActionButton
import net.nateshome.rootmanager.ui.components.Banner
import net.nateshome.rootmanager.ui.components.BannerKind
import net.nateshome.rootmanager.ui.components.ActionStyle
import net.nateshome.rootmanager.ui.components.ChipOption
import net.nateshome.rootmanager.ui.components.EqualButtonRow
import net.nateshome.rootmanager.ui.components.FilterChipRow
import net.nateshome.rootmanager.ui.components.ScreenHeader
import net.nateshome.rootmanager.ui.components.Space
import net.nateshome.rootmanager.ui.components.contentWidth
import net.nateshome.rootmanager.ui.components.Tokens
import net.nateshome.rootmanager.ui.components.StatusKind
import net.nateshome.rootmanager.ui.components.StatusPill
import net.nateshome.rootmanager.ui.icons.AppIcons
import net.nateshome.rootmanager.ui.theme.MonoTextStyle
import net.nateshome.rootmanager.ui.theme.status
import net.nateshome.rootmanager.ui.theme.tones

internal fun AnsiLine.annotated(dark: Boolean): AnnotatedString = buildAnnotatedString {
	append(text)
	for (s in spans) {
		addStyle(
			SpanStyle(
				color = AnsiColorCode.argb(s.fg, dark)?.let { Color(it) } ?: Color.Unspecified,
				background = AnsiColorCode.argb(s.bg, dark)?.let { Color(it) } ?: Color.Unspecified,
				fontWeight = if (s.bold) FontWeight.Bold else null,
				textDecoration = if (s.underline) TextDecoration.Underline else null,
			),
			s.start, s.end,
		)
	}
}

/**
 * Console output with ANSI colours. Follows the tail while lines arrive; scrolling up stops
 * following, and the jump button (or scrolling back to the end) resumes it.
 */
@Composable
fun AnsiConsole(lines: List<AnsiLine>, modifier: Modifier = Modifier) {
	val state = rememberLazyListState()
	var follow by remember { mutableStateOf(true) }
	LaunchedEffect(lines.size, follow) {
		if (follow && lines.isNotEmpty()) state.scrollToItem(lines.lastIndex)
	}
	LaunchedEffect(state) {
		androidx.compose.runtime.snapshotFlow { state.isScrollInProgress }.filter { !it }.collect {
			follow = !state.canScrollForward
		}
	}
	val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
	val bad = MaterialTheme.status.bad
	val normal = MaterialTheme.colorScheme.onSurface
	Surface(modifier.fillMaxWidth(), shape = Tokens.CardShape, color = MaterialTheme.tones.well) {
		Box {
			SelectionContainer {
				LazyColumn(state = state, contentPadding = PaddingValues(Space.S4), modifier = Modifier.fillMaxSize()) {
					itemsIndexed(lines, key = { i, _ -> i }) { _, line ->
						val text = remember(line, dark) { line.annotated(dark) }
						Text(text, style = MonoTextStyle, color = if (line.error) bad else normal)
					}
				}
			}
			if (!follow) {
				FilledTonalIconButton(
					onClick = { follow = true },
					Modifier.align(Alignment.BottomEnd).padding(Space.S3),
				) { Icon(AppIcons.ChevronDown, "Jump to end") }
			}
		}
	}
}

private fun JobPhase.pill(): Triple<StatusKind, String, androidx.compose.ui.graphics.vector.ImageVector> = when (this) {
	JobPhase.Queued -> Triple(StatusKind.Off, "Waiting", AppIcons.Clock)
	JobPhase.Running -> Triple(StatusKind.Info, "Running", AppIcons.Play)
	JobPhase.Done -> Triple(StatusKind.Ok, "Done", AppIcons.Check)
	is JobPhase.Failed -> Triple(StatusKind.Bad, "Failed", AppIcons.Close)
}

/**
 * The full console: title and status, the install queue when there is more than one job, the output,
 * then Save log and Close (and Reboot when an install finished and something waits for a reboot).
 * Leaving while a job runs asks first; the job keeps running either way.
 */
@Composable
fun ConsoleScreen(
	console: ConsoleState,
	rebootPending: Boolean,
	onClose: () -> Unit,
	onSelectJob: (Int) -> Unit,
	onSaveLog: () -> Unit,
	onReboot: () -> Unit,
	onChooseApps: (String) -> Unit,
	onRetry: () -> Unit = {},
	modifier: Modifier = Modifier,
) {
	var warn by remember { mutableStateOf(false) }
	val leave = { if (console.running) warn = true else onClose() }
	BackHandler(onBack = leave)
	val job = console.current
	Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
		Column(Modifier.contentWidth().padding(Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
			ScreenHeader(job?.title.orEmpty(), onBack = leave, actions = {
				if (job != null) {
					val (kind, label, glyph) = job.phase.pill()
					StatusPill(kind, label, glyph = glyph, labelVisible = false)
				}
			})
			if (console.jobs.size > 1) {
				FilterChipRow(
					console.jobs.mapIndexed { i, j -> ChipOption(i.toString(), j.title, j.phase.pill().third) },
					setOf(console.selected.toString()),
					onToggle = { onSelectJob(it.toInt()) },
				)
			}
			if (job?.phase == JobPhase.Running) LinearProgressIndicator(Modifier.fillMaxWidth())
			AnsiConsole(job?.lines.orEmpty(), Modifier.weight(1f))
			val finished = job?.phase?.finished == true
			val done = job?.phase == JobPhase.Done && job.kind == JobKind.INSTALL
			if (console.jobs.none { !it.phase.finished }) {
				val summary = console.summary(rebootPending)
				if (summary != null) {
					// Several installs end in one line and one next step, not one card per module.
					Banner(
						summary.text,
						kind = if (summary.reboot) BannerKind.Caution else BannerKind.Info,
						glyph = if (summary.reboot) AppIcons.Power else AppIcons.Check,
						actionLabel = if (summary.reboot) "Reboot to apply" else null, onAction = onReboot,
					)
				}
				val pkg = job?.xposedPackage
				if (done && pkg != null) {
					Banner("Installed", kind = BannerKind.Info, glyph = AppIcons.Check, actionLabel = "Turn on and choose apps", onAction = { onChooseApps(pkg) })
				} else if (done && summary == null) {
					if (rebootPending) Banner("Installed", kind = BannerKind.Caution, glyph = AppIcons.Power, actionLabel = "Reboot to apply", onAction = onReboot)
					else Banner("Installed", kind = BannerKind.Info, glyph = AppIcons.Check)
				}
				val failed = console.failedInstalls
				if (failed.isNotEmpty()) {
					val first = failed.first()
					val why = if (failed.size == 1) "${first.title} failed: ${first.failure}" else "${failed.size} installs failed, for example ${first.title}: ${first.failure}"
					Banner(why, kind = BannerKind.Blocked, actionLabel = "Try again", onAction = onRetry)
				}
			}
			EqualButtonRow(
				*buildList<@Composable (Modifier) -> Unit> {
					add { m -> ActionButton("Save log", onSaveLog, m, glyph = AppIcons.Download) }
										if (finished) add { m -> ActionButton("Close", leave, m, glyph = AppIcons.Check) }
				}.toTypedArray()
			)
		}
	}
	if (warn) {
		AlertDialog(
			onDismissRequest = { warn = false },
			icon = { Icon(AppIcons.Warning, null, tint = MaterialTheme.status.warn) },
			title = { Text("Still running") },
			text = { Text("Leaving does not stop it. Open it again from the list.") },
			confirmButton = { TextButton(onClick = { warn = false }) { Text("Stay") } },
			dismissButton = { TextButton(onClick = { warn = false; onClose() }) { Text("Leave") } },
		)
	}
}
