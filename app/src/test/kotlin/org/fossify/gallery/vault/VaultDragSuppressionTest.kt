package org.fossify.gallery.vault

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultDragSuppressionTest {
    @Test
    fun cancelledDragSuppressesExactlyOneStopWhileViewerRemainsResumed() {
        val suppression = VaultDragSuppression()
        val viewer = Any()

        suppression.onViewerResumed(viewer)
        suppression.onTranslucencyChanged(viewer, translucent = true)
        suppression.onTranslucencyChanged(viewer, translucent = false)

        assertTrue(suppression.consumeSuppressStop())
        assertFalse(suppression.consumeSuppressStop())
    }

    @Test
    fun stopDuringActiveTranslucentDragIsNotSuppressed() {
        val suppression = VaultDragSuppression()
        val viewer = Any()

        suppression.onViewerResumed(viewer)
        suppression.onTranslucencyChanged(viewer, translucent = true)

        assertFalse(suppression.consumeSuppressStop())
    }

    @Test
    fun viewerPauseClearsPendingStopAndIgnoresLaterTranslucencyRestore() {
        val suppression = VaultDragSuppression()
        val viewer = Any()

        suppression.onViewerResumed(viewer)
        suppression.onTranslucencyChanged(viewer, translucent = true)
        suppression.onTranslucencyChanged(viewer, translucent = false)
        suppression.onViewerPaused(viewer)

        assertFalse(suppression.consumeSuppressStop())

        suppression.onTranslucencyChanged(viewer, translucent = false)
        assertFalse(suppression.consumeSuppressStop())
    }

    @Test
    fun viewerPauseDuringDragIgnoresSnapBackCompletion() {
        val suppression = VaultDragSuppression()
        val viewer = Any()

        suppression.onViewerResumed(viewer)
        suppression.onTranslucencyChanged(viewer, translucent = true)
        suppression.onViewerPaused(viewer)
        suppression.onTranslucencyChanged(viewer, translucent = false)

        assertFalse(suppression.consumeSuppressStop())
    }

    @Test
    fun clearSimulatingScreenOffOrLockClearsPendingStop() {
        val suppression = VaultDragSuppression()
        val viewer = Any()

        suppression.onViewerResumed(viewer)
        suppression.onTranslucencyChanged(viewer, translucent = true)
        suppression.onTranslucencyChanged(viewer, translucent = false)
        suppression.clear()

        assertFalse(suppression.consumeSuppressStop())
    }

    @Test
    fun regrabbedDragsSuppressBothQueuedStopsAndThenLock() {
        val suppression = VaultDragSuppression()
        val viewer = Any()

        suppression.onViewerResumed(viewer)
        suppression.onTranslucencyChanged(viewer, translucent = true)
        suppression.onTranslucencyChanged(viewer, translucent = false)
        suppression.onTranslucencyChanged(viewer, translucent = true)
        suppression.onTranslucencyChanged(viewer, translucent = false)

        assertTrue(suppression.consumeSuppressStop())
        assertTrue(suppression.consumeSuppressStop())
        assertFalse(suppression.consumeSuppressStop())
    }

    @Test
    fun opaqueEventWithoutPriorTranslucentEventDoesNotSuppressStop() {
        val suppression = VaultDragSuppression()
        val viewer = Any()

        suppression.onViewerResumed(viewer)
        suppression.onTranslucencyChanged(viewer, translucent = false)

        assertFalse(suppression.consumeSuppressStop())
    }

    @Test
    fun staleViewerCallbacksCannotAffectNewActiveViewer() {
        val suppression = VaultDragSuppression()
        val oldViewer = Any()
        val newViewer = Any()

        suppression.onViewerResumed(oldViewer)
        suppression.onTranslucencyChanged(oldViewer, translucent = true)
        suppression.onTranslucencyChanged(oldViewer, translucent = false)

        suppression.onViewerResumed(newViewer)
        assertFalse(suppression.consumeSuppressStop())

        suppression.onTranslucencyChanged(newViewer, translucent = true)
        suppression.onTranslucencyChanged(newViewer, translucent = false)

        suppression.onViewerPaused(oldViewer)
        suppression.onViewerDestroyed(oldViewer)
        suppression.onTranslucencyChanged(oldViewer, translucent = false)

        assertTrue(suppression.consumeSuppressStop())
        assertFalse(suppression.consumeSuppressStop())
    }
}
