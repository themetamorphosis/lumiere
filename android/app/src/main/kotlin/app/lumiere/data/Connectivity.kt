package app.lumiere.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Whether the phone can reach the internet, now and as that changes. */
fun onlineFlow(context: Context): Flow<Boolean> =
    callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities,
                ) {
                    trySend(networkCapabilities.reachesInternet())
                }

                override fun onLost(network: Network) {
                    trySend(false)
                }
            }
        // With no network at all no callback ever comes, so say how things stand first.
        trySend(manager.getNetworkCapabilities(manager.activeNetwork)?.reachesInternet() == true)
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

private fun NetworkCapabilities.reachesInternet() = hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
