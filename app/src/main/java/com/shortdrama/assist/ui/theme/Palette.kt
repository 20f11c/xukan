package com.shortdrama.assist.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * 语义色板。
 *
 * 一条规则：**琥珀只表示「正在生效」**，主要用在填充、圆点、选中态，
 * 从不作为正文颜色 —— 琥珀在浅色底上只有 2:1 左右，当文字用必读不清。
 * 需要文字表达状态时，用 ink（近黑）+ 语义色圆点或色块，颜色不是唯一载体。
 *
 * 所有正文级颜色都实测过对比度（背景 = 卡片 #FFFFFF / 画布 #F3F2EE）：
 * - 浅色 ink 17.9 / 16.0，inkSoft 6.9 / 6.1，inkMuted 5.4 / 4.8
 * - 浅色 danger 5.8 / 5.1，assert 5.1 / 4.5
 * - 深色 ink 16.0，inkSoft 8.4，inkMuted 5.2，danger 6.9，assert 9.8
 * 全部 ≥ 4.5:1（AA，正文门槛）。
 */
@Immutable
data class Palette(
    /** 页面底色。 */
    val canvas: Color,
    /** 卡片、列表、浮层底色。 */
    val card: Color,
    /** 比分卡片再低一层：分段控件轨道、输入框、按下态。 */
    val sunken: Color,
    /** 分隔线 / 描边。只做分组，不承载信息。 */
    val hairline: Color,
    /** 主文字。 */
    val ink: Color,
    /** 次级文字：副标题、说明。 */
    val inkSoft: Color,
    /** 三级文字：时间戳、脚注、占位符。仍满足 4.5:1，不靠「变浅」制造层级。 */
    val inkMuted: Color,
    /** 品牌琥珀：生效中的信号色。 */
    val amber: Color,
    /** 琥珀的淡底，用于状态卡与胶囊。 */
    val amberSoft: Color,
    /** 压在琥珀上的墨色。 */
    val onAmber: Color,
    /** 错误 / 未开启 / 危险操作。 */
    val danger: Color,
    val dangerSoft: Color,
    /** 已满足 / 运行正常。 */
    val assert: Color,
    val assertSoft: Color,
    /** 关闭态开关轨道。 */
    val track: Color,
    /** 弹层遮罩。 */
    val scrim: Color,
    val isDark: Boolean,
)

val LightPalette = Palette(
    canvas = Color(0xFFF3F2EE),
    card = Color(0xFFFFFFFF),
    sunken = Color(0xFFF7F5F0),
    hairline = Color(0xFFE4E1D9),
    ink = Color(0xFF191712),
    inkSoft = Color(0xFF5E5A50),
    inkMuted = Color(0xFF6E6A60),
    amber = Color(0xFFF2A017),
    amberSoft = Color(0xFFFBEFD8),
    onAmber = Color(0xFF1A1200),
    danger = Color(0xFFC4271C),
    dangerSoft = Color(0xFFFBEAE7),
    assert = Color(0xFF1B7F3B),
    assertSoft = Color(0xFFE4F2E8),
    track = Color(0xFFD8D4C9),
    scrim = Color(0x66000000),
    isDark = false,
)

val DarkPalette = Palette(
    canvas = Color(0xFF100F0C),
    card = Color(0xFF1B1915),
    sunken = Color(0xFF23211A),
    hairline = Color(0xFF322F27),
    ink = Color(0xFFF7F4EC),
    inkSoft = Color(0xFFB9B3A5),
    inkMuted = Color(0xFF928C7C),
    amber = Color(0xFFFFB02E),
    amberSoft = Color(0xFF33270F),
    onAmber = Color(0xFF1A1200),
    danger = Color(0xFFFF7A6B),
    dangerSoft = Color(0xFF3A1D19),
    assert = Color(0xFF5BD97E),
    assertSoft = Color(0xFF16301F),
    track = Color(0xFF3A362C),
    scrim = Color(0x99000000),
    isDark = true,
)
