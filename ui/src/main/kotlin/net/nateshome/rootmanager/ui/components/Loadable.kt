package net.nateshome.rootmanager.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** What a screen has to show right now. [Ready.staleAge] is words ("14 min ago") when the data is old. */
sealed interface Loadable<out T> {
	data object Loading : Loadable<Nothing>
	data class Error(val message: String) : Loadable<Nothing>
	data class Ready<T>(val value: T, val staleAge: String? = null) : Loadable<T>
}

/** Shows the loading and error states itself; [content] gets the data and the stale age. */
@Composable
fun <T> LoadableContent(
	state: Loadable<T>,
	modifier: Modifier = Modifier,
	loadingLabel: String = "Loading",
	onRetry: (() -> Unit)? = null,
	content: @Composable (value: T, staleAge: String?) -> Unit
) {
	when (state) {
		Loadable.Loading -> LoadingState(loadingLabel, modifier)
		is Loadable.Error -> ErrorState(state.message, modifier, onRetry = onRetry)
		is Loadable.Ready -> content(state.value, state.staleAge)
	}
}
