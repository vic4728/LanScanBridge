package com.lanscan.bridge.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lanscan.bridge.LastScanUi
import com.lanscan.bridge.MainViewModel
import com.lanscan.bridge.MultiSelectUi
import com.lanscan.bridge.R
import com.lanscan.bridge.net.FormatLabels
import com.lanscan.bridge.net.LinkState
import com.lanscan.bridge.scanner.CameraPreview
import com.lanscan.bridge.scanner.CaptureMode
import com.lanscan.bridge.scanner.mapBoxToPreview
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.min
import kotlin.math.roundToInt

/** How long the scan key must be held before continuous scanning engages. */
private const val LONG_PRESS_MS = 350L

/** How long a held continuous scan must last before it locks and keeps running after release. */
private const val LOCK_HOLD_MS = 5000L

@Composable
fun ScanScreen(
    viewModel: MainViewModel,
    onOpenConnect: () -> Unit,
) {
    val context = LocalContext.current
    val linkState by viewModel.linkState.collectAsStateWithLifecycle()
    val lastScan by viewModel.lastScan.collectAsStateWithLifecycle()
    val captureMode by viewModel.captureMode.collectAsStateWithLifecycle()
    val multiSelect by viewModel.multiSelect.collectAsStateWithLifecycle()
    val connected = linkState as? LinkState.Connected

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
    }
    LaunchedEffect(Unit) {
        if (!hasPermission && !askedOnce) {
            askedOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.cancelCapture() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        viewModel.cancelCapture()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        ConnectionBanner(connected = connected, onOpenConnect = onOpenConnect)

        Spacer(Modifier.height(10.dp))

        // Camera viewport. Takes all remaining vertical space so the preview stays large.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF050A12))
                .border(1.dp, BorderColor, RoundedCornerShape(20.dp)),
        ) {
            if (hasPermission) {
                CameraPreview(
                    modifier = Modifier.fillMaxSize(),
                    isActive = { captureMode != CaptureMode.IDLE },
                    isChoosing = multiSelect != null,
                    heldCode = { viewModel.heldCode },
                    onFrame = { frame -> viewModel.onCameraFrame(frame) },
                    onFrozen = { frozen -> viewModel.onFrozenMultiFrame(frozen) },
                )
                ScanFrameOverlay(mode = captureMode, modifier = Modifier.fillMaxSize())
                val choice = multiSelect
                if (choice != null) {
                    MultiCodeOverlay(
                        choice = choice,
                        onSelect = { code -> viewModel.selectMultiCode(code) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                PreviewStatusChip(
                    connected = connected,
                    mode = captureMode,
                    choosing = choice != null,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp),
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CameraAlt,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "需要相机权限才能扫描条码",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "照片与画面只在本机处理，不会上传。",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentColor, contentColor = AccentInk),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("授权使用相机", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        CaptureButton(
            mode = captureMode,
            connected = connected != null,
            onTap = {
                if (hasPermission) viewModel.onCaptureTap() else permissionLauncher.launch(Manifest.permission.CAMERA)
            },
            onHoldStart = {
                if (hasPermission) viewModel.onCaptureHoldStart() else permissionLauncher.launch(Manifest.permission.CAMERA)
            },
            onHoldLock = { viewModel.onCaptureHoldLock() },
            onHoldEnd = { viewModel.onCaptureHoldEnd() },
        )

        if (lastScan != null) {
            Spacer(Modifier.height(8.dp))
            LastScanCard(lastScan = lastScan!!)
        } else {
            Spacer(Modifier.height(8.dp))
            val hint = when {
                multiSelect != null ->
                    "画面已固定：点击取景框内条码上的绿色箭头，选择要录入的那一个（移动手机不影响选择）。"
                connected == null -> "连接电脑后，扫码结果会自动键入当前窗口。"
                captureMode == CaptureMode.IDLE ->
                    "采集已关闭：只预览不发送，避免误扫。单击「扫码」扫一个条码，按住可连续扫码，按住 5 秒自动锁定连续扫码。"
                captureMode == CaptureMode.LOCKED ->
                    "连续扫码已锁定：对准条码逐个扫描，单击「扫码」键解除锁定。"
                else -> "扫描结果会实时显示在这里，并自动发送到电脑。"
            }
            Text(
                text = hint,
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        Spacer(Modifier.height(8.dp))
        ManualInputRow(
            enabled = true,
            onSend = { text -> viewModel.submitManualCode(text) },
        )
    }
}

@Composable
private fun ConnectionBanner(connected: LinkState.Connected?, onOpenConnect: () -> Unit) {
    val (dotColor, title, subtitle) = if (connected != null) {
        Triple(OkColor, "已连接 · ${connected.serverName}", "按下方「扫码」键开启采集，扫码结果自动键入电脑")
    } else {
        Triple(WarnColor, "尚未连接电脑", "先在同一 Wi-Fi 下连接电脑，再开始扫码")
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = CardBg,
        border = BorderStroke(1.dp, BorderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Dot(color = dotColor, size = 10)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(subtitle, color = TextSecondary, fontSize = 12.sp, maxLines = 1)
            }
            if (connected == null) {
                TextButton(onClick = onOpenConnect) {
                    Text("去连接", color = AccentColor, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private data class ChipStyle(
    val text: String,
    val foreground: Color,
    val background: Color,
    val border: Color,
)

@Composable
private fun PreviewStatusChip(
    connected: LinkState.Connected?,
    mode: CaptureMode,
    choosing: Boolean,
    modifier: Modifier = Modifier,
) {
    val style = when {
        choosing -> ChipStyle(
            text = "画面已固定 · 点击绿色箭头录入",
            foreground = OkColor,
            background = Color(0xCC0B1220),
            border = OkColor.copy(alpha = 0.7f),
        )
        connected == null -> ChipStyle(
            text = "尚未连接电脑 · 扫码暂不生效",
            foreground = WarnColor,
            background = Color(0xCC1A1205),
            border = WarnColor.copy(alpha = 0.5f),
        )
        mode == CaptureMode.IDLE -> ChipStyle(
            text = "采集已关闭 · 防误扫",
            foreground = TextSecondary,
            background = Color(0xCC0B1220),
            border = BorderColor,
        )
        mode == CaptureMode.SINGLE -> ChipStyle(
            text = "单次采集 · 对准一个条码",
            foreground = WarnColor,
            background = Color(0xCC2A1E05),
            border = WarnColor.copy(alpha = 0.55f),
        )
        mode == CaptureMode.CONTINUOUS -> ChipStyle(
            text = "连续采集 · 松开停止",
            foreground = AccentColor,
            background = Color(0xCC04201E),
            border = AccentColor.copy(alpha = 0.55f),
        )
        else -> ChipStyle(
            text = "连续扫码已锁定 · 单击解除",
            foreground = AccentColor,
            background = Color(0xCC04201E),
            border = AccentColor,
        )
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = style.background,
        border = BorderStroke(1.dp, style.border),
    ) {
        Text(
            text = style.text,
            color = style.foreground,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/**
 * Scan key. A short tap arms a single scan (one barcode, then capture stops; tapping again
 * cancels). Holding engages continuous capture, which lasts while the key is held; holding for
 * five seconds locks continuous capture so it keeps running after release, and a tap while
 * locked unlocks it back to idle.
 */
@Composable
private fun CaptureButton(
    mode: CaptureMode,
    connected: Boolean,
    onTap: () -> Unit,
    onHoldStart: () -> Unit,
    onHoldLock: () -> Unit,
    onHoldEnd: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val active = mode != CaptureMode.IDLE
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnHoldStart by rememberUpdatedState(onHoldStart)
    val currentOnHoldLock by rememberUpdatedState(onHoldLock)
    val currentOnHoldEnd by rememberUpdatedState(onHoldEnd)

    val containerColor = when (mode) {
        CaptureMode.IDLE -> if (connected) CardHigh else CardBg
        CaptureMode.SINGLE -> WarnColor
        CaptureMode.CONTINUOUS, CaptureMode.LOCKED -> AccentColor
    }
    val contentColor = when (mode) {
        CaptureMode.IDLE -> if (connected) AccentColor else TextSecondary
        CaptureMode.SINGLE -> Color(0xFF2B1D02)
        CaptureMode.CONTINUOUS, CaptureMode.LOCKED -> AccentInk
    }
    val borderColor = when (mode) {
        CaptureMode.IDLE -> if (connected) AccentColor.copy(alpha = 0.55f) else BorderColor
        CaptureMode.SINGLE -> WarnColor
        CaptureMode.CONTINUOUS, CaptureMode.LOCKED -> AccentColor
    }
    val title: String
    val subtitle: String
    when (mode) {
        CaptureMode.IDLE -> {
            title = if (connected) "扫码" else "连接电脑后可扫码"
            subtitle = "单击单扫 · 按住连扫 · 5 秒锁定"
        }
        CaptureMode.SINGLE -> {
            title = "单次采集 · 对准一个条码"
            subtitle = "扫到即停 · 再次单击取消"
        }
        CaptureMode.CONTINUOUS -> {
            title = "连续采集中 · 松开即停"
            subtitle = "按住满 5 秒自动锁定连续扫码"
        }
        CaptureMode.LOCKED -> {
            title = "连续扫码已锁定"
            subtitle = "单击「扫码」键解除锁定"
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .graphicsLayer {
                val scale = if (pressed) 0.975f else 1f
                scaleX = scale
                scaleY = scale
            }
            .semantics {
                role = Role.Button
                contentDescription = "$title。$subtitle"
            }
            .pointerInput(connected) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    val releasedEarly: Boolean? = withTimeoutOrNull(LONG_PRESS_MS) {
                        waitForUpOrCancellation() != null
                    }
                    when {
                        releasedEarly == null -> {
                            // Held long enough: continuous scanning while the key stays down.
                            if (connected) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentOnHoldStart()
                            val releasedBeforeLock: Boolean? = withTimeoutOrNull(LOCK_HOLD_MS) {
                                waitForUpOrCancellation() != null
                            }
                            if (releasedBeforeLock == null) {
                                // Held for five seconds: lock continuous scanning after release.
                                if (connected) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                currentOnHoldLock()
                                waitForUpOrCancellation()
                                currentOnHoldEnd()
                            } else if (releasedBeforeLock) {
                                currentOnHoldEnd()
                            }
                        }
                        releasedEarly -> currentOnTap()
                        else -> Unit
                    }
                    pressed = false
                }
            },
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(contentColor.copy(alpha = if (active) 0.18f else 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.QrCodeScanner,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = contentColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    color = contentColor.copy(alpha = 0.78f),
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }
            if (active) {
                val transition = rememberInfiniteTransition(label = "capturePulse")
                val pulse by transition.animateFloat(
                    initialValue = 0.3f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
                    label = "pulseAlpha",
                )
                Dot(color = contentColor.copy(alpha = pulse), size = 10)
                Spacer(Modifier.width(4.dp))
            }
        }
    }
}

/** Touch target and visible size of a tappable code marker in the viewfinder. */
private val MARKER_SIZE = 64.dp

/**
 * Shown over the camera preview when several codes were detected. Replaces the live preview with
 * the frozen still frame captured by the analyzer (same centre-crop mapping as the preview), dims
 * it slightly, puts a pulsing QR_X marker on every code of that frozen frame and shows the hint
 * at the bottom; tapping a marker selects that code. Because the still image and the marker
 * positions are fixed, moving the phone after the markers appear does not affect the selection.
 */
@Composable
private fun MultiCodeOverlay(
    choice: MultiSelectUi,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val viewWidth = constraints.maxWidth.toFloat()
        val viewHeight = constraints.maxHeight.toFloat()
        val markerSizePx = with(LocalDensity.current) { MARKER_SIZE.toPx() }
        choice.stillBitmap?.let { bitmap ->
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "已固定的多码画面",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(if (choice.stillBitmap != null) 0x33050A12 else 0x52050A12))
        )
        choice.candidates.forEachIndexed { index, candidate ->
            val box = candidate.box ?: return@forEachIndexed
            val marker = mapBoxToPreview(box, choice.imageAspect, viewWidth, viewHeight)
            SelectableCodeMarker(
                index = index,
                contentDescription = "选择第 ${index + 1} 个条码：${FormatLabels.label(candidate.format)}",
                onClick = { onSelect(candidate.code) },
                modifier = Modifier.offset {
                    IntOffset(
                        (marker.centerX - markerSizePx / 2f).roundToInt(),
                        (marker.centerY - markerSizePx / 2f).roundToInt(),
                    )
                },
            )
        }
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            shape = RoundedCornerShape(50),
            color = Color(0xE60B1220),
            border = BorderStroke(1.dp, OkColor.copy(alpha = 0.6f)),
        ) {
            Text(
                text = "扫描到多个码，请选择一个打开",
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * One tappable marker: the QR_X green arrow icon on a pulsing scale with an expanding ring, so it
 * reads as an animated prompt ("收缩动态显示"). Neighbouring markers are slightly out of phase.
 */
@Composable
private fun SelectableCodeMarker(
    index: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "multiCodeMarker")
    val phaseDelay = (index % 4) * 140
    val pulse by transition.animateFloat(
        initialValue = 0.84f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 720, delayMillis = phaseDelay, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "markerPulse",
    )
    val ring by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1300, delayMillis = phaseDelay, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "markerRing",
    )
    Box(
        modifier = modifier
            .size(MARKER_SIZE)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Button
                this.contentDescription = contentDescription
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val base = size.minDimension / 2f
            val radius = base * (0.58f + 0.42f * ring)
            drawCircle(
                color = OkColor.copy(alpha = (1f - ring) * 0.55f),
                radius = radius,
                style = Stroke(width = 2.dp.toPx()),
            )
        }
        Image(
            painter = painterResource(R.drawable.ic_qr_select),
            contentDescription = null,
            modifier = Modifier
                .size(48.dp)
                .graphicsLayer {
                    scaleX = pulse
                    scaleY = pulse
                },
        )
    }
}

@Composable
private fun ScanFrameOverlay(mode: CaptureMode, modifier: Modifier = Modifier) {
    val active = mode != CaptureMode.IDLE
    val baseColor = when (mode) {
        CaptureMode.IDLE -> TextSecondary
        CaptureMode.SINGLE -> WarnColor
        CaptureMode.CONTINUOUS, CaptureMode.LOCKED -> AccentColor
    }
    val transition = rememberInfiniteTransition(label = "framePulse")
    val pulse by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "frameAlpha",
    )
    Canvas(modifier = modifier) {
        val side = min(size.width, size.height) * 0.68f
        val left = (size.width - side) / 2f
        val top = (size.height - side) / 2f
        val arm = side * 0.16f
        val stroke = 4.dp.toPx()
        val color = if (active) baseColor.copy(alpha = 0.55f + 0.45f * pulse) else baseColor.copy(alpha = 0.4f)
        fun line(start: Offset, end: Offset) {
            drawLine(color = color, start = start, end = end, strokeWidth = stroke, cap = StrokeCap.Round)
        }
        // Top-left
        line(Offset(left, top + arm), Offset(left, top))
        line(Offset(left, top), Offset(left + arm, top))
        // Top-right
        line(Offset(left + side - arm, top), Offset(left + side, top))
        line(Offset(left + side, top), Offset(left + side, top + arm))
        // Bottom-left
        line(Offset(left, top + side - arm), Offset(left, top + side))
        line(Offset(left, top + side), Offset(left + arm, top + side))
        // Bottom-right
        line(Offset(left + side - arm, top + side), Offset(left + side, top + side))
        line(Offset(left + side, top + side), Offset(left + side, top + side - arm))
    }
}

@Composable
private fun LastScanCard(lastScan: LastScanUi) {
    val chipColor = statusColor(lastScan.status)
    BridgeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                MonoCode(text = lastScan.code, fontSize = 16)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${FormatLabels.label(lastScan.format)} · ${formatClock(lastScan.timestamp)}",
                    color = TextSecondary,
                    fontSize = 12.sp,
                )
            }
            Spacer(Modifier.width(10.dp))
            StatusChip(text = FormatLabels.statusLabel(lastScan.status), color = chipColor)
        }
        if (!lastScan.message.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(text = lastScan.message, color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun ManualInputRow(enabled: Boolean, onSend: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val send = {
        val value = text.trim()
        if (value.isNotEmpty()) {
            onSend(value)
            text = ""
            keyboard?.hide()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.weight(1f),
            placeholder = { Text("无法扫码？手动输入条码内容", fontSize = 14.sp) },
            singleLine = true,
            enabled = enabled,
            shape = RoundedCornerShape(14.dp),
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 15.sp, color = TextPrimary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = AccentColor,
                unfocusedBorderColor = BorderColor,
                disabledBorderColor = BorderColor,
                cursorColor = AccentColor,
                focusedContainerColor = CardBg,
                unfocusedContainerColor = CardBg,
                focusedPlaceholderColor = TextSecondary,
                unfocusedPlaceholderColor = TextSecondary,
            ),
        )
        Spacer(Modifier.width(10.dp))
        Button(
            onClick = { send() },
            enabled = enabled && text.isNotBlank(),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AccentColor,
                contentColor = AccentInk,
                disabledContainerColor = CardHigh,
                disabledContentColor = TextSecondary,
            ),
            modifier = Modifier.height(52.dp),
        ) {
            Text("发送", fontWeight = FontWeight.SemiBold)
        }
    }
}
