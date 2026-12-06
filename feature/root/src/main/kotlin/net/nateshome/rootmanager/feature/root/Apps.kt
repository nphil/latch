package net.nateshome.rootmanager.feature.root

import net.nateshome.rootmanager.core.apps.AppInfo

internal fun AppInfo.matches(query: String): Boolean =
	query.isBlank() || label.contains(query, true) || packageName.contains(query, true) ||
		processes.any { it.contains(query, true) }
