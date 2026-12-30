package com.lanscan.bridge.net

import com.lanscan.bridge.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketException

data class DiscoveredHost(
    val instanceId: String,
    val name: String,
    val address: String,
    val port: Int,
    val paired: Boolean,
)

/**
 * Continuously probes the local network for desktop receivers over UDP broadcast and collects
 * their unicast offers. Hosts disappear automatically when their offers stop arriving.
 */
class DiscoveryManager(private val settings: SettingsStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val lastSeen = HashMap<String, Long>()
    private var loopJob: Job? = null

    private val _hosts = MutableStateFlow<List<DiscoveredHost>>(emptyList())
    val hosts: StateFlow<List<DiscoveredHost>> = _hosts.asStateFlow()

    fun start() {
        if (loopJob?.isActive == true) return
        loopJob = scope.launch { runLoop() }
    }

    fun close() {
        scope.cancel()
        synchronized(lock) {
            lastSeen.clear()
            _hosts.value = emptyList()
        }
    }

    private suspend fun runLoop() = coroutineScope {
        val socket = try {
            DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(0))
            }
        } catch (e: SocketException) {
            return@coroutineScope
        }

        val receiver = launch { receiveLoop(socket) }
        try {
            while (isActive) {
                val payload = Protocol.buildDiscover(settings.deviceId, settings.deviceName).toByteArray(Charsets.UTF_8)
                for (target in broadcastTargets()) {
                    try {
                        socket.send(DatagramPacket(payload, payload.size, target, Protocol.DISCOVERY_PORT))
                    } catch (_: IOException) {
                        // Some interfaces reject broadcast (e.g. VPN); try the remaining targets.
                    }
                }
                pruneStale()
                delay(PROBE_INTERVAL_MS)
            }
        } finally {
            receiver.cancel()
            runCatching { socket.close() }
        }
    }

    private suspend fun receiveLoop(socket: DatagramSocket) {
        val buffer = ByteArray(2048)
        while (currentCoroutineContext().isActive) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
            } catch (e: IOException) {
                if (!currentCoroutineContext().isActive) break
                continue
            }

            val address = packet.address?.hostAddress ?: continue
            val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
            val offer = Protocol.parseOffer(text, address) ?: continue
            handleOffer(offer)
        }
    }

    private fun handleOffer(offer: DiscoveryOffer) {
        val host = DiscoveredHost(
            instanceId = offer.instanceId,
            name = offer.name,
            address = offer.address,
            port = offer.port,
            paired = offer.paired,
        )
        synchronized(lock) {
            lastSeen[host.instanceId] = System.currentTimeMillis()
            val current = _hosts.value
            if (current.firstOrNull { it.instanceId == host.instanceId } == host) {
                return
            }

            val updated = (current.filterNot { it.instanceId == host.instanceId } + host)
                .sortedWith { a, b ->
                    val byName = a.name.lowercase().compareTo(b.name.lowercase())
                    if (byName != 0) byName else a.address.compareTo(b.address)
                }
            _hosts.value = updated
        }
    }

    private fun pruneStale() {
        synchronized(lock) {
            val cutoff = System.currentTimeMillis() - HOST_TTL_MS
            val stale = lastSeen.filterValues { it < cutoff }.keys
            if (stale.isEmpty()) {
                return
            }

            stale.forEach { lastSeen.remove(it) }
            val current = _hosts.value
            val remaining = current.filter { host -> host.instanceId !in stale }
            if (remaining.size != current.size) {
                _hosts.value = remaining
            }
        }
    }

    private fun broadcastTargets(): List<InetAddress> {
        val targets = LinkedHashSet<InetAddress>()
        runCatching { targets += InetAddress.getByName("255.255.255.255") }
        runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.interfaceAddresses }
                .mapNotNull { it.broadcast }
                .forEach { targets += it }
        }
        return targets.toList()
    }

    companion object {
        const val PROBE_INTERVAL_MS = 1_500L
        const val HOST_TTL_MS = 6_000L
    }
}
