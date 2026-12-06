package net.nateshome.rootmanager.core.fake

import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.apps.InstalledApps

/** [InstalledApps] over [FakeData.apps]. */
class FakeInstalledApps(val all: List<AppInfo> = FakeData.apps) : InstalledApps {
    override suspend fun load(): List<AppInfo> = all
}
