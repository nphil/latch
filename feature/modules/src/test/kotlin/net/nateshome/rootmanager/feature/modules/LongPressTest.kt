package net.nateshome.rootmanager.feature.modules

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Modules row gesture: only a held press selects, never a tap or a scroll that starts on a row. */
@RunWith(RobolectricTestRunner::class)
class LongPressTest {
	@get:Rule val compose = createComposeRule()

	private val longs = mutableListOf<Int>()
	private val taps = mutableListOf<Int>()

	private fun list() = compose.setContent {
		LazyColumn(Modifier.fillMaxSize().testTag("list")) {
			items((0 until 30).toList(), key = { it }) { i ->
				Box(
					Modifier.fillMaxWidth().height(100.dp).testTag("row$i")
						.longPress { longs += i }
						.clickable { taps += i },
				) { Text("row $i") }
			}
		}
	}

	@Test fun tapOnlyClicks() {
		list()
		compose.onNodeWithTag("row2").performClick()
		assertEquals(emptyList<Int>(), longs)
		assertEquals(listOf(2), taps)
	}

	@Test fun heldPressSelectsOnceAndSwallowsTheClick() {
		list()
		compose.onNodeWithTag("row2").performTouchInput { longClick() }
		assertEquals(listOf(2), longs)
		assertEquals(emptyList<Int>(), taps)
	}

	@Test fun scrollingFromARowSelectsNothing() {
		list()
		repeat(3) { compose.onNodeWithTag("list").performTouchInput { swipeUp() } }
		assertEquals(emptyList<Int>(), longs)
		assertEquals(emptyList<Int>(), taps)
	}
}
