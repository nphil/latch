package net.nateshome.rootmanager.ui.components

import android.view.PointerIcon as AndroidPointerIcon
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldPaneScope
import androidx.compose.material3.adaptive.layout.rememberPaneExpansionState
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.ThreePaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.ui.theme.AppMotion
import kotlin.math.roundToInt

/**
 * Remembers how wide the list pane is, as a share of the width. One value is shared by every list-detail
 * screen. Back it with Settings (`AppSettings.listPaneFraction`) through [LocalPaneSizeStore]; expose [fraction]
 * as a StateFlow so a screen opens at the right width on its first frame.
 */
interface PaneSizeStore {
	/** The saved share (0..1), or null when the user has not chosen one (the default width applies). */
	val fraction: Flow<Float?>

	/** Saves the share; null forgets it, so the default applies again. */
	suspend fun save(fraction: Float?)
}

/** Keeps the share for this run only. */
class MemoryPaneSizeStore : PaneSizeStore {
	private val state = MutableStateFlow<Float?>(null)
	override val fraction: StateFlow<Float?> get() = state
	override suspend fun save(fraction: Float?) { state.value = fraction }
}

/** The store [ResizableListDetailScaffold] uses. The default lasts one run; the app provides its Settings-backed one. */
val LocalPaneSizeStore = staticCompositionLocalOf<PaneSizeStore> { MemoryPaneSizeStore() }

/** The list pane's limits and default, in dp so they hold on every window width. */
object PaneSplit {
	/** The list never gets narrower than this... */
	const val MinListDp = 320f

	/** ...nor wider than this share of the window. */
	const val MaxFraction = 0.6f

	/** On wide screens the list starts at 40% of the width, but at least this many dp, so titles fit. */
	const val DefaultFraction = 0.4f
	const val DefaultMinDp = 420f

	/** Keyboard step: 2% (10% with Ctrl). */
	const val Step = 0.02f

	fun min(widthDp: Float): Float = (MinListDp / widthDp).coerceAtMost(MaxFraction)

	fun clamp(fraction: Float, widthDp: Float): Float = fraction.coerceIn(min(widthDp), MaxFraction)

	fun default(widthDp: Float): Float = clamp(maxOf(DefaultFraction, DefaultMinDp / widthDp), widthDp)
}

/**
 * The one list-detail frame: a list pane and a detail pane side by side on wide windows (one at a time on
 * narrow ones), with a draggable divider between them. Drop-in for `NavigableListDetailPaneScaffold`.
 *
 * The list is 320 dp up to 60% of the width, continuous (no snapping). The share is saved in the
 * [LocalPaneSizeStore] and shared by every screen that uses this frame; double-tap the divider (or press Home on it)
 * to go back to the default. See [PaneResizeHandle] for the divider.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun <T> ResizableListDetailScaffold(
	navigator: ThreePaneScaffoldNavigator<T>,
	listPane: @Composable ThreePaneScaffoldPaneScope.() -> Unit,
	detailPane: @Composable ThreePaneScaffoldPaneScope.() -> Unit,
	modifier: Modifier = Modifier
) {
	val store = LocalPaneSizeStore.current
	val first = remember(store) { (store.fraction as? StateFlow<Float?>)?.value }
	val saved by store.fraction.collectAsState(first)
	val density = LocalDensity.current
	var widthDp by remember { mutableFloatStateOf(0f) }
	// While dragging (and until the store echoes the new value back) this is the width; otherwise the saved one.
	var live by remember { mutableStateOf<Float?>(null) }
	LaunchedEffect(saved) { live = null }
	val fraction = if (widthDp > 0f) PaneSplit.clamp(live ?: saved ?: PaneSplit.default(widthDp), widthDp) else null
	val expansion = rememberPaneExpansionState()
	SideEffect { fraction?.let { expansion.setFirstPaneProportion(it) } }
	val scope = rememberCoroutineScope()
	val now = rememberUpdatedState(fraction ?: 0f)

	Box(modifier.onSizeChanged { widthDp = it.width / density.density }) {
		NavigableListDetailPaneScaffold(
			navigator = navigator,
			listPane = listPane,
			detailPane = detailPane,
			paneExpansionState = expansion,
			paneExpansionDragHandle = {
				if (widthDp > 0f) {
					PaneResizeHandle(
						fraction = now.value,
						widthDp = widthDp,
						onChange = { live = PaneSplit.clamp(it, widthDp) },
						onCommit = { live?.let { f -> scope.launch { store.save(f) } } },
						onReset = { live = null; scope.launch { store.save(null) } }
					)
				}
			}
		)
	}
}

/**
 * The divider between the panes: a 4 x 40 dp rounded bar (outlineVariant at rest) centred in a 24 dp touch strip.
 * Pressed or dragged it turns primary, grows to 115% and gets a soft primary halo (the one glow in the look);
 * hover or keyboard focus show a lighter version of the same. Drag moves continuously; double-tap resets.
 * Screen readers get "Resize list" as an adjustable value; Left/Right arrows step it (Ctrl = 10%), Home resets.
 *
 * [onChange] reports the wanted share while dragging; [onCommit] is called when the drag ends (save then).
 */
@Composable
fun PaneResizeHandle(
	fraction: Float,
	widthDp: Float,
	onChange: (Float) -> Unit,
	onCommit: () -> Unit,
	onReset: () -> Unit,
	modifier: Modifier = Modifier
) {
	val source = remember { MutableInteractionSource() }
	val hovered by source.collectIsHoveredAsState()
	val focused by source.collectIsFocusedAsState()
	var pressed by remember { mutableStateOf(false) }
	var dragging by remember { mutableStateOf(false) }
	var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
	val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
	val min = PaneSplit.min(widthDp)
	val current = rememberUpdatedState(fraction)
	val change = rememberUpdatedState(onChange)
	val commit = rememberUpdatedState(onCommit)
	val reset = rememberUpdatedState(onReset)
	val widthPx = with(LocalDensity.current) { widthDp * density }
	val context = LocalContext.current
	val resizeIcon = remember(context) {
		runCatching { PointerIcon(AndroidPointerIcon.getSystemIcon(context, AndroidPointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW)) }.getOrNull()
	}

	Box(
		modifier
			.width(24.dp)
			.fillMaxHeight()
			.semantics {
				contentDescription = "Resize list"
				stateDescription = "${(fraction * 100).roundToInt()} percent of the width"
				progressBarRangeInfo = ProgressBarRangeInfo(fraction, min..PaneSplit.MaxFraction)
				setProgress { target -> change.value(target); commit.value(); true }
			}
			.onKeyEvent { e ->
				if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
				val step = if (e.isCtrlPressed) 0.1f else PaneSplit.Step
				when (e.key) {
					Key.DirectionLeft -> { change.value(current.value + if (rtl) step else -step); commit.value(); true }
					Key.DirectionRight -> { change.value(current.value + if (rtl) -step else step); commit.value(); true }
					Key.MoveHome -> { reset.value(); true }
					else -> false
				}
			}
			.focusable(interactionSource = source)
			.hoverable(source)
			.let { m -> if (resizeIcon != null) m.pointerHoverIcon(resizeIcon) else m }
			.onGloballyPositioned { coords = it }
			// Press look and double-tap reset.
			.pointerInput(Unit) {
				detectTapGestures(
					onPress = { pressed = true; tryAwaitRelease(); pressed = false },
					onDoubleTap = { reset.value() }
				)
			}
			// The drag reads the finger in window coordinates: the handle itself moves with the divider, so a
			// position inside it would shrink every step.
			.pointerInput(widthPx, rtl) {
				detectPaneDrag(
					rootX = { c -> coords?.localToRoot(c)?.x ?: c.x },
					onStart = { current.value },
					onMove = { start, dx -> change.value(start + (if (rtl) -dx else dx) / widthPx) },
					onDragging = { dragging = it },
					onEnd = { commit.value() }
				)
			}
	) {
		PaneHandleBar(pressed = pressed || dragging, hovered = hovered || focused, Modifier.fillMaxSize())
	}
}

/** The drag loop: slop first (so a tap is not a drag), then absolute window x relative to where the drag began. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.detectPaneDrag(
	rootX: (Offset) -> Float,
	onStart: () -> Float,
	onMove: (startFraction: Float, dxPx: Float) -> Unit,
	onDragging: (Boolean) -> Unit,
	onEnd: () -> Unit
) {
	awaitEachGesture {
		val down = awaitFirstDown(requireUnconsumed = false)
		val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
		val startX = rootX(down.position)
		val startFraction = onStart()
		onDragging(true)
		onMove(startFraction, rootX(slop.position) - startX)
		val finished = horizontalDrag(slop.id) { change ->
			onMove(startFraction, rootX(change.position) - startX)
			change.consume()
		}
		onDragging(false)
		if (finished) onEnd()
	}
}

/**
 * The divider's look. [pressed]: primary, 115%, halo. [hovered] (mouse, trackpad, keyboard focus): a lighter
 * primary, 105%, a faint halo. The colour follows [AppMotion.effects], the size [AppMotion.spatial].
 */
@Composable
internal fun PaneHandleBar(pressed: Boolean, hovered: Boolean, modifier: Modifier = Modifier) {
	val colors = MaterialTheme.colorScheme
	val strength = if (pressed) 1f else if (hovered) 0.5f else 0f
	val tint by animateColorAsState(lerp(colors.outlineVariant, colors.primary, if (pressed) 1f else if (hovered) 0.6f else 0f), AppMotion.effects(), label = "handle tint")
	val grow by animateFloatAsState(1f + 0.15f * strength, AppMotion.spatial(), label = "handle scale")
	val halo by animateFloatAsState(0.38f * strength, AppMotion.effects(), label = "handle halo")
	val haloColor = colors.primary
	Canvas(modifier) {
		val bar = Size(4.dp.toPx(), 40.dp.toPx())
		val c = Offset(size.width / 2f, size.height / 2f)
		scale(grow, grow, pivot = c) {
			if (halo > 0.001f) {
				// A soft primary glow behind the bar: a radial fade stretched tall, not a drop shadow.
				val r = 12.dp.toPx()
				scale(1f, 2.6f, pivot = c) {
					drawCircle(Brush.radialGradient(listOf(haloColor.copy(alpha = halo), Color.Transparent), center = c, radius = r), r, c)
				}
			}
			drawRoundRect(tint, Offset(c.x - bar.width / 2f, c.y - bar.height / 2f), bar, CornerRadius(bar.width / 2f))
		}
	}
}
