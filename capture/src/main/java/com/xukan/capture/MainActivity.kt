package com.xukan.capture

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * 采集器界面。
 *
 * 只放三件事：开无障碍、开关采集、看落盘情况。
 * 界面上要明确写清「为什么需要无障碍」——这是用户最需要理解的一点。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CaptureApp() }
    }
}

@Composable
private fun CaptureApp() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var connected by remember { mutableStateOf(CaptureService.instance != null) }
    var enabled by remember { mutableStateOf(CaptureService.enabled) }
    var count by remember { mutableIntStateOf(CaptureService.count) }
    var lines by remember { mutableIntStateOf(0) }
    var bytes by remember { mutableLongStateOf(0L) }
    var lastPkg by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (true) {
            connected = CaptureService.instance != null
            count = CaptureService.count
            lastPkg = CaptureService.lastPackage
            val (l, b) = Capture.stats(ctx)
            lines = l
            bytes = b
            delay(1000)
        }
    }

    MaterialTheme(colorScheme = lightColorScheme()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFFF2F2F7))
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
        ) {
            Text("无障碍采集", fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "抓取目标应用的界面节点树，写成 JSONL 供离线分析。只读不操作。",
                fontSize = 13.sp,
                color = Color(0xFF6A6A70),
            )

            Spacer(Modifier.height(20.dp))

            // —— 状态 ——
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .background(
                                if (connected) Color(0xFF1E7B34) else Color(0xFFD1D1D6),
                                RoundedCornerShape(50),
                            ),
                    )
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(
                            if (connected) "服务已连接" else "服务未连接",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            if (connected) "正在监听界面变化" else "需要在系统无障碍里开启本应用",
                            fontSize = 13.sp,
                            color = Color(0xFF6A6A70),
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // —— 采集开关 ——
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("采集开关", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "关闭后服务保持连接，只是不写文件",
                            fontSize = 12.sp,
                            color = Color(0xFF6A6A70),
                        )
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = {
                            enabled = it
                            CaptureService.enabled = it
                        },
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // —— 统计 ——
            Card {
                StatRow("本次已抓", "$count 次")
                StatRow("今日文件", "$lines 条快照 · ${formatBytes(bytes)}")
                if (lastPkg.isNotEmpty()) StatRow("最近应用", lastPkg)
            }

            Spacer(Modifier.height(20.dp))

            // —— 说明：为什么需要无障碍 ——
            Card {
                Text("为什么需要无障碍权限", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "要在别的应用里读界面，Android 只提供无障碍这一条正规通道，" +
                        "普通应用无法读取其它应用的界面内容。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = Color(0xFF3C3C43),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "本应用只申请了「读取界面内容」，没有申请执行手势或截图：" +
                        "它不会点击、滑动，也不会截屏。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = Color(0xFF3C3C43),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "关于广告节点：广告 SDK 会把浮层标记成「对无障碍不重要」。" +
                        "本应用的服务配置带了 flagIncludeNotImportantViews，" +
                        "否则那些视图在节点树里根本不存在 —— 采集会系统性漏掉广告。",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = Color(0xFF3C3C43),
                )
            }

            Spacer(Modifier.height(16.dp))

            // —— 文件位置 ——
            Card {
                Text("数据位置", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "/sdcard/Download/DSH-Go/capture/",
                    fontSize = 12.sp,
                    color = Color(0xFF0056B3),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "按天分文件（nodes-YYYY-MM-DD.jsonl），一行一个快照。写到公共目录，ADB / 文件管理器 / 本机 shell 都能直接读。",
                    fontSize = 12.sp,
                    color = Color(0xFF6A6A70),
                )
            }

            Spacer(Modifier.height(24.dp))

            if (!connected) {
                Button(
                    onClick = {
                        ctx.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("去开启无障碍服务", fontSize = 16.sp) }
                Spacer(Modifier.height(12.dp))
            }

            OutlinedButton(
                onClick = {
                    Capture.clear(ctx)
                    count = 0
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFD70015)),
            ) { Text("清空今日数据", fontSize = 15.sp) }

            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun Card(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White, RoundedCornerShape(14.dp))
            .padding(16.dp),
        content = content,
    )
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, fontSize = 14.sp, color = Color(0xFF6A6A70))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

private fun formatBytes(b: Long): String = when {
    b <= 0 -> "0 KB"
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "${b / 1024} KB"
    else -> String.format("%.1f MB", b / 1024.0 / 1024.0)
}
