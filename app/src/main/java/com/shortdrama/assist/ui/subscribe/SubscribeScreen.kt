package com.shortdrama.assist.ui.subscribe

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shortdrama.assist.rules.RuleSubscription
import com.shortdrama.assist.ui.kit.Card
import com.shortdrama.assist.ui.kit.Chevron
import com.shortdrama.assist.ui.kit.Divider
import com.shortdrama.assist.ui.kit.EmptyState
import com.shortdrama.assist.ui.kit.Footnote
import com.shortdrama.assist.ui.kit.Gap
import com.shortdrama.assist.ui.kit.IconAction
import com.shortdrama.assist.ui.kit.Notice
import com.shortdrama.assist.ui.kit.Screen
import com.shortdrama.assist.ui.kit.SectionLabel
import com.shortdrama.assist.ui.kit.Toggle
import com.shortdrama.assist.ui.kit.rememberTapFeedback
import com.shortdrama.assist.ui.theme.AppSpace
import com.shortdrama.assist.ui.theme.AppType
import com.shortdrama.assist.ui.theme.LocalPalette

/**
 * 订阅列表。
 *
 * 行本身打开详情，右侧开关单独可点——两个目标都给了明确语义，
 * 不会出现「点开关却进了详情」或者「开关没有名字」。
 */
@Composable
fun SubscribeScreen(
    subscriptions: List<RuleSubscription>,
    checking: Boolean,
    onRefreshAll: () -> Unit,
    onAdd: () -> Unit,
    onToggle: (RuleSubscription, Boolean) -> Unit,
    onOpen: (RuleSubscription) -> Unit,
    footerText: String,
    bottomInset: Dp,
) {
    Screen(
        title = "订阅",
        actions = {
            IconAction(
                icon = Icons.Filled.Refresh,
                label = "刷新全部",
                onClick = onRefreshAll,
                enabled = !checking,
            )
            IconAction(
                icon = Icons.Filled.Add,
                label = "添加订阅",
                onClick = onAdd,
            )
        },
        bottomInset = bottomInset,
    ) {
        if (subscriptions.isEmpty()) {
            Gap(AppSpace.xl)
            Card {
                EmptyState(
                    title = "还没有规则源",
                    message = "添加一个 JSON 地址就能开始；也可以用内置的官方源。",
                    actionLabel = "添加订阅",
                    onAction = onAdd,
                )
            }
                return@Screen
        }

        SectionLabel("规则来源")
        Card {
            subscriptions.forEachIndexed { index, sub ->
                if (index > 0) Divider()
                SubscribeRow(
                    sub = sub,
                    onToggle = { onToggle(sub, it) },
                    onOpen = { onOpen(sub) },
                )
            }
        }
        if (footerText.isNotEmpty()) {
            Footnote(footerText)
        }

        SectionLabel("怎么用")
        Notice(
            text = "规则包是一个 JSON：说明「看到什么文案就做什么动作」。" +
                "它不执行任何远程代码，也拿不到你的剪贴板和账号。",
        )
    }
}

@Composable
private fun SubscribeRow(
    sub: RuleSubscription,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
) {
    val p = LocalPalette.current
    val feedback = rememberTapFeedback()
    val failed = sub.lastError != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpen)
            .heightIn(min = 68.dp)
            .padding(start = AppSpace.l, end = AppSpace.m, top = AppSpace.m, bottom = AppSpace.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = sub.name,
                style = AppType.row,
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(AppSpace.xs))
            Text(
                text = subtitleOf(sub),
                style = AppType.note,
                color = if (failed) p.danger else p.inkMuted,
                maxLines = 2,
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
                .semantics { contentDescription = sub.name }
                .padding(AppSpace.s),
        ) {
            Toggle(checked = sub.enabled)
        }
        Spacer(Modifier.width(AppSpace.xs))
        Chevron(color = p.inkMuted)
    }
}

/** 副标题优先显示错误，其次显示「host · N 条 · 版本」。 */
private fun subtitleOf(sub: RuleSubscription): String {
    val parts = mutableListOf<String>()
    hostOf(sub.url).takeIf { it.isNotEmpty() }?.let { parts.add(it) }
    if (sub.lastError != null) {
        parts.add("更新失败")
        parts.add(sub.lastError)
        return parts.joinToString(" · ")
    }
    if (sub.ruleCount > 0) parts.add("${sub.ruleCount} 条")
    sub.version?.takeIf { it.isNotEmpty() }?.let { parts.add("v$it") }
    return parts.joinToString(" · ")
}

private fun hostOf(url: String): String = try {
    val host = java.net.URI(url).host ?: ""
    if (host.endsWith("jsdelivr.net")) "jsdelivr" else host
} catch (_: Throwable) {
    ""
}
