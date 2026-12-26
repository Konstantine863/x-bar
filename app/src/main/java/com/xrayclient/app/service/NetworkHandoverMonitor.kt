package com.xrayclient.app.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.xrayclient.app.util.AppLog

/**
 * Physical-network observation for automatic handover (specs/004-network-handover, tasks.md T003).
 * Registers a best-matching-network callback (API 31+) filtering for INTERNET+NOT_VPN so the VPN
 * tunnel itself never becomes a handover candidate, assigns stable opaque monotonic tokens to every
 * observed Network (never logs SSID/BSSID/addresses), and publishes NetworkSnapshot events on the
 * main looper. After stop() stale callbacks cannot publish: each callback captures the registration
 * generation and token maps are cleared in memory.
 */
class NetworkHandoverMonitor(private val appContext: Context) {

    private companion object {
        const val TAG = "Handover"
    }

    private val cm =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val handler = Handler(Looper.getMainLooper())
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var generation = 0
    private val tokenLock = Any()
    private val tokenByNetwork = HashMap<Network, Long>()
    private val networkByToken = HashMap<Long, Network>()
    private var nextToken = 0L
    private var listener: ((NetworkSnapshot) -> Unit)? = null

    @Volatile
    var selected: PhysicalNetwork? = null
        private set

    val isRunning: Boolean get() = callback != null

    fun currentSnapshot(): NetworkSnapshot? = NetworkSnapshot(selected)

    /** Live Network for the currently selected token; null when lost or after stop (tasks.md T008). */
    fun currentNetwork(): Network? = selected?.let { networkFor(it.token) }

    fun networkFor(token: Long): Network? = synchronized(tokenLock) { networkByToken[token] }

    /** Registers the callback; false when unsupported (API < 31) or registration failed. */
    fun start(listener: (NetworkSnapshot) -> Unit): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            AppLog.i(TAG, "[HANDOVER] monitor unsupported below API 31, skipping")
            return false
        }
        // Обновляем listener при повторном старте: новая сессия должна получать снимки (T013).
        this.listener = listener
        if (callback != null) return true
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        val gen = ++generation
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (gen != generation) return
                val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull() ?: return
                publish(network, caps, gen)
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (gen != generation) return
                publish(network, caps, gen)
            }

            override fun onLost(network: Network) {
                if (gen != generation) return
                val token = synchronized(tokenLock) {
                    tokenByNetwork.remove(network)?.also { networkByToken.remove(it) }
                }
                val current = selected
                if (current != null && token != null && current.token == token) {
                    selected = null
                    AppLog.i(TAG, "[HANDOVER] network lost token=" + token)
                    listener?.invoke(NetworkSnapshot(null))
                }
            }
        }
        return try {
            cm.registerBestMatchingNetworkCallback(request, cb, handler)
            callback = cb
            true
        } catch (t: Throwable) {
            AppLog.w(TAG, "[HANDOVER] registration failed", t)
            false
        }
    }

    fun stop() {
        generation++
        val cb = callback
        callback = null
        listener = null
        if (cb != null) runCatching { cm.unregisterNetworkCallback(cb) }
        synchronized(tokenLock) {
            tokenByNetwork.clear()
            networkByToken.clear()
        }
        selected = null
    }

    private fun publish(network: Network, caps: NetworkCapabilities, gen: Int) {
        if (gen != generation) return
        val token = synchronized(tokenLock) {
            val existing = tokenByNetwork[network]
            if (existing != null) {
                existing
            } else {
                val t = ++nextToken
                tokenByNetwork[network] = t
                networkByToken[t] = network
                t
            }
        }
        // getTransportTypes() is hidden system API; public API probes per constant via hasTransport().
        val transports = buildSet {
            val known = intArrayOf(
                NetworkCapabilities.TRANSPORT_CELLULAR,
                NetworkCapabilities.TRANSPORT_WIFI,
                NetworkCapabilities.TRANSPORT_ETHERNET,
                NetworkCapabilities.TRANSPORT_BLUETOOTH,
                NetworkCapabilities.TRANSPORT_LOWPAN,
                NetworkCapabilities.TRANSPORT_USB,
                NetworkCapabilities.TRANSPORT_THREAD,
                NetworkCapabilities.TRANSPORT_SATELLITE,
                NetworkCapabilities.TRANSPORT_WIFI_AWARE,
            )
            for (t in known) if (caps.hasTransport(t)) add(t)
        }
        val mapped = mapPhysicalNetwork(
            token = token,
            transports = transports,
            hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            hasNotVpn = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN),
            validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        )
        val previous = selected
        selected = mapped
        if (mapped != null && (previous == null || previous.token != mapped.token)) {
            AppLog.i(
                TAG,
                "[HANDOVER] selected token=" + mapped.token +
                    " transports=" + mapped.transports +
                    " internet=" + mapped.hasInternet +
                    " validated=" + mapped.validated,
            )
        }
        listener?.invoke(NetworkSnapshot(mapped))
    }
}

/**
 * Pure mapping of NetworkCapabilities into a PhysicalNetwork (unit-tested on the JVM).
 * Transport ints are android.net.NetworkCapabilities constants (compile-time inlined); the
 * literals were verified with javap against android-35 so JVM tests never load Android
 * classes: TRANSPORT_CELLULAR=0, WIFI=1, BLUETOOTH=2, ETHERNET=3, VPN=4, WIFI_AWARE=5,
 * LOWPAN=6, USB=8, THREAD=9, SATELLITE=10. Unknown non-VPN transports map to OTHER_PHYSICAL.
 * A network without NET_CAPABILITY_NOT_VPN or carrying TRANSPORT_VPN is not physical -> null.
 */
internal fun mapPhysicalNetwork(
    token: Long,
    transports: Set<Int>,
    hasInternet: Boolean,
    hasNotVpn: Boolean,
    validated: Boolean,
): PhysicalNetwork? {
    if (!hasNotVpn) return null
    val mapped = transports.mapNotNull { transport ->
        when (transport) {
            0 -> PhysicalTransport.CELLULAR
            1 -> PhysicalTransport.WIFI
            3 -> PhysicalTransport.ETHERNET
            4 -> return null // TRANSPORT_VPN: never a physical handover candidate
            else -> PhysicalTransport.OTHER_PHYSICAL
        }
    }.toSet()
    return PhysicalNetwork(
        token = token,
        transports = mapped,
        hasInternet = hasInternet,
        validated = validated,
    )
}
