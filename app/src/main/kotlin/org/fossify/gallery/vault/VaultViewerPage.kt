package org.fossify.gallery.vault

import android.view.View

/** A page of the vault viewer. */
internal interface VaultViewerPage {
    val item: VaultItem
    val view: View

    /** Called when the page becomes the one on screen, and when it stops being it. */
    fun activate()
    fun deactivate()

    fun rotate(degrees: Int) = Unit
    fun onConfigurationChanged() = Unit
    fun onFullScreenChanged(isFullScreen: Boolean) = Unit
    fun release()
}
