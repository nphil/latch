package net.nateshome.rootmanager.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.nateshome.rootmanager.ui.theme.SOFT_TINT
import net.nateshome.rootmanager.ui.theme.soft
import net.nateshome.rootmanager.ui.theme.tones

/** The shared sizes and shapes. One chip height, one button height, one shape each. */
object Tokens {
	/** Every chip and status pill: at least this tall. */
	val ChipHeight = 32.dp
	val ChipShape = CircleShape

	/** Every ordinary button. */
	val ButtonHeight = 48.dp

	/** Primary and danger buttons. */
	val PrimaryButtonHeight = 56.dp
	val ButtonShape = CircleShape

	/** Single-column content stops growing here and is centred. */
	val ContentMaxWidth = 840.dp

	/** The glyph of an empty state, on a [EmptyTile] disc. */
	val EmptyGlyph = 48.dp
	val EmptyTile = 96.dp

	/** Every tile, card and group on the canvas. */
	val CardShape = RoundedCornerShape(32.dp)
}

/** Caps single-column content at [maxWidth] and centres it on wide screens; full width on phones. */
fun Modifier.contentWidth(maxWidth: Dp = Tokens.ContentMaxWidth): Modifier =
	fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = maxWidth).fillMaxWidth()

/**
 * How an [ActionButton] looks. [Primary] is the one filled accent button of a surface (56 dp); [Tonal] is a
 * quiet raised pill (48 dp); [Danger] is an error container (56 dp); [DangerTonal] is error ink on a faint
 * error tint (48 dp). Role shows in ink and glyph, never in a second bright fill.
 */
enum class ActionStyle(val height: Dp) {
	Primary(Tokens.PrimaryButtonHeight),
	Tonal(Tokens.ButtonHeight),
	Danger(Tokens.PrimaryButtonHeight),
	DangerTonal(Tokens.ButtonHeight)
}

/**
 * The one button. Glyph first, one label. Several in a [EqualButtonRow] share the width.
 * [height] overrides the style's minimum (the Ask window uses 48 dp for Primary).
 */
@Composable
fun ActionButton(
	label: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	style: ActionStyle = ActionStyle.Tonal,
	glyph: ImageVector? = null,
	enabled: Boolean = true,
	height: Dp = style.height
) {
	val colors = MaterialTheme.colorScheme
	val tones = MaterialTheme.tones
	val m = modifier.heightIn(min = height)
	val pad = PaddingValues(horizontal = Space.S4)
	val content: @Composable RowScope.() -> Unit = {
		if (glyph != null) Icon(glyph, null, Modifier.size(20.dp))
		Text(label, Modifier.padding(start = if (glyph != null) Space.S2 else 0.dp), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
	}
	val flat = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp)
	when (style) {
		ActionStyle.Primary -> Button(onClick, m, enabled, shape = Tokens.ButtonShape, elevation = flat, contentPadding = pad, content = content)
		ActionStyle.Tonal -> Button(
			onClick, m, enabled, shape = Tokens.ButtonShape,
			colors = ButtonDefaults.buttonColors(containerColor = tones.raised, contentColor = colors.onSurface),
			elevation = ButtonDefaults.buttonElevation(tones.lift, tones.lift, tones.lift, tones.lift, 0.dp),
			contentPadding = pad, content = content
		)
		ActionStyle.Danger -> Button(
			onClick, m, enabled, shape = Tokens.ButtonShape,
			colors = ButtonDefaults.buttonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer),
			elevation = flat, contentPadding = pad, content = content
		)
		ActionStyle.DangerTonal -> Button(
			onClick, m, enabled, shape = Tokens.ButtonShape,
			colors = ButtonDefaults.buttonColors(containerColor = colors.error.copy(alpha = SOFT_TINT), contentColor = colors.error.soft()),
			elevation = flat, contentPadding = pad, content = content
		)
	}
}

/**
 * Two or three buttons on one line, exactly equal in width and height. Each lambda gets the
 * modifier to pass to its [ActionButton]; at large text the labels wrap but the buttons stay equal.
 */
@Composable
fun EqualButtonRow(vararg buttons: @Composable (Modifier) -> Unit, modifier: Modifier = Modifier) {
	Row(
		modifier.fillMaxWidth().height(IntrinsicSize.Min),
		horizontalArrangement = Arrangement.spacedBy(Space.S3),
		verticalAlignment = Alignment.CenterVertically
	) {
		buttons.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
	}
}
