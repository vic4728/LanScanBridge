package com.lanscan.bridge.net

import com.lanscan.bridge.data.db.KnownHostDao
import com.lanscan.bridge.data.db.KnownHostEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class HostTarget(
    val instanceId: String,
    val name: String,
    val address: String,
    val port: Int = Protocol.TCP_PORT,
    val token: String? = null,
)

sealed interface LinkState {
    data object Idle : LinkState

    data class Connecting(val target: HostTarget) : LinkState

    data class PairingRequired(
        val target: HostTarget,
        val serverName: String,
        val error: String? = null,
        val attemptsRemaining: Int? = null,
        val submitting: Boolean = false,
    ) : LinkState

    data class Connected(
        val target: HostTarget,
        val serverName: String,
        val autoEnter: Boolean,
    ) : LinkState

    data class Reconnecting(
        val target: HostTarget,
        val attempt: Int,
        val delayMs: Long,
        val lastError: String? = null,
    ) : LinkState

    data class Failed(
        val target: HostTarget,
        val message: String,
    ) : LinkState
}

sealed interface ClientEvent {
    data class Notice(val message: String, val error: Boolean = false) : ClientEvent
    data class ConnectedEvent(val serverName: String) : ClientEvent
}

/**
 * Maintains the single TCP control channel to the desktop receiver: hello/token authentication,
 * pairing, heartbeat, scan sending, acknowledgements and automatic reconnect with backoff.
 */
class BridgeClient(
    private val knownHostDao: KnownHostDao,
    private val deviceId: String,
    private val deviceNameProvider: () -> String,
    private val appVersion: String,
) {
    private sealed interface SessionOutcome {
        data class Ended(val authenticated: Boolean, val message: String?) : SessionOutcome
        data class HandshakeRejected(val message: String) : SessionOutcome
        data class PairingEnded(val message: String?) : SessionOutcome
    }

    private class ActiveSession(private val socket: Socket) {
        private val output = BufferedOutputStream(socket.getOutputStream())
        private val writeMutex = Mutex()

        suspend fun send(payload: String): Boolean = writeMutex.withLock {
            try {
                output.write(payload.toByteArray(Charsets.UTF_8))
                output.write('\n'.code)
                output.flush()
                true
            } catch (e: IOException) {
                false
            }
        }

        fun close() {
            runCatching { socket.close() }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val generation = AtomicLong(0)
    private val sessionRef = AtomicReference<ActiveSession?>(null)

    @Volatile
    private var connectionJob: Job? = null

    private val _state = MutableStateFlow<LinkState>(LinkState.Idle)
    val state: StateFlow<LinkState> = _state.asStateFlow()

    private val _scanAcks = MutableSharedFlow<ServerMessage.ScanAck>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val scanAcks: SharedFlow<ServerMessage.ScanAck> = _scanAcks.asSharedFlow()

    private val _events = MutableSharedFlow<ClientEvent>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<ClientEvent> = _events.asSharedFlow()

    /** Cancels any current session and starts a new connection loop (with automatic reconnect). */
    fun connect(target: HostTarget) {
        val token = generation.incrementAndGet()
        connectionJob?.cancel()
        sessionRef.getAndSet(null)?.close()
        _state.value = LinkState.Connecting(target)
        connectionJob = scope.launch { runConnectionLoop(token, target) }
    }

    /** Stops the current connection or reconnect loop and returns to Idle. */
    fun disconnect() {
        generation.incrementAndGet()
        connectionJob?.cancel()
        connectionJob = null
        sessionRef.getAndSet(null)?.close()
        _state.value = LinkState.Idle
    }

    /** Sends the 6-digit code typed by the user on an open pairing session. */
    fun submitPairCode(code: String) {
        val clean = code.trim()
        if (clean.length != 6 || clean.any { !it.isDigit() }) return
        val current = _state.value as? LinkState.PairingRequired ?: return
        if (current.submitting) return

        _state.value = current.copy(submitting = true, error = null)
        val expectedGeneration = generation.get()
        scope.launch {
            val session = sessionRef.get()
            val sent = session?.send(Protocol.buildPair(clean)) ?: false
            if (!sent && generation.get() == expectedGeneration) {
                val latest = _state.value
                if (latest is LinkState.PairingRequired) {
                    _state.value = latest.copy(submitting = false, error = "发送失败，连接可能已断开。")
                }
            }
        }
    }

    /** Sends a scan frame. Returns false when there is no live authenticated session or the write failed. */
    suspend fun sendScan(scanId: String, code: String, format: String, scannedAt: Long): Boolean {
        if (_state.value !is LinkState.Connected) return false
        val session = sessionRef.get() ?: return false
        val sent = session.send(Protocol.buildScan(scanId, code, format, scannedAt))
        if (!sent) {
            session.close()
        }
        return sent
    }

    fun close() {
        disconnect()
        scope.cancel()
    }

    private suspend fun runConnectionLoop(token: Long, initialTarget: HostTarget) {
        var target = initialTarget
        var attempt = 0
        var lastError: String? = null

        while (currentCoroutineContext().isActive) {
            if (attempt == 0) {
                publish(token, LinkState.Connecting(target))
            } else {
                val delayMs = backoffDelayMs(attempt)
                publish(token, LinkState.Reconnecting(target, attempt, delayMs, lastError))
                delay(delayMs)
            }

            val outcome = try {
                runSession(token, target) { updated ->
                    target = updated
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SessionOutcome.Ended(false, null)
            }
            currentCoroutineContext().ensureActive()

            when (outcome) {
                is SessionOutcome.PairingEnded -> {
                    publish(token, LinkState.Idle)
                    if (!outcome.message.isNullOrBlank()) {
                        emitNotice(outcome.message, isError = true)
                    }
                    return
                }

                is SessionOutcome.HandshakeRejected -> {
                    publish(token, LinkState.Failed(target, outcome.message))
                    return
                }

                is SessionOutcome.Ended -> {
                    lastError = outcome.message
                    attempt = if (outcome.authenticated) 1 else attempt + 1
                }
            }
        }
    }

    private suspend fun runSession(
        token: Long,
        initialTarget: HostTarget,
        onTargetUpdated: (HostTarget) -> Unit,
    ): SessionOutcome {
        val socket = Socket()
        var target = initialTarget
        var session: ActiveSession? = null
        val job = currentCoroutineContext()[Job]
        val closeOnCancel = job?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { socket.close() }
            }
        }

        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(target.address, target.port), Protocol.CONNECT_TIMEOUT_MS)

            val reader = JsonLineReader(BufferedInputStream(socket.getInputStream()), Protocol.MAX_LINE_BYTES)
            val active = ActiveSession(socket)
            session = active
            sessionRef.set(active)

            if (!active.send(Protocol.buildHello(deviceId, deviceNameProvider(), appVersion, target.token))) {
                return SessionOutcome.Ended(false, "发送连接请求失败")
            }

            var sawPairRequired = false
            var authenticated = false

            while (currentCoroutineContext().isActive) {
                val line = reader.readLine()
                if (line == null) {
                    return if (sawPairRequired) {
                        SessionOutcome.PairingEnded(if ((_state.value as? LinkState.PairingRequired)?.error != null) "配对连接已断开，请重新连接。" else null)
                    } else {
                        SessionOutcome.Ended(false, "电脑端关闭了连接")
                    }
                }
                if (line.isBlank()) continue
                val message = Protocol.parseServerMessage(line) ?: continue

                when (message) {
                    is ServerMessage.PairRequired -> {
                        sawPairRequired = true
                        target = target.copy(
                            instanceId = message.instanceId?.takeIf { it.isNotBlank() } ?: target.instanceId,
                            name = message.serverName,
                        )
                        onTargetUpdated(target)
                        publish(token, LinkState.PairingRequired(target, message.serverName))
                    }

                    is ServerMessage.PairOk -> {
                        val serverName = message.serverName
                        target = target.copy(
                            instanceId = message.instanceId?.takeIf { it.isNotBlank() } ?: target.instanceId,
                            name = serverName,
                            token = message.token,
                        )
                        val instanceId = target.instanceId.ifEmpty { "host:${target.address}:${target.port}" }
                        target = target.copy(instanceId = instanceId)
                        onTargetUpdated(target)
                        withContext(Dispatchers.IO) {
                            knownHostDao.upsert(
                                KnownHostEntity(
                                    instanceId = instanceId,
                                    name = serverName,
                                    address = target.address,
                                    port = target.port,
                                    token = message.token,
                                    lastConnectedAt = System.currentTimeMillis(),
                                )
                            )
                        }
                        publish(token, LinkState.Connected(target, serverName, message.autoEnter))
                        emitConnected(serverName)
                        authenticated = true
                    }

                    is ServerMessage.HelloOk -> {
                        val serverName = message.serverName
                        target = target.copy(
                            instanceId = message.instanceId?.takeIf { it.isNotBlank() } ?: target.instanceId,
                            name = serverName,
                        )
                        onTargetUpdated(target)
                        val existingToken = target.token
                        if (!existingToken.isNullOrEmpty() && target.instanceId.isNotEmpty()) {
                            withContext(Dispatchers.IO) {
                                knownHostDao.upsert(
                                    KnownHostEntity(
                                        instanceId = target.instanceId,
                                        name = serverName,
                                        address = target.address,
                                        port = target.port,
                                        token = existingToken,
                                        lastConnectedAt = System.currentTimeMillis(),
                                    )
                                )
                            }
                        }
                        publish(token, LinkState.Connected(target, serverName, message.autoEnter))
                        emitConnected(serverName)
                        authenticated = true
                    }

                    is ServerMessage.PairError -> {
                        val current = _state.value
                        if (current is LinkState.PairingRequired) {
                            val attempts = message.attemptsRemaining
                            publish(
                                token,
                                current.copy(
                                    error = message.message,
                                    attemptsRemaining = attempts,
                                    submitting = false,
                                ),
                            )
                            if (attempts != null && attempts <= 0) {
                                return SessionOutcome.PairingEnded("配对失败：尝试次数过多，请重新连接后再试。")
                            }
                        }
                    }

                    is ServerMessage.ErrorMessage -> {
                        return if (sawPairRequired) {
                            SessionOutcome.PairingEnded(message.message)
                        } else {
                            SessionOutcome.HandshakeRejected(message.message)
                        }
                    }

                    is ServerMessage.Pong,
                    is ServerMessage.ScanAck,
                    is ServerMessage.Unknown,
                    -> Unit
                }

                if (authenticated) break
            }

            if (!authenticated) {
                return SessionOutcome.Ended(false, "连接已取消")
            }

            return runAuthenticatedLoop(active, reader)
        } catch (e: SocketTimeoutException) {
            return if ((_state.value as? LinkState.PairingRequired) != null) {
                SessionOutcome.PairingEnded("配对连接超时，请重新连接。")
            } else {
                SessionOutcome.Ended(false, "连接超时")
            }
        } catch (e: IOException) {
            return if ((_state.value as? LinkState.PairingRequired) != null) {
                SessionOutcome.PairingEnded("配对连接已断开，请重新连接。")
            } else {
                SessionOutcome.Ended(false, friendlyError(e))
            }
        } finally {
            closeOnCancel?.dispose()
            session?.let {
                sessionRef.compareAndSet(it, null)
                it.close()
            }
            runCatching { socket.close() }
        }
    }

    private suspend fun runAuthenticatedLoop(
        session: ActiveSession,
        reader: JsonLineReader,
    ): SessionOutcome = coroutineScope {
        val pongChannel = Channel<Unit>(Channel.CONFLATED)

        val pingJob = launch {
            while (isActive) {
                delay(Protocol.HEARTBEAT_INTERVAL_MS)
                while (pongChannel.tryReceive().isSuccess) {
                    // Drain any stale pong before probing.
                }
                if (!session.send(Protocol.buildPing())) {
                    session.close()
                    break
                }
                val pong = withTimeoutOrNull(Protocol.HEARTBEAT_TIMEOUT_MS) { pongChannel.receive() }
                if (pong == null) {
                    session.close()
                    break
                }
            }
        }

        try {
            while (isActive) {
                val line = reader.readLine() ?: return@coroutineScope SessionOutcome.Ended(true, "电脑端已关闭连接")
                if (line.isBlank()) continue
                when (val message = Protocol.parseServerMessage(line)) {
                    is ServerMessage.ScanAck -> _scanAcks.tryEmit(message)
                    is ServerMessage.Pong -> pongChannel.trySend(Unit)
                    is ServerMessage.ErrorMessage -> emitNotice(message.message, isError = true)
                    else -> Unit
                }
            }
            SessionOutcome.Ended(true, null)
        } catch (e: IOException) {
            SessionOutcome.Ended(true, "与电脑的连接已断开")
        } finally {
            pingJob.cancel()
            pongChannel.close()
        }
    }

    private fun publish(token: Long, state: LinkState) {
        if (generation.get() == token) {
            _state.value = state
        }
    }

    private fun emitNotice(message: String, isError: Boolean) {
        _events.tryEmit(ClientEvent.Notice(message, isError))
    }

    private fun emitConnected(serverName: String) {
        _events.tryEmit(ClientEvent.ConnectedEvent(serverName))
    }

    companion object {
        fun backoffDelayMs(attempt: Int): Long = when {
            attempt <= 1 -> 1_000L
            attempt == 2 -> 2_000L
            attempt == 3 -> 3_000L
            else -> 5_000L
        }

        fun friendlyError(error: Throwable): String = when (error) {
            is SocketTimeoutException -> "连接超时"
            is ConnectException -> "无法连接电脑（连接被拒绝）"
            is NoRouteToHostException -> "网络不可达，请检查 Wi-Fi 连接"
            is UnknownHostException -> "无法解析电脑地址"
            else -> error.message?.takeIf { it.isNotBlank() } ?: "网络连接中断"
        }
    }
}
