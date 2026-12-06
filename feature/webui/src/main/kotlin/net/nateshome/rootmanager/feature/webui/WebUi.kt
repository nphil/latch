/*
 * Public entry point of the WebUI feature.
 *
 * Derived from the KernelSU manager's WebUIActivity launch code (https://github.com/tiann/KernelSU),
 * Copyright (C) KernelSU contributors, licensed GPL-3.0. Adapted for this app.
 */
package net.nateshome.rootmanager.feature.webui

import android.content.Context
import android.content.Intent
import android.net.Uri
import net.nateshome.rootmanager.core.shell.LibsuShell
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.core.shell.RootShell

object WebUi {
    const val EXTRA_MODULE_ID = "net.nateshome.rootmanager.feature.webui.MODULE_ID"

    /** The root shell the page uses. The app may replace it before opening a page. */
    @Volatile
    var shellProvider: () -> RootShell = { LibsuShell() }

    /**
     * The intent that opens [moduleId]'s WebUI. Throws [IllegalArgumentException] for a name that
     * is not a valid module id. Each module gets its own entry in recents, reused when already open.
     */
    fun intent(context: Context, moduleId: String): Intent {
        val id = Quote.moduleId(moduleId)
        return Intent(context, WebUiActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse("rootmanager-webui://module/$id"))
            .putExtra(EXTRA_MODULE_ID, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
    }

    /** Opens the WebUI of [moduleId] in its own window. */
    fun launch(context: Context, moduleId: String) {
        val intent = intent(context, moduleId)
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
