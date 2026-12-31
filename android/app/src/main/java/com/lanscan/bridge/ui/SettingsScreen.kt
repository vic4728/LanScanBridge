package com.lanscan.bridge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lanscan.bridge.BuildConfig
import com.lanscan.bridge.MainViewModel
import com.lanscan.bridge.R
import com.lanscan.bridge.net.Protocol

@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current

    var nameInput by rememberSaveable { mutableStateOf(settings.deviceName) }
    var showUpdateDialog by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        BridgeCard {
            SectionLabel(text = "本机名称")
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it.take(48) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("例如 仓库扫码枪 01", fontSize = 14.sp) },
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 15.sp, color = TextPrimary),
                    shape = RoundedCornerShape(12.dp),
                    colors = dialogFieldColors(),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        viewModel.updateDeviceName(nameInput)
                        keyboard?.hide()
                    },
                    enabled = nameInput.isNotBlank() && nameInput != settings.deviceName,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentColor,
                        contentColor = AccentInk,
                        disabledContainerColor = CardHigh,
                        disabledContentColor = TextSecondary,
                    ),
                ) {
                    Text("保存", fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "电脑控制面板的已连接列表与电脑端历史都会显示这个名称，最多 48 个字符。",
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }

        Spacer(Modifier.height(12.dp))
        BridgeCard {
            SectionLabel(text = "扫码反馈")
            Spacer(Modifier.height(4.dp))
            ToggleRow(
                title = "扫描提示音",
                subtitle = "识别成功后播放短促提示音，类似硬件扫码枪的蜂鸣。",
                checked = settings.soundEnabled,
                onCheckedChange = viewModel::setSoundEnabled,
            )
            ToggleRow(
                title = "振动反馈",
                subtitle = "识别成功时轻微振动；条码超长或异常时给出更强的警告振动。",
                checked = settings.vibrationEnabled,
                onCheckedChange = viewModel::setVibrationEnabled,
            )
        }

        Spacer(Modifier.height(12.dp))
        BridgeCard {
            SectionLabel(text = "防重复扫描间隔")
            Spacer(Modifier.height(4.dp))
            Text(
                text = "相机持续看到同一个条码时只发送一次；条码离开画面超过该间隔后才允许再次扫描。需要连续扫同款商品时可调短。",
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(500L to "0.5 秒", 1_000L to "1 秒", 2_000L to "2 秒").forEach { (ms, label) ->
                    FilterChip(
                        selected = settings.duplicateIntervalMs == ms,
                        onClick = { viewModel.setDuplicateInterval(ms) },
                        label = { Text(label, fontSize = 13.sp) },
                        shape = RoundedCornerShape(10.dp),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = settings.duplicateIntervalMs == ms,
                            borderColor = BorderColor,
                            selectedBorderColor = AccentColor,
                            borderWidth = 1.dp,
                            selectedBorderWidth = 1.dp,
                        ),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = CardHigh,
                            labelColor = TextSecondary,
                            selectedContainerColor = AccentContainer,
                            selectedLabelColor = AccentColor,
                        ),
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        BridgeCard {
            SectionLabel(text = "连接行为")
            Spacer(Modifier.height(4.dp))
            ToggleRow(
                title = "自动连接已配对电脑",
                subtitle = "发现已配对过的电脑时自动建立连接并免密认证；关闭后需手动点击连接。",
                checked = settings.autoConnect,
                onCheckedChange = viewModel::setAutoConnect,
            )
        }

        Spacer(Modifier.height(12.dp))
        BridgeCard {
            SectionLabel(text = "版本更新")
            Spacer(Modifier.height(4.dp))
            Text(
                text = "当前版本 v${BuildConfig.VERSION_NAME}。自动检测 qr.viclai.top 的新版本，可查看更新内容并在线升级，下载校验 SHA-256 后自动运行安装包。",
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
            val info = updateState.info
            if (info != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "发现新版本 v${info.version}（${formatUpdateSize(info.size)}）",
                    color = UpdateGreenText,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            val statusMessage = updateState.statusMessage
            if (!statusMessage.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = statusMessage,
                    color = if (updateState.statusIsError) DangerColor else TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
            Spacer(Modifier.height(10.dp))
            if (info != null && !updateState.downloading) {
                Button(
                    onClick = {
                        if (updateState.downloadedApkPath != null) {
                            viewModel.installDownloadedUpdate()
                        } else {
                            showUpdateDialog = true
                        }
                    },
                    enabled = !updateState.checking,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.5.dp, UpdateGreen),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = UpdateGreenSurface,
                        contentColor = UpdateGreenText,
                        disabledContainerColor = CardHigh,
                        disabledContentColor = TextSecondary,
                    ),
                ) {
                    Text("●", color = UpdateGreen, fontSize = 12.sp)
                    Spacer(Modifier.width(6.dp))
                    Text("发现新版本", fontWeight = FontWeight.SemiBold)
                }
            } else {
                Button(
                    onClick = { viewModel.checkUpdate(manual = true) },
                    enabled = !updateState.checking && !updateState.downloading,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentColor,
                        contentColor = AccentInk,
                        disabledContainerColor = CardHigh,
                        disabledContentColor = TextSecondary,
                    ),
                ) {
                    val label = when {
                        updateState.downloading -> "下载中 ${updateState.progress}%"
                        updateState.checking -> "检查中…"
                        else -> "检查更新"
                    }
                    Text(label, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        BridgeCard {
            SectionLabel(text = "关于")
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.ic_brand_logo),
                    contentDescription = "LanScan Bridge 应用图标",
                    modifier = Modifier.size(48.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("LanScan Bridge", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("手机扫码枪 · 局域网扫码输入端", color = TextSecondary, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            InfoRow("应用版本", BuildConfig.VERSION_NAME)
            InfoRow("通信协议", "版本 ${Protocol.VERSION} · JSON 行协议")
            InfoRow("网络端口", "发现 UDP ${Protocol.DISCOVERY_PORT} · 接收 TCP ${Protocol.TCP_PORT}")
            InfoRow("条码识别", "ML Kit 离线识别（本机处理）")
            InfoRow("本地存储", "SQLite（lanscan.db）保存历史与配对凭据")
            Spacer(Modifier.height(8.dp))
            Text(
                text = "手机仅作为扫码输入端：识别到的条码会发送给已配对的电脑，由电脑模拟 USB 扫码枪向当前焦点窗口输入内容，手机端不保存任何电脑上的业务数据。",
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
        Spacer(Modifier.height(16.dp))
    }

    val available = updateState.info
    LaunchedEffect(available) {
        if (available == null) showUpdateDialog = false
    }
    LaunchedEffect(updateState.downloadedApkPath) {
        // Download finished and the system installer is launched automatically by the ViewModel.
        if (updateState.downloadedApkPath != null) showUpdateDialog = false
    }
    if (showUpdateDialog && available != null) {
        UpdateAvailableDialog(
            info = available,
            currentVersion = BuildConfig.VERSION_NAME,
            state = updateState,
            onUpdate = { viewModel.downloadAndInstallUpdate() },
            onDismiss = { showUpdateDialog = false },
        )
    }
}

internal fun formatUpdateSize(bytes: Long): String {
    if (bytes <= 0L) return "大小未知"
    val mb = bytes / 1024.0 / 1024.0
    return if (mb >= 1.0) String.format(java.util.Locale.US, "%.1f MB", mb) else "${bytes / 1024} KB"
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(end = 12.dp))
        Spacer(Modifier.weight(1f))
        Text(value, color = TextPrimary, fontSize = 13.sp)
    }
}
