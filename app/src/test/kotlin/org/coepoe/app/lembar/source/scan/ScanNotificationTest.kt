package org.coepoe.app.lembar.source.scan

import android.app.Notification
import android.app.NotificationManager
import androidx.core.content.getSystemService
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class ScanNotificationTest {
    private val app = RuntimeEnvironment.getApplication()
    private val manager = checkNotNull(app.getSystemService<NotificationManager>())
    private val notification = ScanNotification(app)

    private fun progress() =
        manager.activeNotifications.map { it.notification.extras.getInt(Notification.EXTRA_PROGRESS) }

    @Test
    fun `progress is updated at most twice a second and cleared at the end`() {
        notification.show(0, 10)
        notification.show(1, 10)
        assertEquals(listOf(0), progress())

        ShadowSystemClock.advanceBy(Duration.ofMillis(500))
        notification.show(2, 10)
        assertEquals(listOf(2), progress())

        notification.cancel()
        assertEquals(emptyList<Int>(), progress())
    }
}
