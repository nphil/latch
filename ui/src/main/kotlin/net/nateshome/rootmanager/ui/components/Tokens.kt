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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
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

	/** The glyph of an empty state. */
	val EmptyGlyph = 64.dp
}

/** Caps single-column content at [maxWidth] and centres it on wide screens; full width on phones. */
fun Modifier.contentWidth(maxWidth: Dp = Tokens.ContentMaxWidth): Modifier =
	fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = maxWidth).fillMaxWidth()

/** How an [ActionButton] looks. [Primary] and [Danger] are the loud ones (56 dp); [Tonal] and [DangerTonal] are 48 dp. */
enum class ActionStyle(val height: Dp) {
	Primary(Tokens.PrimaryButtonHeight),
	Tonal(Tokens.ButtonHeight),
	Danger(Tokens.PrimaryButtonHeight),
	DangerTonal(Tokens.ButtonHeight)
}

/**
 * The one button. Glyph first, one label. Several in a [EqualButtonRow] share the width.
 * [height] overrides the style's minimum (the Ask window uses 60 dp).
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
	val m = modifier.heightIn(min = height)
	val pad = PaddingValues(horizontal = Space.S3)
	val content: @Composable RowScope.() -> Unit = {
		if (glyph != null) Icon(glyph, null, Modifier.size(20.dp))
		Text(label, Modifier.padding(start = if (glyph != null) Space.S2 else 0.dp), textAlign = TextAlign.Center)
	}
	when (style) {
		ActionStyle.Primary -> Button(onClick, m, enabled, shape = Tokens.ButtonShape, contentPadding = pad, content = content)
		ActionStyle.Tonal -> FilledTonalButton(onClick, m, enabled, shape = Tokens.ButtonShape, contentPadding = pad, content = content)
		ActionStyle.Danger -> Button(
			onClick, m, enabled, shape = Tokens.ButtonShape,
			colors = ButtonDefaults.buttonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer),
			contentPadding = pad, content = content
		)
		ActionStyle.DangerTonal -> FilledTonalButton(
			onClick, m, enabled, shape = Tokens.ButtonShape,
			colors = ButtonDefaults.filledTonalButtonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer),
			contentPadding = pad, content = content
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
