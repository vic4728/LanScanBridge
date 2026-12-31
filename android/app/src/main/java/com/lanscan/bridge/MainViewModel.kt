package com.lanscan.bridge

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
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
import com.lanscan.bridge.net.UpdateInfo
import com.lanscan.bridge.scanner.CaptureController
import com.lanscan.bridge.scanner.CaptureMode
import com.lanscan.bridge.scanner.FrameScan
import com.lanscan.bridge.scanner.FrozenMultiFrame
import com.lanscan.bridge.scanner.MultiCodeChooser
import com.lanscan.bridge.scanner.ScanDebounce
import com.lanscan.bridge.scanner.ScannedCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class LastScanUi(
    val scanId: String,
    val code: String,
    val format: String,
    val status: String,
    val message: String?,
    val timestamp: Long,
)

/**
 * Frozen still frame shown while several codes are visible. [stillBitmap] is the captured frame
 * the [candidates] (and their boxes) belong to; markers are positioned against it and never
 * follow live camera frames, so moving the phone does not disturb the selection.
 */
data class MultiSelectUi(
    val imageAspect: Float,
    val candidates: List<ScannedCode>,
    val stillBitmap: Bitmap?,
)

data class UiEvent(
    val message: String,
    val isError: Boolean = false,
)

data class UpdateUiState(
    val checking: Boolean = false,
    val info: UpdateInfo? = null,
    val downloading: Boolean = false,
    val progress: Int = 0,
    val downloadedApkPath: String? = null,
    val statusMessage: String? = null,
    val statusIsError: Boolean = false,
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
    private val updateClient = container.updateClient
    private val debounce = ScanDebounce(settingsStore.duplicateIntervalMs)
    private val capture = CaptureController()
    private val chooser = MultiCodeChooser()

    /** The code currently held in view by [debounce]; the camera analyzer must not freeze multi-code frames containing it. */
    val heldCode: String?
        get() = debounce.heldCode

    private val _captureMode = MutableStateFlow(CaptureMode.IDLE)
    val captureMode: StateFlow<CaptureMode> = _captureMode.asStateFlow()

    /** Non-null while several codes are visible and the user has to tap one in the viewfinder. */
    private val _multiSelect = MutableStateFlow<MultiSelectUi?>(null)
    val multiSelect: StateFlow<MultiSelectUi?> = _multiSelect.asStateFlow()

    private val _updateState = MutableStateFlow(UpdateUiState())
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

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
    private var awaitingInstallPermission = false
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
                    closeChooser()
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

        viewModelScope.launch {
            delay(1_500)
            checkUpdate(manual = false)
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
     * Short tap on the scan key: arms a single scan (one barcode, then capture stops), cancels a
     * pending single scan when tapped again, or unlocks a locked continuous scan.
     */
    fun onCaptureTap() {
        if (!ensureConnectedForCapture()) return
        if (capture.mode == CaptureMode.IDLE) {
            // Start from a clean debounce state so a barcode already in view can be scanned at once.
            debounce.reset()
        }
        capture.onTap()
        if (capture.mode == CaptureMode.IDLE) closeChooser()
        _captureMode.value = capture.mode
    }

    /** Long press on the scan key: continuous scanning while the key stays held down. */
    fun onCaptureHoldStart() {
        if (!ensureConnectedForCapture()) return
        debounce.reset()
        closeChooser()
        capture.onHoldStart()
        _captureMode.value = capture.mode
    }

    /** The scan key has been held for five seconds: lock continuous scanning after release. */
    fun onCaptureHoldLock() {
        if (capture.onHoldLock()) {
            _captureMode.value = capture.mode
            emitEvent("已锁定连续扫码，单击「扫码」键可解除锁定。")
        }
    }

    /** The scan key was released or the press gesture was cancelled. */
    fun onCaptureHoldEnd() {
        capture.onHoldEnd()
        if (capture.mode == CaptureMode.IDLE) closeChooser()
        _captureMode.value = capture.mode
    }

    /** Stops any active capture, e.g. when the scan screen is left or the app is paused. */
    fun cancelCapture() {
        if (!capture.isActive && _captureMode.value == CaptureMode.IDLE && !chooser.active) return
        capture.reset()
        closeChooser()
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
     *
     * Several codes in one frame never reach this method: the analyzer freezes the best frame of
     * a short multi-code burst and hands it over through [onFrozenMultiFrame], after which live
     * frames pause until the user picks a code ([selectMultiCode]) or the selection is dismissed.
     * Single-code frames keep the previous behaviour: [ScanDebounce] emits a code once while it
     * stays in view and only re-arms after it has been gone for the configured interval.
     */
    fun onCameraFrame(frame: FrameScan) {
        if (!capture.isActive) return
        if (chooser.active) return
        val codes = frame.codes.map { it.code }
        val accepted = debounce.onFrame(codes, System.currentTimeMillis()) ?: return
        val match = frame.codes.firstOrNull { it.code == accepted } ?: return
        capture.onDetectionAccepted()
        _captureMode.value = capture.mode
        onBarcodeDetected(match.code, match.format, manual = false)
    }

    /**
     * The analyzer froze the best still frame of a short burst that showed several codes. Opens the
     * frozen selection overlay: the still picture and its markers stay fixed no matter how the
     * phone moves; only the user picking a marker (or cancelling capture) ends it.
     */
    fun onFrozenMultiFrame(frozen: FrozenMultiFrame) {
        if (!capture.isActive || chooser.active) return
        chooser.open(frozen.candidates, frozen.imageAspect)
        if (!chooser.active) return
        _multiSelect.value = MultiSelectUi(chooser.imageAspect, chooser.candidates, frozen.bitmap)
    }

    /**
     * The user tapped the marker of [code] on the frozen still while several codes were visible.
     * Submits that code, then single capture disarms (continuous/locked capture keeps running)
     * and the chosen code is suppressed until it leaves the view, so the same selection is not
     * immediately sent again or offered again while the codes remain in view.
     */
    fun selectMultiCode(code: String) {
        if (!chooser.active) return
        val picked = chooser.candidates.firstOrNull { it.code == code } ?: return
        closeChooser()
        debounce.noteManual(picked.code, System.currentTimeMillis())
        capture.onDetectionAccepted()
        _captureMode.value = capture.mode
        onBarcodeDetected(picked.code, picked.format, manual = false)
    }

    private fun closeChooser() {
        if (!chooser.active && _multiSelect.value == null) return
        chooser.close()
        _multiSelect.value = null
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

    // ---------------------------------------------------------------- updates

    /** Checks qr.viclai.top for a newer release. Silent when [manual] is false (startup check). */
    fun checkUpdate(manual: Boolean = true) {
        val state = _updateState.value
        if (state.checking || state.downloading) return
        _updateState.update {
            it.copy(
                checking = true,
                statusMessage = if (manual) "正在检查更新…" else it.statusMessage,
                statusIsError = false,
            )
        }
        viewModelScope.launch {
            try {
                val info = updateClient.check(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
                if (info == null) {
                    _updateState.update {
                        it.copy(
                            checking = false,
                            info = null,
                            downloadedApkPath = null,
                            statusMessage = "当前已是最新版本 v${BuildConfig.VERSION_NAME}",
                            statusIsError = false,
                        )
                    }
                    if (manual) emitEvent("当前已是最新版本 v${BuildConfig.VERSION_NAME}。")
                } else {
                    _updateState.update {
                        it.copy(
                            checking = false,
                            info = info,
                            downloadedApkPath = null,
                            statusMessage = null,
                            statusIsError = false,
                        )
                    }
                    emitEvent(
                        if (manual) "发现新版本 v${info.version}，点击「● 发现新版本」查看更新内容并升级。"
                        else "发现新版本 v${info.version}，可在「设置 → 版本更新」中升级。"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (manual) {
                    val message = "检查更新失败：${describeError(e)}"
                    _updateState.update {
                        it.copy(checking = false, statusMessage = message, statusIsError = true)
                    }
                    emitEvent(message, isError = true)
                } else {
                    // Background check at launch: stay quiet when offline, the user can retry manually.
                    _updateState.update { it.copy(checking = false) }
                }
            }
        }
    }

    /** Downloads the available APK, verifies its SHA-256 and opens the system installer. */
    fun downloadAndInstallUpdate() {
        val state = _updateState.value
        val info = state.info ?: return
        if (state.downloading) return
        val app = getApplication<Application>()
        val directory = File(app.filesDir, "updates").apply { mkdirs() }
        val target = File(directory, "LanScanBridge-${info.version}.apk")

        _updateState.update {
            it.copy(
                downloading = true,
                progress = 0,
                downloadedApkPath = null,
                statusMessage = "正在下载 v${info.version}…",
                statusIsError = false,
            )
        }
        viewModelScope.launch {
            try {
                val downloaded = withContext(Dispatchers.IO) {
                    updateClient.download(info, target) { percent ->
                        _updateState.update { current -> current.copy(progress = percent) }
                    }
                }
                _updateState.update {
                    it.copy(
                        downloading = false,
                        progress = 100,
                        downloadedApkPath = downloaded.absolutePath,
                        statusMessage = "升级包已下载并通过 SHA-256 校验。",
                        statusIsError = false,
                    )
                }
                installDownloadedUpdate()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = "下载升级包失败：${describeError(e)}"
                _updateState.update {
                    it.copy(downloading = false, statusMessage = message, statusIsError = true)
                }
                emitEvent(message, isError = true)
            }
        }
    }

    /** Called from Activity.onResume: once the install permission is granted we install automatically. */
    fun onAppResumed() {
        if (!awaitingInstallPermission) return
        val app = getApplication<Application>()
        if (app.packageManager.canRequestPackageInstalls() && _updateState.value.downloadedApkPath != null) {
            awaitingInstallPermission = false
            installDownloadedUpdate()
        }
    }

    /** Hands the verified APK to Android's package installer (asks for install permission first). */
    fun installDownloadedUpdate() {
        val path = _updateState.value.downloadedApkPath ?: return
        val apk = File(path)
        if (!apk.exists()) {
            _updateState.update {
                it.copy(
                    downloadedApkPath = null,
                    statusMessage = "升级包文件不存在，请重新下载。",
                    statusIsError = true,
                )
            }
            return
        }

        val app = getApplication<Application>()
        if (!app.packageManager.canRequestPackageInstalls()) {
            awaitingInstallPermission = true
            _updateState.update {
                it.copy(
                    statusMessage = "请允许本应用安装未知应用，开启后返回应用将自动安装。",
                    statusIsError = false,
                )
            }
            emitEvent("请在系统设置中开启「安装未知应用」，返回后会自动安装。")
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${app.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(intent)
            } catch (e: Exception) {
                awaitingInstallPermission = false
                emitEvent("无法打开安装权限设置：${describeError(e)}", isError = true)
            }
            return
        }

        awaitingInstallPermission = false
        try {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", apk)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(intent)
            _updateState.update {
                it.copy(statusMessage = "已自动运行安装包，请按系统提示完成安装。", statusIsError = false)
            }
        } catch (e: Exception) {
            val message = "无法启动系统安装程序：${describeError(e)}"
            _updateState.update { it.copy(statusMessage = message, statusIsError = true) }
            emitEvent(message, isError = true)
        }
    }

    private fun emitEvent(message: String, isError: Boolean = false) {
        _events.tryEmit(UiEvent(message, isError))
    }

    private companion object {
        const val TAG = "MainViewModel"
    }
}
