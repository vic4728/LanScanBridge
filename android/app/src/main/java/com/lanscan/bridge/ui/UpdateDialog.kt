package com.lanscan.bridge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lanscan.bridge.UpdateUiState
import com.lanscan.bridge.net.UpdateInfo

/** Green accent used for the "new version available" button and the download progress. */
val UpdateGreen = Color(0xFF34D399)
val UpdateGreenText = Color(0xFF6EE7B7)
val UpdateGreenSurface = Color(0xFF10291F)
val UpdateBlue = Color(0xFF2563EB)
val UpdateRed = Color(0xFFDC2626)
val UpdateTrack = Color(0xFF1C2B43)

/**
 * Theme-consistent dialog for an available update: shows the release notes with a blue [更新]
 * button and a red [取消] button; once [更新] is tapped it switches to a green progress bar with
 * a percentage. The ViewModel launches the system installer automatically after the download is
 * verified.
 */
@Composable
fun UpdateAvailableDialog(
    info: UpdateInfo,
    currentVersion: String,
    state: UpdateUiState,
    onUpdate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val downloading = state.downloading
    val completed = state.downloadedApkPath != null
    val error = if (state.statusIsError) state.statusMessage else null

    AlertDialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        containerColor = CardBg,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        shape = RoundedCornerShape(20.dp),
        title = {
            Column {
                Text(
                    text = if (downloading || completed) "正在下载 v${info.version}" else "发现新版本 v${info.version}",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "当前版本 v$currentVersion · 升级包大小 ${formatUpdateSize(info.size)}",
                    color = TextSecondary,
                    fontSize = 12.sp,
                )
            }
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (downloading || completed) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (completed) "下载完成，正在自动运行安装包…" else "正在下载升级包并校验 SHA-256…",
                        color = TextSecondary,
                        fontSize = 12.5.sp,
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val fraction = (state.progress.coerceIn(0, 100)) / 100f
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(UpdateTrack),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(UpdateGreen),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "${state.progress}%",
                            color = UpdateGreen,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "下载完成后将自动校验 SHA-256 并运行安装包。",
                        color = TextSecondary.copy(alpha = 0.75f),
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                    )
                } else {
                    Text(
                        text = "更新内容",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF0E1729))
                            .padding(12.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                        ) {
                            Text(
                                text = info.notes.trim().ifBlank { "（无更新说明）" },
                                color = Color(0xFFCBD5E1),
                                fontSize = 12.5.sp,
                                lineHeight = 19.sp,
                            )
                        }
                    }
                    if (error != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(error, color = DangerColor, fontSize = 12.sp, lineHeight = 17.sp)
                    }
                }
            }
        },
        confirmButton = {
            if (!downloading && !completed) {
                Button(
                    onClick = onUpdate,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = UpdateBlue,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("更新", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = {
            if (!downloading && !completed) {
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = UpdateRed,
                        contentColor = Color.White,
                    ),
                ) {
                    Text("取消", fontWeight = FontWeight.SemiBold)
                }
            }
        },
    )
}
