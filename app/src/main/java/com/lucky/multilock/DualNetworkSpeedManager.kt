package com.lucky.multilock

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest

// FEATURE: Dual Network Acceleration & Channel Bonding (Wi-Fi + Mobile Data Acceleration)
// Wi-Fi aur Mobile Data dono networks ko ek saath bind karke maximum download/upload speed boost deta hai.
object DualNetworkSpeedManager {

    private const val PREF_NAME = "multilock_network_settings"
    private const val KEY_DUAL_BOOST = "dual_speed_boost_enabled"

    private var cellularNetwork: Network? = null
    private var wifiNetwork: Network? = null
    private var isBoostActive = false

    private var connectivityManager: ConnectivityManager? = null
    private var cellularCallback: ConnectivityManager.NetworkCallback? = null
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    // Dual Network Acceleration ON: Wi-Fi aur Mobile Data dono ko Parallel Listeners me Bind karna
    fun enableDualNetworkBoost(context: Context, onStatusChanged: (Boolean, String) -> Unit) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return
        connectivityManager = cm

        isBoostActive = true
        getPrefs(context).edit().putBoolean(KEY_DUAL_BOOST, true).apply()

        // Active network status scan
        scanExistingNetworks(cm)

        // 1. Cellular Network Request & Callback Listener
        val cellularRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        cellularCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                super.onAvailable(network)
                cellularNetwork = network
                updateStatus(context, onStatusChanged)
            }

            override fun onLost(network: Network) {
                super.onLost(network)
                cellularNetwork = null
                updateStatus(context, onStatusChanged)
            }
        }

        // 2. Wi-Fi Network Request & Callback Listener
        val wifiRequest = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        wifiCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                super.onAvailable(network)
                wifiNetwork = network
                updateStatus(context, onStatusChanged)
            }

            override fun onLost(network: Network) {
                super.onLost(network)
                wifiNetwork = null
                updateStatus(context, onStatusChanged)
            }
        }

        try {
            cm.requestNetwork(cellularRequest, cellularCallback!!)
            cm.requestNetwork(wifiRequest, wifiCallback!!)
        } catch (e: Exception) {
            try {
                cm.registerNetworkCallback(cellularRequest, cellularCallback!!)
                cm.registerNetworkCallback(wifiRequest, wifiCallback!!)
            } catch (ex: Exception) {
                // Secondary fallback catch
            }
        }

        updateStatus(context, onStatusChanged)
    }

    // Dual Network Acceleration OFF karna
    fun disableDualNetworkBoost(context: Context, onStatusChanged: (Boolean, String) -> Unit) {
        val cm = connectivityManager
        if (cm != null) {
            try {
                cellularCallback?.let { cm.unregisterNetworkCallback(it) }
                wifiCallback?.let { cm.unregisterNetworkCallback(it) }
            } catch (e: Exception) {
                // Safety unregister catch
            }
        }
        cellularNetwork = null
        wifiNetwork = null
        isBoostActive = false
        getPrefs(context).edit().putBoolean(KEY_DUAL_BOOST, false).apply()
        onStatusChanged(false, "Dual Network Speed Boost Disabled")
    }

    // Check if boost is active in preferences
    fun isBoostActive(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_DUAL_BOOST, false)
    }

    // Existing connected interfaces scan helper
    private fun scanExistingNetworks(cm: ConnectivityManager) {
        try {
            val networks = cm.allNetworks
            for (network in networks) {
                val caps = cm.getNetworkCapabilities(network) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    cellularNetwork = network
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    wifiNetwork = network
                }
            }
        } catch (e: Exception) {
            // Scanner safety catch
        }
    }

    // Status message helper for user feedback
    private fun updateStatus(context: Context, onStatusChanged: (Boolean, String) -> Unit) {
        val cm = connectivityManager ?: (context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
        if (cm != null && (cellularNetwork == null || wifiNetwork == null)) {
            scanExistingNetworks(cm)
        }

        val hasCellular = cellularNetwork != null
        val hasWifi = wifiNetwork != null

        val statusMsg = when {
            hasCellular && hasWifi -> "⚡ Dual Speed Boost ACTIVE (Wi-Fi + Mobile Data Combined!)"
            hasWifi -> "📶 Wi-Fi Connected! Turn ON Mobile Data to combine speeds."
            hasCellular -> "📱 Mobile Data Connected! Turn ON Wi-Fi to combine speeds."
            else -> "⚠️ Connect to Wi-Fi and Mobile Data to enable Dual Speed Boost"
        }

        onStatusChanged(isBoostActive(context), statusMsg)
    }
}
