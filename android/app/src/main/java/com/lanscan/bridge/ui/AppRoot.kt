package com.lanscan.bridge.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lanscan.bridge.MainViewModel
import com.lanscan.bridge.net.LinkState
import kotlinx.coroutines.delay

enum class BridgeTab(val label: String, val icon: ImageVector) {
    Scan("扫码", Icons.Outlined.QrCodeScanner),
    Connect("连接", Icons.Outlined.Link),
    History("记录", Icons.Outlined.History),
    Settings("设置", Icons.Outlined.Settings),
}

@Composable
fun AppRoot(viewModel: MainViewModel) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(BridgeTab.Scan) }
    val linkState by viewModel.linkState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            Toast.makeText(
                context,
                event.message,
                if (event.isError) Toast.LENGTH_LONG else Toast.LENGTH_SHORT,
            ).show()
        }
    }

    Scaffold(
        containerColor = Bg,
        bottomBar = {
            Column {
                HorizontalDivider(color = BorderColor)
                NavigationBar(containerColor = CardBg, tonalElevation = 0.dp) {
                    BridgeTab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = { tab = item },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label, fontSize = 12.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = AccentColor,
                                selectedTextColor = AccentColor,
                                indicatorColor = AccentContainer,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                BridgeTab.Scan -> ScanScreen(viewModel = viewModel, onOpenConnect = { tab = BridgeTab.Connect })
                BridgeTab.Connect -> ConnectScreen(viewModel = viewModel)
                BridgeTab.History -> HistoryScreen(viewModel = viewModel)
                BridgeTab.Settings -> SettingsScreen(viewModel = viewModel)
            }
        }
    }

    val pairing = linkState as? LinkState.PairingRequired
    if (pairing != null) {
        PairingDialog(
            state = pairing,
            onSubmit = viewModel::submitPairCode,
            onCancel = viewModel::cancelPairing,
        )
    }
}

@Composable
private fun PairingDialog(
    state: LinkState.PairingRequired,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var code by rememberSaveable(state.target.address, state.target.port) { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val canSubmit = code.length == 6 && !state.submitting

    LaunchedEffect(Unit) {
        delay(180)
        runCatching { focusRequester.requestFocus() }
    }

    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = CardBg,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        shape = RoundedCornerShape(20.dp),
        title = { Text("输入配对码", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "首次连接电脑「${state.serverName}」需要验证。请打开电脑托盘中的 LanScan Bridge 控制面板，输入其显示的 6 位配对码。",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { raw -> code = raw.filter { it.isDigit() }.take(6) },
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    enabled = !state.submitting,
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = "6 位数字",
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                            color = TextSecondary.copy(alpha = 0.6f),
                        )
                    },
                    textStyle = TextStyle(
                        fontSize = 26.sp,
                        letterSpacing = 10.sp,
                        textAlign = TextAlign.Center,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                    ),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { if (canSubmit) onSubmit(code) }),
                    shape = RoundedCornerShape(14.dp),
                    colors = dialogFieldColors(),
                )
                if (!state.error.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(state.error, color = DangerColor, fontSize = 13.sp, textAlign = TextAlign.Center)
                }
                if (state.attemptsRemaining != null && state.attemptsRemaining > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text("剩余尝试次数：${state.attemptsRemaining}", color = TextSecondary, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(code) }, enabled = canSubmit) {
                if (state.submitting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AccentColor)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = if (state.submitting) "验证中…" else "配对",
                    color = if (canSubmit) AccentColor else TextSecondary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("取消", color = TextSecondary)
            }
        },
    )
}
