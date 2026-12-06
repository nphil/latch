package net.nateshome.rootmanager.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import net.nateshome.rootmanager.ui.components.EmptyState
import net.nateshome.rootmanager.ui.components.Loadable
import net.nateshome.rootmanager.ui.screens.HomeActions
import net.nateshome.rootmanager.ui.screens.HomeData
import net.nateshome.rootmanager.ui.screens.HomeScreen
import net.nateshome.rootmanager.ui.screens.ModulesData
import net.nateshome.rootmanager.ui.screens.ModulesScreen
import net.nateshome.rootmanager.ui.shell.AdaptiveShell
import net.nateshome.rootmanager.ui.shell.Destinations

/** The app's top level: the adaptive shell, with Home and Modules on fake data and the rest as placeholders. */
@Composable
fun AppRoot() {
	var selected by rememberSaveable { mutableStateOf(Destinations.HOME) }
	AdaptiveShell(Destinations.all, selected, onSelect = { selected = it }, Modifier.fillMaxSize()) {
		when (selected) {
			Destinations.HOME -> {
				val home by produceState<Loadable<HomeData>>(Loadable.Loading) {
					value = Loadable.Ready(DemoData.home())
				}
				HomeScreen(
					home, Modifier,
					HomeActions(
						onOpenModules = { selected = Destinations.MODULES },
						onOpenRoot = { selected = Destinations.ROOT },
						onOpenFramework = { selected = Destinations.XPOSED }
					)
				)
			}
			Destinations.MODULES -> {
				val modules by produceState<Loadable<ModulesData>>(Loadable.Loading) {
					value = Loadable.Ready(DemoData.modules())
				}
				ModulesScreen(modules)
			}
			else -> {
				val d = Destinations.all.first { it.id == selected }
				EmptyState(d.label, "Not built yet.", icon = d.icon)
			}
		}
	}
}
