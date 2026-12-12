package app.lumiere.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
class ConnectivityTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(ConnectivityManager::class.java)

    private fun capabilities(reaches: Boolean): NetworkCapabilities =
        ShadowNetworkCapabilities.newInstance().also {
            if (reaches) shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }

    @Test
    fun saysHowThingsStandThenFollowsThem() =
        runTest {
            val network = manager.activeNetwork!!
            shadowOf(manager).setNetworkCapabilities(network, capabilities(true))
            val seen = mutableListOf<Boolean>()
            val watching = launch(Dispatchers.Unconfined) { onlineFlow(context).toList(seen) }
            val callback = shadowOf(manager).networkCallbacks.single()
            callback.onLost(network)
            callback.onCapabilitiesChanged(network, capabilities(true))
            // Said twice, heard once.
            callback.onCapabilitiesChanged(network, capabilities(true))
            // Joined to a network that does not reach the internet.
            callback.onCapabilitiesChanged(network, capabilities(false))
            assertEquals(listOf(true, false, true, false), seen)
            watching.cancelAndJoin()
            assertTrue(shadowOf(manager).networkCallbacks.isEmpty())
        }

    @Test
    fun withNoNetworkAtAllItIsOffline() =
        runTest {
            shadowOf(manager).setActiveNetworkInfo(null)
            assertFalse(onlineFlow(context).first())
        }
}
