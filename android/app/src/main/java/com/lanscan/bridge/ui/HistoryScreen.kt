package com.lanscan.bridge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lanscan.bridge.MainViewModel
import com.lanscan.bridge.data.db.ScanRecordEntity
import com.lanscan.bridge.net.FormatLabels

@Composable
fun HistoryScreen(viewModel: MainViewModel) {
    val history by viewModel.scanHistory.collectAsStateWithLifecycle()
    var showClearConfirm by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("扫描记录", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "保存在本机 SQLite 数据库 · 显示最近 ${history.size} 条",
                    color = TextSecondary,
                    fontSize = 12.sp,
                )
            }
            TextButton(onClick = { showClearConfirm = true }, enabled = history.isNotEmpty()) {
                Text(
                    text = "清空",
                    color = if (history.isEmpty()) TextSecondary.copy(alpha = 0.5f) else DangerColor,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        if (history.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("暂无扫描记录", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "连接电脑后扫描的每一个条码都会记录在这里，并显示电脑端的处理结果。",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items = history, key = { it.id }) { record ->
                    HistoryRow(record = record)
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = CardBg,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("清空扫描记录？") },
            text = { Text("将删除本机保存的全部扫描历史（共 ${history.size} 条），不会影响电脑端的记录与已配对设备。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearHistory()
                    showClearConfirm = false
                }) {
                    Text("清空", color = DangerColor, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("取消", color = TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun HistoryRow(record: ScanRecordEntity) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = CardBg,
        border = BorderStroke(1.dp, BorderColor),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MonoCode(text = record.code, fontSize = 15, maxLines = 2)
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                StatusChip(text = FormatLabels.statusLabel(record.deliveryStatus), color = statusColor(record.deliveryStatus))
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = "${FormatLabels.label(record.format)} · ${formatDateTime(record.createdAt)} · ${record.hostName}",
                color = TextSecondary,
                fontSize = 12.sp,
            )
            if (!record.ackMessage.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = record.ackMessage,
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
        }
    }
}
