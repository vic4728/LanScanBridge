package com.lanscan.bridge

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lanscan.bridge.data.AppSettings
import com.lanscan.bridge.data.SettingsStore
import com.lanscan.bridge.data.db.KnownHostEntity
import com.lanscan.bridge.data.db.ScanRecordEntity
import com.lanscan.bridge.net.BridgeClient
import com.lanscan.bridge.net.ClientEvent
import com.lanscan.bridge.net.DiscoveredHost
import com.lanscan.bridge.net.HostTarget
import com.lanscan.bridge.net.LinkState
import com.lanscan.bridge.net.Protocol
import com.lanscan.bridge.scanner.CaptureController
import com.lanscan.bridge.scanner.CaptureMode
import com.lanscan.bridge.scanner.ScanDebounce
import com.lanscan.bridge.scanner.ScannedCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class LastScanUi(
    val scanId: String,
    val code: String,
    val format: String,
    val status: String,
    val message: String?,
    val timestamp: Long,
)

data class UiEvent(
    val message: String,
    val isError: Boolean = false,
)

private data class AutoConnectInput(
    val hosts: List<DiscoveredHost>,
    val known: List<KnownHostEntity>,
    val link: LinkState,
    val autoConnect: Boolean,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as LanScanApp).container
    private val scanDao = container.scanDao
    private val knownHostDao = container.knownHostDao
    private val settingsStore = container.settingsStore
    private val bridgeClient = container.bridgeClient
    private val discovery = container.discovery
    private val feedback = container.feedback
    private val debounce = ScanDebounce(settingsStore.duplicateIntervalMs)
    private val capture = CaptureController()

    private val _captureMode = MutableStateFlow(CaptureMode.IDLE)
    val captureMode: StateFlow<CaptureMode> = _captureMode.asStateFlow()

    private val _settings = MutableStateFlow(settingsStore.snapshot())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    val linkState: StateFlow<LinkState> = bridgeClient.state
    val discoveredHosts: StateFlow<List<DiscoveredHost>> = discovery.hosts
    val knownHosts: StateFlow<List<KnownHostEntity>> = knownHostDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val scanHistory: StateFlow<List<ScanRecordEntity>> = scanDao.observeRecent()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _lastScan = MutableStateFlow<LastScanUi?>(null)
    val lastScan: StateFlow<LastScanUi?> = _lastScan.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private var autoConnectPaused = false
    private var wasConnected = false

    init {
        discovery.start()

        viewModelScope.launch(Dispatchers.IO) {
            bridgeClient.scanAcks.collect { ack ->
                runCatching { scanDao.updateDelivery(ack.scanId, ack.status, ack.message) }
                _lastScan.update { current ->
                    if (current?.scanId == ack.scanId) {
                        current.copy(
                            status = ack.status,
                            message = ack.message,
                            timestamp = System.currentTimeMillis(),
                        )
                    } else {
                        current
                    }
                }
            }
        }

        viewModelScope.launch {
            bridgeClient.events.collect { event ->
                when (event) {
                    is ClientEvent.ConnectedEvent ->
                        emitEvent("已连接电脑「${event.serverName}」，USB 扫码枪已就绪。")
                    is ClientEvent.Notice -> emitEvent(event.message, event.error)
                }
            }
        }

        viewModelScope.launch {
            var previous: LinkState = bridgeClient.state.value
            bridgeClient.state.collect { state ->
                val connected = state is LinkState.Connected
                if (wasConnected && !connected) {
                    debounce.reset()
                    capture.reset()
                    _captureMode.value = CaptureMode.IDLE
                    runCatching { scanDao.markPendingUnsent() }
                }
                if (previous is LinkState.PairingRequired && state is LinkState.Idle) {
                    // The pairing session ended without success; wait for an explicit user action.
                    autoConnectPaused = true
                }
                wasConnected = connected
                previous = state
            }
        }

        viewModelScope.launch {
            combine(
                discovery.hosts,
                knownHosts,
                bridgeClient.state,
                _settings,
            ) { hosts, known, link, prefs ->
                AutoConnectInput(hosts, known, link, prefs.autoConnect)
            }.collect { input -> maybeAutoConnect(input) }
        }
    }

    // ------------------------------------------------------------ connection

    private fun maybeAutoConnect(input: AutoConnectInput) {
        if (!input.autoConnect || autoConnectPaused) return
        when (input.link) {
            is LinkState.Connected, is LinkState.Connecting, is LinkState.PairingRequired, is LinkState.Failed -> return
            else -> Unit
        }
        if (input.hosts.isEmpty() || input.known.isEmpty()) return

        val match = input.known.firstNotNullOfOrNull { known ->
            input.hosts.firstOrNull { it.instanceId == known.instanceId }?.let { known to it }
        } ?: return
        val (known, host) = match

        val current = input.link
        if (current is LinkState.Reconnecting
            && current.target.instanceId == known.instanceId
            && current.target.address == host.address
            && current.target.port == host.port
        ) {
            return
        }

        autoConnectPaused = false
        bridgeClient.connect(HostTarget(host.instanceId, host.name, host.address, host.port, known.token))
    }

    fun connectToHost(host: DiscoveredHost) {
        autoConnectPaused = false
        val known = knownHosts.value.firstOrNull { it.instanceId == host.instanceId }
        bridgeClient.connect(HostTarget(host.instanceId, host.name, host.address, host.port, known?.token))
    }

    fun connectKnownHost(host: KnownHostEntity) {
        autoConnectPaused = false
        val discovered = discoveredHosts.value.firstOrNull { it.instanceId == host.instanceId }
        bridgeClient.connect(
            HostTarget(
                instanceId = host.instanceId,
                name = discovered?.name ?: host.name,
                address = discovered?.address ?: host.address,
                port = discovered?.port ?: host.port,
                token = host.token,
            )
        )
    }

    /** Validates manual input and starts connecting. Returns an error message, or null when accepted. */
    fun connectManual(rawAddress: String, rawPort: String): String? {
        val address = rawAddress.trim()
        val port = rawPort.trim().toIntOrNull()
        if (address.isEmpty()) return "请输入电脑的 IP 地址"
        if (address.length > 253 || !address.matches(Regex("[A-Za-z0-9.-]+"))) return "IP 地址格式不正确"
        if (port == null || port !in 1..65535) return "端口必须是 1–65535 之间的数字"

        autoConnectPaused = false
        val known = knownHosts.value.firstOrNull { it.address == address && it.port == port }
        bridgeClient.connect(
            HostTarget(
                instanceId = known?.instanceId ?: "",
                name = known?.name ?: address,
                address = address,
                port = port,
                token = known?.token,
            )
        )
        return null
    }

    fun disconnect() {
        autoConnectPaused = true
        debounce.reset()
        bridgeClient.disconnect()
    }

    fun cancelPairing() {
        autoConnectPaused = true
        bridgeClient.disconnect()
    }

    fun submitPairCode(code: String) {
        bridgeClient.submitPairCode(code)
    }

    // --------------------------------------------------------------- capture

    /**
     * Short tap on the capture key: arms a single scan (one barcode, then capture stops), or
     * cancels a pending single scan when tapped again.
     */
    fun onCaptureTap() {
        if (!ensureConnectedForCapture()) return
        if (capture.mode == CaptureMode.IDLE) {
            // Start from a clean debounce state so a barcode already in view can be scanned at once.
            debounce.reset()
        }
        capture.onTap()
        _captureMode.value = capture.mode
    }

    /** Long press on the capture key: continuous scanning while the key stays held down. */
    fun onCaptureHoldStart() {
        if (!ensureConnectedForCapture()) return
        debounce.reset()
        capture.onHoldStart()
        _captureMode.value = capture.mode
    }

    /** The capture key was released or the press gesture was cancelled. */
    fun onCaptureHoldEnd() {
        capture.onHoldEnd()
        _captureMode.value = capture.mode
    }

    /** Stops any active capture, e.g. when the scan screen is left or the app is paused. */
    fun cancelCapture() {
        if (!capture.isActive && _captureMode.value == CaptureMode.IDLE) return
        capture.reset()
        _captureMode.value = CaptureMode.IDLE
    }

    private fun ensureConnectedForCapture(): Boolean {
        if (linkState.value is LinkState.Connected) return true
        emitEvent("尚未连接电脑，请先到「连接」页连接后再采集。", isError = true)
        return false
    }

    // ---------------------------------------------------------------- scans

    /**
     * Entry point for analysed camera frames. Frames are dropped entirely while capture is idle,
     * so aiming the camera at a barcode never sends anything until the capture key is used.
     * While active, [ScanDebounce] emits a code once while it stays in view and only re-arms after
     * it has been gone for the configured interval.
     */
    fun onCameraFrame(found: List<ScannedCode>) {
        if (!capture.isActive) return
        val accepted = debounce.onFrame(found.map { it.code }, System.currentTimeMillis()) ?: return
        val match = found.firstOrNull { it.code == accepted } ?: return
        capture.onDetectionAccepted()
        _captureMode.value = capture.mode
        onBarcodeDetected(match.code, match.format, manual = false)
    }

    /**
     * Records a scan in SQLite immediately and forwards it over the active authenticated session.
     * Camera detections are already gated by [onCameraFrame]; manual submissions always proceed.
     */
    fun onBarcodeDetected(code: String, format: String, manual: Boolean = false) {
        val prefs = _settings.value
        val connected = linkState.value as? LinkState.Connected
        val now = System.currentTimeMillis()

        if (connected == null) {
            if (manual) emitEvent("尚未连接电脑，无法发送。", isError = true)
            return
        }
        if (code.isEmpty() || code.length > Protocol.MAX_CODE_LENGTH) {
            feedback.warning(prefs.soundEnabled, prefs.vibrationEnabled)
            emitEvent("条码内容为空或超过长度上限，已忽略。", isError = true)
            return
        }
        if (manual) {
            // Remember manual codes so the camera does not immediately resend the same one.
            debounce.noteManual(code, now)
        }

        feedback.success(prefs.soundEnabled, prefs.vibrationEnabled)

        val scanId = UUID.randomUUID().toString()
        _lastScan.value = LastScanUi(scanId, code, format, ScanRecordEntity.STATUS_PENDING, null, now)

        // Database and socket work stay off the main thread so slow frames never delay delivery.
        viewModelScope.launch(Dispatchers.IO) {
            try {
                scanDao.insert(
                    ScanRecordEntity(
                        scanId = scanId,
                        code = code,
                        format = format,
                        hostName = connected.serverName,
                        hostId = connected.target.instanceId,
                        hostAddress = connected.target.address,
                        createdAt = now,
                        deliveryStatus = ScanRecordEntity.STATUS_PENDING,
                    )
                )
                val sent = bridgeClient.sendScan(scanId, code, format, now)
                if (!sent) {
                    val message = "连接已断开，未能发送"
                    scanDao.updateDelivery(scanId, ScanRecordEntity.STATUS_UNSENT, message)
                    _lastScan.update { current ->
                        if (current?.scanId == scanId) {
                            current.copy(status = ScanRecordEntity.STATUS_UNSENT, message = message, timestamp = System.currentTimeMillis())
                        } else {
                            current
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist or forward scan $scanId", e)
                val message = "保存或发送扫描记录失败：${describeError(e)}"
                runCatching { scanDao.updateDelivery(scanId, ScanRecordEntity.STATUS_ERROR, message) }
                _lastScan.update { current ->
                    if (current?.scanId == scanId) {
                        current.copy(status = ScanRecordEntity.STATUS_ERROR, message = message, timestamp = System.currentTimeMillis())
                    } else {
                        current
                    }
                }
            }
        }
    }

    private fun describeError(error: Throwable): String {
        val detail = error.message?.takeIf { it.isNotBlank() }
        return if (detail != null) "${error.javaClass.simpleName}：$detail" else error.javaClass.simpleName
    }

    fun submitManualCode(input: String) {
        if (input.isEmpty()) {
            emitEvent("请输入条码内容。", isError = true)
            return
        }
        onBarcodeDetected(input, "MANUAL", manual = true)
    }

    fun clearHistory() {
        viewModelScope.launch {
            runCatching {
                scanDao.clear()
                _lastScan.value = null
            }.onFailure { emitEvent("清空记录失败：${it.message}", isError = true) }
        }
    }

    // ------------------------------------------------------------- hosts/settings

    fun removeKnownHost(instanceId: String) {
        viewModelScope.launch {
            knownHostDao.delete(instanceId)
            val link = linkState.value
            if (link is LinkState.Connected && link.target.instanceId == instanceId) {
                autoConnectPaused = true
                bridgeClient.disconnect()
            } else if (link is LinkState.PairingRequired && link.target.instanceId == instanceId) {
                cancelPairing()
            }
            emitEvent("已移除手机端保存的配对信息；如需彻底撤销，请在电脑控制面板同时移除该手机。")
        }
    }

    fun updateDeviceName(raw: String) {
        val sanitized = SettingsStore.sanitizeDeviceName(raw)
        if (sanitized == _settings.value.deviceName) return
        settingsStore.deviceName = sanitized
        _settings.update { it.copy(deviceName = sanitized) }
        emitEvent("设备名称已更新，新连接将使用「$sanitized」。")
    }

    fun setSoundEnabled(enabled: Boolean) {
        settingsStore.soundEnabled = enabled
        _settings.update { it.copy(soundEnabled = enabled) }
    }

    fun setVibrationEnabled(enabled: Boolean) {
        settingsStore.vibrationEnabled = enabled
        _settings.update { it.copy(vibrationEnabled = enabled) }
    }

    fun setAutoConnect(enabled: Boolean) {
        settingsStore.autoConnect = enabled
        _settings.update { it.copy(autoConnect = enabled) }
        if (enabled && linkState.value is LinkState.Idle) {
            autoConnectPaused = false
        }
    }

    fun setDuplicateInterval(intervalMs: Long) {
        if (intervalMs !in SettingsStore.ALLOWED_DUPLICATE_INTERVALS) return
        settingsStore.duplicateIntervalMs = intervalMs
        debounce.intervalMs = intervalMs
        _settings.update { it.copy(duplicateIntervalMs = intervalMs) }
    }

    private fun emitEvent(message: String, isError: Boolean = false) {
        _events.tryEmit(UiEvent(message, isError))
    }

    private companion object {
        const val TAG = "MainViewModel"
    }
}
