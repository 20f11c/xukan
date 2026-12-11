package com.xukan.app.ui.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xukan.app.ui.kit.Card
import com.xukan.app.ui.kit.ConfirmDialog
import com.xukan.app.ui.kit.Divider
import com.xukan.app.ui.kit.Footnote
import com.xukan.app.ui.kit.ListRow
import com.xukan.app.ui.kit.Screen
import com.xukan.app.ui.kit.SectionLabel
import com.xukan.app.ui.kit.SwitchRow
import com.xukan.app.ui.kit.Tone
import com.xukan.app.ui.kit.rememberTapFeedback
import com.xukan.app.ui.theme.AppSpace

/**
 * 设置页只放"偏好"与"诊断入口"。
 *
 * 权限与运行状态一律在首页（单一真相源）；规则更新策略在每个订阅的详情页。
 * 这里出现这三类内容都是重复。
 *
 * 没有「外观」分组：深浅色跟随系统。上一版给了三段控件，
 * 结果选了深色时状态栏图标还是黑的——系统栏外观不归 App 管。
 */
@Composable
fun SettingsScreen(
    devLogEnabled: Boolean,
    logCount: Long,
    onDevLogToggle: (Boolean) -> Unit,
    onOpenLog: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onCheckUpdate: () -> Unit,
    checkingUpdate: Boolean,
    versionName: String,
    adaptedApps: List<String>,
    developer: String,
    repository: String,
    onOpenDeveloper: () -> Unit,
    onOpenRepository: () -> Unit,
    onResetDefaults: () -> Unit,
    bottomInset: Dp,
) {
    val feedback = rememberTapFeedback()
    var confirmReset by remember { mutableStateOf(false) }

    Screen(title = "设置", bottomInset = bottomInset) {
        SectionLabel("诊断")
        Card {
            ListRow(
                title = "无障碍与运行状态",
                subtitle = "连接、检测结果、节点数",
                onClick = onOpenDiagnostics,
            )
            Divider()
            ListRow(
                title = "运行日志",
                value = if (logCount > 0) "$logCount 条" else null,
                onClick = onOpenLog,
            )
            Divider()
            SwitchRow(
                title = "记录运行日志",
                subtitle = "写入本机 SQLite，重启不丢",
                checked = devLogEnabled,
                onCheckedChange = onDevLogToggle,
            )
        }

        SectionLabel("关于")
        Card {
            ListRow(title = "版本", value = versionName, showChevron = false)
            Divider()
            ListRow(
                title = "检查更新",
                value = if (checkingUpdate) "检查中…" else null,
                onClick = onCheckUpdate,
            )
            Divider()
            ListRow(
                title = "已适配应用",
                subtitle = if (adaptedApps.isEmpty()) {
                    "由规则包决定，可在订阅页添加更多"
                } else {
                    adaptedApps.joinToString("、")
                },
                value = if (adaptedApps.isEmpty()) null else "${adaptedApps.size} 个",
                showChevron = false,
            )
            Divider()
            ListRow(
                title = "开发者",
                value = developer,
                onClick = onOpenDeveloper,
            )
            Divider()
            ListRow(
                title = "项目地址",
                subtitle = "github.com/20f11c/xukan",
                onClick = onOpenRepository,
            )
            Divider()
            ListRow(
                title = "恢复默认设置",
                subtitle = "自动续播与广告跳过回到开启状态",
                titleTone = Tone.Danger,
                showChevron = false,
                onClick = {
                    feedback.strong()
                    confirmReset = true
                },
            )
        }
        Footnote("权限与运行状态见首页 · 规则更新见订阅详情")
    }

    ConfirmDialog(
        visible = confirmReset,
        title = "恢复默认设置？",
        message = "自动续播与广告跳过会回到开启状态，其他设置不受影响。",
        confirmLabel = "恢复",
        destructive = true,
        onConfirm = {
            confirmReset = false
            onResetDefaults()
        },
        onDismiss = { confirmReset = false },
    )
}
