package com.shortdrama.assist.ui.subscribe

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shortdrama.assist.rules.RulePackage
import com.shortdrama.assist.rules.RuleSubscription
import com.shortdrama.assist.ui.kit.Card
import com.shortdrama.assist.ui.kit.ConfirmDialog
import com.shortdrama.assist.ui.kit.Divider
import com.shortdrama.assist.ui.kit.Footnote
import com.shortdrama.assist.ui.kit.ListRow
import com.shortdrama.assist.ui.kit.Notice
import com.shortdrama.assist.ui.kit.Pill
import com.shortdrama.assist.ui.kit.Screen
import com.shortdrama.assist.ui.kit.SectionLabel
import com.shortdrama.assist.ui.kit.SwitchRow
import com.shortdrama.assist.ui.kit.Toggle
import com.shortdrama.assist.ui.kit.Tone
import com.shortdrama.assist.ui.kit.rememberTapFeedback
import com.shortdrama.assist.ui.theme.AppSpace
import com.shortdrama.assist.ui.theme.AppType
import com.shortdrama.assist.ui.theme.LocalPalette

/**
 * 订阅详情。
 *
 * 危险动作（移除订阅）单独占一行、用危险色、并且走确认弹层——
 * 上一版它是一行黑字、点了立刻删缓存，没有任何挽回余地。
 */
@Composable
fun SubscriptionDetailScreen(
    sub: RuleSubscription,
    pkg: RulePackage?,
    checking: Boolean,
    onBack: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onAutoUpdateChange: (Boolean) -> Unit,
    onCheckNow: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    bottomInset: Dp,
) {
    val p = LocalPalette.current
    val feedback = rememberTapFeedback()
    var confirmRemove by remember { mutableStateOf(false) }
    val official = sub.url.contains("20f11c/ShortDramaContPlay")

    Screen(title = "订阅详情", onBack = onBack, bottomInset = bottomInset) {
        Spacer(Modifier.height(AppSpace.xs))
        Card {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(AppSpace.l),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = sub.name,
                            style = AppType.title,
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(AppSpace.s))
                        Pill(text = if (official) "官方源" else "第三方源")
                    }
                    Spacer(Modifier.height(AppSpace.xs))
                    Text(
                        text = prettyUrl(sub.url),
                        style = AppType.caption,
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(AppSpace.s))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .toggleable(
                            value = sub.enabled,
                            role = Role.Switch,
                            onValueChange = {
                                feedback.tap()
                                onToggle(it)
                            },
                        )
                        .padding(AppSpace.s),
                ) {
                    Toggle(checked = sub.enabled)
                }
            }
        }

        SectionLabel("规则包")
        Card {
            ListRow(
                title = "版本",
                value = buildString {
                    append(pkg?.version ?: sub.version ?: "—")
                    val count = pkg?.rules?.size ?: sub.ruleCount
                    if (count > 0) append(" · $count 条")
                },
                showChevron = false,
            )
            Divider()
            ListRow(
                title = "最低 App 版本",
                value = pkg?.minAppVersion ?: sub.minAppVersion ?: "不限",
                showChevron = false,
            )
            if (pkg?.signed == true || sub.signed) {
                Divider()
                ListRow(
                    title = "来源签名",
                    value = "官方签名",
                    valueTone = Tone.Assert,
                    showChevron = false,
                )
            }
            Divider()
            ListRow(
                title = "包名匹配",
                value = pkg?.packageName ?: "—",
                showChevron = false,
            )
        }

        if (pkg != null && pkg.warnings.isNotEmpty()) {
            Spacer(Modifier.height(AppSpace.m))
            Notice(
                text = pkg.warnings.joinToString("\n") { "· $it" },
                tone = Tone.Danger,
            )
        }
        if (sub.lastError != null) {
            Spacer(Modifier.height(AppSpace.m))
            Notice(text = "上次更新失败：${sub.lastError}", tone = Tone.Danger)
        }

        SectionLabel("更新与操作")
        Card {
            SwitchRow(
                title = "自动检查更新",
                subtitle = "启动与手动刷新时顺带拉取",
                checked = sub.autoUpdate,
                onCheckedChange = onAutoUpdateChange,
            )
            Divider()
            ListRow(
                title = "立即检查更新",
                value = if (checking) "检查中…" else null,
                onClick = onCheckNow,
            )
            Divider()
            ListRow(
                title = "编辑订阅地址",
                subtitle = "规则文件改名后在这里改 URL",
                onClick = onEdit,
            )
            Divider()
            ListRow(
                title = "移除订阅",
                subtitle = "移除后规则立即失效，统计会保留",
                titleTone = Tone.Danger,
                showChevron = false,
                onClick = {
                    feedback.strong()
                    confirmRemove = true
                },
            )
        }
        Footnote("第三方源无需签名；规则只做声明式判据，不执行远程代码。")
    }

    ConfirmDialog(
        visible = confirmRemove,
        title = "移除「${sub.name}」？",
        message = "移除后这个源的规则立即失效，已续播的统计不会被删除。",
        confirmLabel = "移除",
        destructive = true,
        onConfirm = {
            confirmRemove = false
            onRemove()
        },
        onDismiss = { confirmRemove = false },
    )
}

/** 长 URL 压成「仓库 › 路径」的形式，详情页不用横向滚动。 */
private fun prettyUrl(url: String): String = url
    .removePrefix("https://")
    .removePrefix("http://")
    .replace("cdn.jsdelivr.net/gh/", "")
    .replace("raw.githubusercontent.com/", "")
