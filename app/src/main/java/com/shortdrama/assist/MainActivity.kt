package com.shortdrama.assist

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateBottomPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.shortdrama.assist.accessibility.A11yState
import com.shortdrama.assist.accessibility.AutoPlayAccessibilityService
import com.shortdrama.assist.rules.RuleEngine
import com.shortdrama.assist.rules.RulePackage
import com.shortdrama.assist.rules.RuleStore
import com.shortdrama.assist.rules.RuleSubscription
import com.shortdrama.assist.rules.StatsStore
import com.shortdrama.assist.rules.SubscriptionStore
import com.shortdrama.assist.ui.components.AppIcons
import com.shortdrama.assist.ui.home.HomeScreen
import com.shortdrama.assist.ui.home.PermissionRow
import com.shortdrama.assist.ui.home.StatItem
import com.shortdrama.assist.ui.kit.AppTab
import com.shortdrama.assist.ui.kit.BottomNav
import com.shortdrama.assist.ui.settings.DiagState
import com.shortdrama.assist.ui.settings.DiagnosticsScreen
import com.shortdrama.assist.ui.settings.LogScreen
import com.shortdrama.assist.ui.settings.SettingsScreen
import com.shortdrama.assist.ui.subscribe.AddSubscriptionSheet
import com.shortdrama.assist.ui.subscribe.SubscribeScreen
import com.shortdrama.assist.ui.subscribe.SubscriptionDetailScreen
import com.shortdrama.assist.ui.theme.AppTheme
import com.shortdrama.assist.ui.theme.LocalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme {
                RootApp(intent?.getStringExtra(EXTRA_SCREEN))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 悬浮日志是看红果时用的，回到自己界面立刻收掉
        DevLogOverlay.hide()
    }
}

private const val EXTRA_SCREEN = "screen"
private const val TARGET_PKG = "com.phoenix.read"
private const val TARGET_NAME = "红果免费短剧"

private const val ROUTE_HOME = "home"
private const val ROUTE_SOURCES = "sources"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_DIAG = "diag"
private const val ROUTE_LOG = "log"
private const val DETAIL_PREFIX = "detail|"

private fun routeFor(extra: String?): String = when (extra?.lowercase(Locale.US)) {
    "subscribe" -> ROUTE_SOURCES
    "settings" -> ROUTE_SETTINGS
    "a11y" -> ROUTE_DIAG
    "devlog" -> ROUTE_LOG
    else -> ROUTE_HOME
}

private fun tabOf(route: String): AppTab = when {
    route == ROUTE_SOURCES || route.startsWith(DETAIL_PREFIX) -> AppTab.Sources
    route == ROUTE_SETTINGS || route == ROUTE_DIAG || route == ROUTE_LOG -> AppTab.Settings
    else -> AppTab.Home
}

private fun routeOf(tab: AppTab): String = when (tab) {
    AppTab.Home -> ROUTE_HOME
    AppTab.Sources -> ROUTE_SOURCES
    AppTab.Settings -> ROUTE_SETTINGS
}

/**
 * 应用根节点。
 *
 * 导航是一个显式的路由栈（[stack]），而不是一堆互相赋值的枚举：
 * 系统返回 = 出栈，到根部再按一次 = 回首页，首页再按 = 退出。
 * 底栏永远在场，进详情也不收——用户随时知道自己在哪一栏。
 */
@Composable
private fun RootApp(initialExtra: String?) {
    val ctx = LocalContext.current
    var stack by rememberSaveable { mutableStateOf(arrayListOf(routeFor(initialExtra))) }
    val route = stack.last()
    val tab = tabOf(route)

    var tick by remember { mutableIntStateOf(0) }
    var statsTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }

    val a11yConnected = remember(tick) { A11yState.connected }
    val a11yEnabledInSettings = remember(tick) {
        AutoPlayAccessibilityService.isEnabledInSettings(ctx)
    }
    val autoContinueOn = remember(tick) { AppSettings.isAutoContinueEnabled(ctx) }
    val adSkipOn = remember(tick) { AppSettings.isAdSkipEnabled(ctx) }
    val batteryOk = remember(tick) { isIgnoringBattery(ctx) }
    val notificationsOk = remember(tick) {
        NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }
    val targetInstalled = remember(tick) { isInstalled(ctx, TARGET_PKG) }

    var subscriptions by remember { mutableStateOf<List<RuleSubscription>>(emptyList()) }
    var packages by remember { mutableStateOf<Map<String, RulePackage?>>(emptyMap()) }
    var checkingAll by remember { mutableStateOf(false) }
    var checkingOne by remember { mutableStateOf(false) }
    var showAddSheet by remember { mutableStateOf(false) }
    var editingSubId by remember { mutableStateOf<String?>(null) }
    var addUrl by remember { mutableStateOf("") }
    var addError by remember { mutableStateOf<String?>(null) }
    var devLogEnabled by remember { mutableStateOf(DevLog.isEnabled(ctx)) }
    var logCount by remember { mutableLongStateOf(0L) }

    val scope = rememberCoroutineScope()
    val enabledCount = subscriptions.count { it.enabled }
    val running = a11yConnected && (autoContinueOn || adSkipOn)
    val p = LocalPalette.current

    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // 56 = 底栏高度，再留一点呼吸；底栏自己处理 navigationBars 内边距
    val bottomInset = 56.dp + navInset + 8.dp

    val statsRows = remember(tick, statsTick) { StatsStore.rows(ctx) }
    val totalToday = remember(tick, statsTick) { StatsStore.totalToday(ctx) }
    val lastAt = remember(tick, statsTick) { StatsStore.lastAt(ctx) }

    LaunchedEffect(Unit) {
        while (true) {
            logCount = withContext(Dispatchers.IO) { DevLog.rowCount() }
            delay(2000)
        }
    }

    /** 拉一个订阅并落库：成功清空 lastError，失败只写 lastError，不动已有版本信息。 */
    suspend fun refresh(sub: RuleSubscription): RuleSubscription {
        val result = withContext(Dispatchers.IO) { RuleStore.fetch(ctx, sub) }
        val now = System.currentTimeMillis()
        return result.fold(
            onSuccess = { pkg ->
                packages = packages + (sub.id to pkg)
                RuleEngine.invalidate()
                sub.copy(
                    version = pkg.version,
                    ruleCount = pkg.rules.size,
                    minAppVersion = pkg.minAppVersion,
                    signed = pkg.signed,
                    lastCheckedAt = now,
                    lastError = null,
                )
            },
            onFailure = { err ->
                sub.copy(
                    lastCheckedAt = now,
                    lastError = err.message?.take(60) ?: "更新失败",
                )
            },
        )
    }

    fun persist(list: List<RuleSubscription>) {
        subscriptions = list
        RuleEngine.invalidate()
        scope.launch(Dispatchers.IO) { SubscriptionStore.save(ctx, list) }
    }

    fun navigateTo(target: String) {
        stack = arrayListOf(target)
    }

    fun push(target: String) {
        stack = ArrayList(stack).apply { add(target) }
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack = ArrayList(stack.dropLast(1))
        return true
    }

    // 启动：种下默认订阅 → 读本地缓存 → 没缓存的静默拉一次
    LaunchedEffect(Unit) {
        val seeded = withContext(Dispatchers.IO) { SubscriptionStore.ensureSeeded(ctx) }
        subscriptions = seeded
        packages = withContext(Dispatchers.IO) {
            seeded.associate { sub ->
                sub.id to (RuleStore.cached(ctx, sub.id)
                    ?: if (sub.id == RuleStore.OFFICIAL_ID) RuleStore.builtIn(ctx) else null)
            }
        }
        val stale = seeded.filter { it.enabled && it.autoUpdate && packages[it.id] == null }
        if (stale.isNotEmpty()) {
            val updated = stale.map { refresh(it) }
            persist(seeded.map { s -> updated.firstOrNull { it.id == s.id } ?: s })
        }
    }

    BackHandler(
        enabled = showAddSheet || stack.size > 1 || tab != AppTab.Home,
    ) {
        when {
            showAddSheet -> {
                showAddSheet = false
                editingSubId = null
            }
            pop() -> Unit
            else -> navigateTo(ROUTE_HOME)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(p.canvas)) {
        when {
            route == ROUTE_HOME -> HomeScreen(
                running = running,
                headline = when {
                    !targetInstalled -> "未安装红果"
                    running -> "正在续播"
                    !a11yEnabledInSettings -> "未开启无障碍"
                    else -> "已暂停"
                },
                subtitle = when {
                    !targetInstalled -> "装好$TARGET_NAME 后，规则才会开始工作"
                    running -> buildSubtitle(enabledCount, autoContinueOn, adSkipOn)
                    !a11yEnabledInSettings -> "没有无障碍服务，规则一条都不会执行。授予后回到这里即可。"
                    else -> "两个功能都关着，所以现在什么都没做"
                },
                autoContinue = autoContinueOn,
                onAutoContinue = { on ->
                    AppSettings.setAutoContinueEnabled(ctx, on)
                    DevLog.event("app", "自动续播 → $on", tag = "App")
                },
                adSkip = adSkipOn,
                onAdSkip = { on ->
                    AppSettings.setAdSkipEnabled(ctx, on)
                    DevLog.event("app", "广告跳过 → $on", tag = "App")
                },
                permissions = listOf(
                    PermissionRow(
                        title = "无障碍服务",
                        subtitle = when {
                            a11yConnected -> null
                            a11yEnabledInSettings -> "已勾选，等待系统连接"
                            else -> "设置 → 无障碍 → 续播"
                        },
                        value = when {
                            a11yConnected -> "运行中"
                            a11yEnabledInSettings -> "连接中"
                            else -> "未开启"
                        },
                        ok = a11yConnected,
                        onClick = { AutoPlayAccessibilityService.openSettings(ctx) },
                    ),
                    PermissionRow(
                        title = "后台运行",
                        subtitle = null,
                        value = if (batteryOk) "已允许" else "未允许",
                        ok = batteryOk,
                        onClick = { requestIgnoreBattery(ctx) },
                    ),
                    PermissionRow(
                        title = "通知",
                        subtitle = null,
                        value = if (notificationsOk) "已开启" else "未开启",
                        ok = notificationsOk,
                        onClick = { openNotificationSettings(ctx) },
                    ),
                ),
                stats = statsRows.take(4).mapIndexed { index, row ->
                    val label = AppIcons.label(ctx, row.packageName, row.label)
                    StatItem(
                        label = label,
                        packageName = row.packageName,
                        short = label.take(1),
                        count = row.count,
                        fallbackColor = STAT_COLORS[index % STAT_COLORS.size],
                    )
                },
                statsFootnote = buildString {
                    append("今日 $totalToday 次")
                    if (lastAt > 0) {
                        append(" · 上次续播 ${relativeTime(lastAt)}")
                    }
                },
                actionLabel = when {
                    !targetInstalled -> null
                    !a11yEnabledInSettings -> "开启无障碍服务"
                    else -> null
                },
                onAction = { AutoPlayAccessibilityService.openSettings(ctx) },
                bottomInset = bottomInset,
            )

            route == ROUTE_SOURCES -> SubscribeScreen(
                subscriptions = subscriptions,
                checking = checkingAll,
                onRefreshAll = {
                    checkingAll = true
                    scope.launch {
                        var list = subscriptions
                        list = list.map { refresh(it) }
                        persist(list)
                        checkingAll = false
                        statsTick++
                    }
                },
                onAdd = {
                    editingSubId = null
                    addUrl = ""
                    addError = null
                    showAddSheet = true
                },
                onToggle = { sub, on ->
                    persist(subscriptions.map { if (it.id == sub.id) it.copy(enabled = on) else it })
                },
                onOpen = { sub -> push(DETAIL_PREFIX + sub.id) },
                footerText = footerFor(subscriptions, packages),
                bottomInset = bottomInset,
            )

            route == ROUTE_SETTINGS -> SettingsScreen(
                devLogEnabled = devLogEnabled,
                logCount = logCount,
                onDevLogToggle = { on ->
                    DevLog.setEnabled(ctx, on)
                    devLogEnabled = on
                },
                onOpenLog = { push(ROUTE_LOG) },
                onOpenDiagnostics = { push(ROUTE_DIAG) },
                versionName = BuildConfig.VERSION_NAME,
                onResetDefaults = {
                    AppSettings.setAutoContinueEnabled(ctx, true)
                    AppSettings.setAdSkipEnabled(ctx, true)
                    toast(ctx, "已恢复默认设置")
                },
                bottomInset = bottomInset,
            )

            route == ROUTE_DIAG -> DiagnosticsScreen(
                state = DiagState(
                    connected = a11yConnected,
                    enabledInSettings = a11yEnabledInSettings,
                    batteryOk = batteryOk,
                    notificationsOk = notificationsOk,
                    status = A11yState.status,
                    lastAction = A11yState.lastAction,
                    foreground = A11yState.foregroundPackage,
                    nodeCount = A11yState.lastNodeCount,
                    lastText = A11yState.lastText,
                ),
                onBack = { pop() },
                onOpenA11y = { AutoPlayAccessibilityService.openSettings(ctx) },
                onOpenBattery = { requestIgnoreBattery(ctx) },
                onOpenNotifications = { openNotificationSettings(ctx) },
                onScan = {
                    AutoPlayAccessibilityService.instance?.scanOnce { msg ->
                        A11yState.status = msg
                        toast(ctx, msg)
                    } ?: toast(ctx, "服务尚未连接")
                },
                bottomInset = bottomInset,
            )

            route == ROUTE_LOG -> LogScreen(
                enabled = devLogEnabled,
                onToggle = { on ->
                    DevLog.setEnabled(ctx, on)
                    devLogEnabled = on
                },
                onCopy = {
                    scope.launch {
                        val text = withContext(Dispatchers.IO) { DevLog.exportText(ctx) }
                        copyToClipboard(ctx, text)
                        toast(ctx, "运行日志已复制")
                    }
                },
                onShare = {
                    scope.launch {
                        val text = withContext(Dispatchers.IO) { DevLog.exportText(ctx) }
                        DevLog.shareText(ctx, text)
                    }
                },
                onClear = {
                    DevLog.clear()
                    toast(ctx, "运行日志已清空")
                },
                onBack = { pop() },
                bottomInset = bottomInset,
            )

            route.startsWith(DETAIL_PREFIX) -> {
                val id = route.removePrefix(DETAIL_PREFIX)
                val sub = subscriptions.firstOrNull { it.id == id }
                if (sub == null) {
                    LaunchedEffect(id) { pop() }
                } else {
                    SubscriptionDetailScreen(
                        sub = sub,
                        pkg = packages[sub.id],
                        checking = checkingOne,
                        onBack = { pop() },
                        onToggle = { on ->
                            persist(
                                subscriptions.map {
                                    if (it.id == sub.id) it.copy(enabled = on) else it
                                },
                            )
                        },
                        onAutoUpdateChange = { on ->
                            persist(
                                subscriptions.map {
                                    if (it.id == sub.id) it.copy(autoUpdate = on) else it
                                },
                            )
                        },
                        onCheckNow = {
                            checkingOne = true
                            scope.launch {
                                val updated = refresh(sub)
                                persist(
                                    subscriptions.map {
                                        if (it.id == sub.id) updated else it
                                    },
                                )
                                checkingOne = false
                            }
                        },
                        onEdit = {
                            editingSubId = sub.id
                            addUrl = sub.url
                            addError = null
                            showAddSheet = true
                        },
                        onRemove = {
                            RuleStore.clearCache(ctx, sub.id)
                            scope.launch {
                                val list = withContext(Dispatchers.IO) {
                                    SubscriptionStore.remove(ctx, sub.id)
                                }
                                subscriptions = list
                                stack = arrayListOf(ROUTE_SOURCES)
                            }
                        },
                        bottomInset = bottomInset,
                    )
                }
            }
        }

        Box(modifier = Modifier.align(Alignment.BottomCenter)) {
            BottomNav(
                current = tab,
                onSelect = { navigateTo(routeOf(it)) },
            )
        }

        AddSubscriptionSheet(
            visible = showAddSheet,
            isEdit = editingSubId != null,
            url = addUrl,
            onUrlChange = {
                addUrl = it
                addError = null
            },
            error = addError,
            onCancel = {
                showAddSheet = false
                editingSubId = null
            },
            onConfirm = {
                val trimmed = addUrl.trim()
                val editing = editingSubId
                when {
                    !trimmed.startsWith("https://") -> {
                        addError = "地址需要以 https:// 开头"
                    }
                    subscriptions.any { it.url == trimmed && it.id != editing } -> {
                        addError = "这个地址已经添加过了"
                    }
                    editing != null -> {
                        // 改地址：清掉旧缓存，按新地址重新拉；没拉到的先沿用旧规则，不打断使用。
                        val old = subscriptions.firstOrNull { it.id == editing }
                        if (old != null) {
                            val renamed = old.name == hostNameOf(old.url)
                            val updated = old.copy(
                                url = trimmed,
                                name = if (renamed) hostNameOf(trimmed) else old.name,
                                lastError = null,
                            )
                            RuleStore.clearCache(ctx, editing)
                            scope.launch {
                                val list = withContext(Dispatchers.IO) {
                                    SubscriptionStore.upsert(ctx, updated)
                                }
                                val fetched = refresh(updated)
                                persist(list.map { if (it.id == editing) fetched else it })
                                showAddSheet = false
                                editingSubId = null
                            }
                        }
                    }
                    else -> {
                        val sub = RuleSubscription(
                            id = "sub-" + System.currentTimeMillis().toString(36),
                            url = trimmed,
                            name = hostNameOf(trimmed),
                        )
                        scope.launch {
                            val list = withContext(Dispatchers.IO) {
                                SubscriptionStore.upsert(ctx, sub)
                            }
                            val fetched = refresh(sub)
                            persist(list.map { if (it.id == sub.id) fetched else it })
                            showAddSheet = false
                        }
                    }
                }
            },
        )
    }
}

private fun buildSubtitle(enabledCount: Int, autoContinue: Boolean, adSkip: Boolean): String {
    val features = buildList {
        if (autoContinue) add("自动续播")
        if (adSkip) add("广告跳过")
    }.joinToString("、")
    return if (features.isEmpty()) {
        "$enabledCount 个规则源生效"
    } else {
        "$enabledCount 个规则源生效 · $features 已开启"
    }
}

private val STAT_COLORS = listOf(
    androidx.compose.ui.graphics.Color(0xFFE8513C),
    androidx.compose.ui.graphics.Color(0xFF7A5AF8),
    androidx.compose.ui.graphics.Color(0xFF2F7DF6),
    androidx.compose.ui.graphics.Color(0xFF1B7F3B),
)

private fun hostNameOf(url: String): String = try {
    java.net.URI(url).host ?: url
} catch (_: Throwable) {
    url
}

private fun footerFor(subs: List<RuleSubscription>, pkg: Map<String, RulePackage?>): String {
    if (subs.isEmpty()) return ""
    val lastChecked = subs.maxOfOrNull { it.lastCheckedAt } ?: 0L
    val version = pkg.values.filterNotNull().firstOrNull()?.version
    val count = pkg.values.filterNotNull().sumOf { it.rules.size }
    return buildString {
        append("上次检查 ")
        append(if (lastChecked > 0) relativeTime(lastChecked) else "从未")
        if (version != null) {
            append(" · 规则包 v")
            append(version)
            append(" · ")
            append(count)
            append(" 条")
        }
    }
}

private fun relativeTime(at: Long): String {
    val delta = System.currentTimeMillis() - at
    return when {
        delta < 60_000 -> "刚刚"
        delta < 3_600_000 -> "${delta / 60_000} 分钟前"
        delta < 86_400_000 -> "${delta / 3_600_000} 小时前"
        else -> SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(at))
    }
}

private fun isIgnoringBattery(ctx: Context): Boolean {
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return pm.isIgnoringBatteryOptimizations(ctx.packageName)
}

private fun isInstalled(ctx: Context, pkg: String): Boolean = try {
    ctx.packageManager.getPackageInfo(pkg, 0)
    true
} catch (_: Throwable) {
    false
}

private fun requestIgnoreBattery(ctx: Context) = runCatching {
    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        .setData(Uri.parse("package:${ctx.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    ctx.startActivity(intent)
}.onFailure { toast(ctx, "请在系统设置里手动允许后台运行") }

private fun openNotificationSettings(ctx: Context) = runCatching {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    ctx.startActivity(intent)
}.onFailure {
    runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private fun copyToClipboard(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    cm.setPrimaryClip(android.content.ClipData.newPlainText("shortdrama-diagnostics", text))
}

private fun toast(ctx: Context, text: String) {
    Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()
}
