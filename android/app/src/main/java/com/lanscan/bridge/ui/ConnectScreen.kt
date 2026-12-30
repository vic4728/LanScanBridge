package com.lanscan.bridge.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lanscan.bridge.MainViewModel
import com.lanscan.bridge.data.db.KnownHostEntity
import com.lanscan.bridge.net.DiscoveredHost
import com.lanscan.bridge.net.LinkState
import com.lanscan.bridge.net.Protocol

@Composable
fun ConnectScreen(viewModel: MainViewModel) {
    val linkState by viewModel.linkState.collectAsStateWithLifecycle()
    val discovered by viewModel.discoveredHosts.collectAsStateWithLifecycle()
    val knownHosts by viewModel.knownHosts.collectAsStateWithLifecycle()

    var showManualDialog by remember { mutableStateOf(false) }
    var pendingRemoval by remember { mutableStateOf<KnownHostEntity?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        LinkStatusCard(link = linkState, viewModel = viewModel)

        Spacer(Modifier.height(12.dp))
        BridgeCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel(text = "局域网中的电脑", modifier = Modifier.weight(1f))
                if (discovered.isNotEmpty()) {
                    StatusChip(text = "${discovered.size} 台在线", color = AccentColor)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "自动发现同一 Wi-Fi 下正在运行的电脑端（UDP ${Protocol.DISCOVERY_PORT} 广播）。",
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(8.dp))
            if (discovered.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = AccentColor,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("正在搜索… 请确认电脑端已启动，且防火墙允许 UDP/TCP 端口。", color = TextSecondary, fontSize = 13.sp)
                }
            } else {
                discovered.forEach { host ->
                    DiscoveredHostRow(
                        host = host,
                        link = linkState,
                        paired = host.paired || knownHosts.any { it.instanceId == host.instanceId },
                        onConnect = { viewModel.connectToHost(host) },
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        BridgeCard {
            SectionLabel(text = "已配对过的电脑")
            Spacer(Modifier.height(4.dp))
            Text(
                text = "配对成功后自动保存凭据，之后靠近同一网络会自动免密重连。",
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(8.dp))
            if (knownHosts.isEmpty()) {
                EmptyHint("还没有配对记录。连接电脑后输入电脑上显示的 6 位配对码即可。")
            } else {
                knownHosts.forEach { host ->
                    KnownHostRow(
                        host = host,
                        link = linkState,
                        onConnect = { viewModel.connectKnownHost(host) },
                        onRemove = { pendingRemoval = host },
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = { showManualDialog = true },
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, BorderColor),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary, containerColor = CardBg),
        ) {
            Text("手动输入 IP 地址连接", fontWeight = FontWeight.Medium)
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "提示：若自动发现失败，请确认手机与电脑处于同一网段、路由器未开启 AP 隔离，并查看电脑 IP（默认端口 ${Protocol.TCP_PORT}）。",
            color = TextSecondary,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(16.dp))
    }

    if (showManualDialog) {
        ManualConnectDialog(
            onDismiss = { showManualDialog = false },
            onConnect = { address, port -> viewModel.connectManual(address, port) },
        )
    }

    val removal = pendingRemoval
    if (removal != null) {
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            containerColor = CardBg,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("移除已配对的电脑？") },
            text = {
                Text(
                    "将删除本机保存的「${removal.name}」配对凭据，之后需要重新输入配对码。" +
                        "若要彻底撤销授权，请在电脑控制面板中同时移除本机。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeKnownHost(removal.instanceId)
                    pendingRemoval = null
                }) {
                    Text("移除", color = DangerColor, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) {
                    Text("取消", color = TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun LinkStatusCard(link: LinkState, viewModel: MainViewModel) {
    val dotColor: Color
    val title: String
    val detail: String
    when (link) {
        LinkState.Idle -> {
            dotColor = TextSecondary
            title = "未连接"
            detail = "请选择下方搜索到的电脑，或手动输入电脑 IP 地址进行连接。"
        }
        is LinkState.Connecting -> {
            dotColor = InfoColor
            title = "正在连接「${link.target.name}」"
            detail = "${link.target.address}:${link.target.port}"
        }
        is LinkState.PairingRequired -> {
            dotColor = WarnColor
            title = "等待输入配对码"
            detail = "电脑「${link.serverName}」需要 6 位配对码，请查看电脑控制面板。"
        }
        is LinkState.Connected -> {
            dotColor = OkColor
            title = "已连接 · ${link.serverName}"
            detail = buildString {
                append("USB 扫码枪已就绪")
                append(if (link.autoEnter) " · 扫描后自动输入回车" else " · 电脑端已关闭自动回车")
                append(" · ${link.target.address}:${link.target.port}")
            }
        }
        is LinkState.Reconnecting -> {
            dotColor = WarnColor
            title = "连接中断，正在重连（第 ${link.attempt} 次）"
            detail = "${link.lastError ?: "等待电脑响应"}，约 ${(link.delayMs / 1000).coerceAtLeast(1)} 秒后重试…"
        }
        is LinkState.Failed -> {
            dotColor = DangerColor
            title = "连接失败"
            detail = "${link.message}（${link.target.address}:${link.target.port}）"
        }
    }

    BridgeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(color = dotColor, size = 10)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(detail, color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
        when (link) {
            is LinkState.Connecting, is LinkState.Reconnecting -> {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = viewModel::disconnect,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BorderColor),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                ) { Text("取消") }
            }
            is LinkState.PairingRequired -> {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = viewModel::cancelPairing,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BorderColor),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                ) { Text("取消配对") }
            }
            is LinkState.Connected -> {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = viewModel::disconnect,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, BorderColor),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                ) { Text("断开连接") }
            }
            is LinkState.Failed -> {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.connectManual(link.target.address, link.target.port.toString()) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentColor, contentColor = AccentInk),
                    ) { Text("重试", fontWeight = FontWeight.SemiBold) }
                    OutlinedButton(
                        onClick = viewModel::disconnect,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, BorderColor),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                    ) { Text("关闭") }
                }
            }
            LinkState.Idle -> Unit
        }
    }
}

@Composable
private fun DiscoveredHostRow(
    host: DiscoveredHost,
    link: LinkState,
    paired: Boolean,
    onConnect: () -> Unit,
) {
    val busy = (link is LinkState.Connecting && link.target.address == host.address && link.target.port == host.port) ||
        (link is LinkState.Connected && link.target.address == host.address && link.target.port == host.port)
    val connectedToThis = link is LinkState.Connected && link.target.address == host.address && link.target.port == host.port
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = CardHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Computer, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = host.name,
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (paired) {
                        Spacer(Modifier.width(8.dp))
                        StatusChip(text = "已配对", color = AccentColor)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${host.address}:${host.port}",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (connectedToThis) {
                StatusChip(text = "已连接", color = OkColor)
            } else {
                Button(
                    onClick = onConnect,
                    enabled = !busy,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentColor,
                        contentColor = AccentInk,
                        disabledContainerColor = CardBg,
                        disabledContentColor = TextSecondary,
                    ),
                ) {
                    Text(if (busy) "连接中…" else if (paired) "连接" else "配对", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun KnownHostRow(
    host: KnownHostEntity,
    link: LinkState,
    onConnect: () -> Unit,
    onRemove: () -> Unit,
) {
    val connectedToThis = link is LinkState.Connected && link.target.instanceId == host.instanceId
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = CardHigh,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(host.name, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${host.address}:${host.port} · 上次连接 ${formatDateTime(host.lastConnectedAt)}",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }
            if (connectedToThis) {
                StatusChip(text = "已连接", color = OkColor, modifier = Modifier.padding(end = 6.dp))
            } else {
                TextButton(onClick = onConnect) {
                    Text("连接", color = AccentColor, fontWeight = FontWeight.SemiBold)
                }
            }
            TextButton(onClick = onRemove) {
                Text("移除", color = TextSecondary)
            }
        }
    }
}

@Composable
private fun ManualConnectDialog(
    onDismiss: () -> Unit,
    onConnect: (address: String, port: String) -> String?,
) {
    var address by remember { mutableStateOf("") }
    var port by remember { mutableStateOf(Protocol.TCP_PORT.toString()) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text("手动连接电脑") },
        text = {
            Column {
                Text("输入电脑在局域网中的 IP 地址与接收端口。", color = TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it; error = null },
                    label = { Text("电脑 IP 地址") },
                    placeholder = { Text("例如 192.168.1.10") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = RoundedCornerShape(12.dp),
                    colors = dialogFieldColors(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = port,
                    onValueChange = { value -> port = value.filter { it.isDigit() }.take(5); error = null },
                    label = { Text("端口") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp),
                    colors = dialogFieldColors(),
                )
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error!!, color = DangerColor, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val message = onConnect(address, port)
                if (message == null) onDismiss() else error = message
            }) {
                Text("连接", color = AccentColor, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = TextSecondary) }
        },
    )
}

@Composable
fun dialogFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AccentColor,
    unfocusedBorderColor = BorderColor,
    cursorColor = AccentColor,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedLabelColor = AccentColor,
    unfocusedLabelColor = TextSecondary,
    focusedPlaceholderColor = TextSecondary,
    unfocusedPlaceholderColor = TextSecondary,
)
