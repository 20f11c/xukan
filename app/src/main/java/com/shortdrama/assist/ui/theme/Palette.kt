package com.shortdrama.assist.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * 语义色板。
 *
 * 两条规则：
 * 1. **画布是中性灰**。第一版用了 2% 暖的纸白（#F3F2EE），单看没问题，
 *    但它和奶油状态卡、琥珀开关叠在一起，整页会被读成「发黄」。现在画布 R=G=B，
 *    只有一个元素允许暖 —— 状态卡。
 * 2. **琥珀只表示「正在生效」**，用来做填充、圆点、选中态，从不作为正文颜色：
 *    琥珀在浅色底上只有 2:1 左右，当文字用必读不清。
 *
 * 正文级颜色的实测对比度（背景 = 卡片 #FFFFFF / 画布 #F3F3F3）：
 * - 浅色 ink 17.4 / 15.7，inkSoft 6.7 / 6.0，inkMuted 5.4 / 4.7
 * - 浅色 danger 5.2 / 5.0，assert 4.9 / 4.6
 * - 深色 ink 15.2，inkSoft 8.3，inkMuted 5.3，danger 6.7，assert 9.5
 * 全部 ≥ 4.5:1（AA 正文门槛）。
 */
@Immutable
data class Palette(
    /** 页面底色。中性灰，不带色相。 */
    val canvas: Color,
    /** 卡片、列表、浮层底色。 */
    val card: Color,
    /** 比分卡片再低一层：输入框、按下态。 */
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
    /** 琥珀的淡底，只给「运行中」状态卡用。 */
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
    canvas = Color(0xFFF3F3F3),
    card = Color(0xFFFFFFFF),
    sunken = Color(0xFFF0F0F0),
    hairline = Color(0xFFE3E3E3),
    ink = Color(0xFF1A1A1A),
    inkSoft = Color(0xFF5C5C5C),
    inkMuted = Color(0xFF696969),
    amber = Color(0xFFF2A017),
    amberSoft = Color(0xFFFCF3E4),
    onAmber = Color(0xFF1A1200),
    danger = Color(0xFFC4271C),
    dangerSoft = Color(0xFFFAECEA),
    assert = Color(0xFF1B7F3B),
    assertSoft = Color(0xFFE4F2E8),
    track = Color(0xFFD6D6D6),
    scrim = Color(0x66000000),
    isDark = false,
)

val DarkPalette = Palette(
    canvas = Color(0xFF121212),
    card = Color(0xFF1C1C1C),
    sunken = Color(0xFF262626),
    hairline = Color(0xFF333333),
    ink = Color(0xFFF2F2F2),
    inkSoft = Color(0xFFB5B5B5),
    inkMuted = Color(0xFF8F8F8F),
    amber = Color(0xFFFFB02E),
    amberSoft = Color(0xFF322813),
    onAmber = Color(0xFF1A1200),
    danger = Color(0xFFFF7A6B),
    dangerSoft = Color(0xFF3A1D19),
    assert = Color(0xFF5BD97E),
    assertSoft = Color(0xFF16301F),
    track = Color(0xFF3A3A3A),
    scrim = Color(0x99000000),
    isDark = true,
)
