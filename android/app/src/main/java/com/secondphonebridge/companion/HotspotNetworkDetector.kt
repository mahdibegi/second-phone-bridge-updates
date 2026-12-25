package com.secondphonebridge.companion

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.webrtc.NetworkChangeDetector
import org.webrtc.NetworkMonitorAutoDetect
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

/**
 * WebRTC's stock Android detector only reports networks known to ConnectivityManager, which
 * never includes the Wi-Fi hotspot interface this phone hosts. When the iPhone joins that
 * hotspot it sits on a subnet none of the reported interfaces can reach, so direct ICE fails.
 *
 * This wrapper keeps the stock detector and adds one unreported local IPv4 interface (the
 * hotspot AP) with the same unspecified-network handle WebRTC already uses for Wi-Fi Direct
 * interfaces: sockets stay bound to that local address and the iPhone can reach the phone at
 * its hotspot gateway address.
 */
internal class HotspotNetworkDetector(
    private val observer: NetworkChangeDetector.Observer,
    context: Context
) : NetworkChangeDetector {
    private companion object {
        /// NETWORK_UNSPECIFIED: bind sockets to this address instead of an Android network handle.
        const val UNSPECIFIED_HANDLE = 0L
        const val SCAN_INTERVAL_MS = 2_500L
        val HOTSPOT_NAME_HINTS = listOf("ap", "softap", "swlan", "wlan", "p2p", "rndis")
    }

    private val delegate = NetworkMonitorAutoDetect(observer, context)
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var published: NetworkChangeDetector.NetworkInformation? = null
    @Volatile private var destroyed = false

    private val scan = object : Runnable {
        override fun run() {
            if (destroyed) return
            refresh()
            handler.postDelayed(this, SCAN_INTERVAL_MS)
        }
    }

    init {
        handler.postDelayed(scan, SCAN_INTERVAL_MS)
    }

    private fun extraNetwork(known: List<NetworkChangeDetector.NetworkInformation>): NetworkChangeDetector.NetworkInformation? {
        val knownNames = known.map { it.name }.toSet()
        val interfaces = try {
            Collections.list(NetworkInterface.getNetworkInterfaces())
        } catch (_: Exception) {
            return null
        }
        val candidates = interfaces.mapNotNull { iface ->
            val name = iface.name ?: return@mapNotNull null
            if (!iface.isUp || iface.isLoopback || name.isBlank() || name in knownNames) return@mapNotNull null
            val addresses = try {
                Collections.list(iface.inetAddresses)
                    .filterIsInstance<Inet4Address>()
                    .filter { it.isSiteLocalAddress && !it.isAnyLocalAddress }
            } catch (_: Exception) {
                emptyList()
            }
            if (addresses.isEmpty()) null else name to addresses
        }
        val chosen = candidates.firstOrNull { entry ->
            HOTSPOT_NAME_HINTS.any { entry.first.contains(it, ignoreCase = true) }
        } ?: candidates.firstOrNull() ?: return null
        return NetworkChangeDetector.NetworkInformation(
            chosen.first,
            NetworkChangeDetector.ConnectionType.CONNECTION_WIFI,
            NetworkChangeDetector.ConnectionType.CONNECTION_NONE,
            UNSPECIFIED_HANDLE,
            chosen.second.map { NetworkChangeDetector.IPAddress(it.address) }.toTypedArray()
        )
    }

    private fun same(first: NetworkChangeDetector.NetworkInformation?, second: NetworkChangeDetector.NetworkInformation?): Boolean {
        if (first == null || second == null) return first === second
        if (first.name != second.name || first.ipAddresses.size != second.ipAddresses.size) return false
        return first.ipAddresses.indices.all { first.ipAddresses[it].address.contentEquals(second.ipAddresses[it].address) }
    }

    private fun refresh() {
        val known = try { delegate.activeNetworkList } catch (_: Exception) { null } ?: return
        val next = extraNetwork(known)
        val previous = published
        if (same(previous, next)) return
        if (previous != null && previous.name != next?.name) observer.onNetworkDisconnect(UNSPECIFIED_HANDLE)
        if (next != null) {
            published = next
            observer.onNetworkConnect(next)
        } else {
            published = null
        }
    }

    override fun getActiveNetworkList(): List<NetworkChangeDetector.NetworkInformation>? {
        val base = delegate.activeNetworkList ?: return null
        val extra = extraNetwork(base)
        if (extra == null) {
            published = null
            return base
        }
        published = extra
        return base + extra
    }

    override fun getCurrentConnectionType(): NetworkChangeDetector.ConnectionType =
        delegate.currentConnectionType

    override fun supportNetworkCallback(): Boolean = delegate.supportNetworkCallback()

    override fun destroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        published = null
        delegate.destroy()
    }
}
