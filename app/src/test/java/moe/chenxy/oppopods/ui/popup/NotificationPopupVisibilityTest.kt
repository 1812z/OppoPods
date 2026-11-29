package moe.chenxy.oppopods.ui.popup

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPopupVisibilityTest {
    @Test
    fun startupSignalsCannotReopenThePopupDuringOrAfterDismissal() {
        val popup = NotificationPopupVisibility()
        popup.requestOpen()
        popup.onWindowShown()
        assertTrue(popup.isOpen)

        popup.dismiss()
        popup.requestOpen()
        popup.dismiss()
        assertFalse(popup.show)
        assertFalse(popup.closed)

        popup.onDismissFinished()
        popup.requestOpen()
        assertTrue(popup.closed)
        assertFalse(popup.show)
    }

    @Test
    fun dismissalBeforeTheWindowAppearsDoesNotWaitForAnAnimation() {
        val popup = NotificationPopupVisibility()
        popup.requestOpen()
        popup.dismiss()
        popup.onWindowShown()
        popup.requestOpen()

        assertTrue(popup.closed)
        assertFalse(popup.show)
    }
}
