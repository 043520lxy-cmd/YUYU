package com.fengkao.timetable.ui.water

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fengkao.timetable.ui.theme.BrandGreen
import com.fengkao.timetable.ui.theme.BrandGreenSoft
import com.fengkao.timetable.ui.theme.InkDark
import com.fengkao.timetable.ui.theme.InkMid
import com.fengkao.timetable.ui.theme.IsDark
import com.kyant.shapes.RoundedCornerStyle
import com.kyant.shapes.RoundedRectangle

/**
 * 校园服务入口统一色板（亮/暗双模式成对定义，禁止在业务页临时拼色或写 alpha）。
 */
enum class ServiceTone(
    private val lightContainer: Color,
    private val lightGlyph: Color,
    private val darkContainer: Color,
    private val darkGlyph: Color,
) {
    Blue(
        lightContainer = Color(0xFFDCEBFC),
        lightGlyph = Color(0xFF174B8E),
        darkContainer = Color(0xFF1A3354),
        darkGlyph = Color(0xFF8AB8FF),
    ),
    Coral(
        lightContainer = Color(0xFFFBE2D8),
        lightGlyph = Color(0xFFC04E2E),
        darkContainer = Color(0xFF42271F),
        darkGlyph = Color(0xFFF5A98E),
    ),
    Green(
        lightContainer = Color(0xFFD8F2E4),
        lightGlyph = Color(0xFF1F7A4D),
        darkContainer = Color(0xFF1A3C2C),
        darkGlyph = Color(0xFF7AD6A7),
    ),
    Amber(
        lightContainer = Color(0xFFFCE9C8),
        lightGlyph = Color(0xFFB86B14),
        darkContainer = Color(0xFF423118),
        darkGlyph = Color(0xFFF5C16C),
    ),
    Purple(
        lightContainer = Color(0xFFE8DDFB),
        lightGlyph = Color(0xFF6B42C6),
        darkContainer = Color(0xFF33264F),
        darkGlyph = Color(0xFFC1A6FF),
    ),
    Indigo(
        lightContainer = Color(0xFFE0E5FC),
        lightGlyph = Color(0xFF3F51B5),
        darkContainer = Color(0xFF262D52),
        darkGlyph = Color(0xFF9EABFF),
    );

    val container: Color get() = if (IsDark) darkContainer else lightContainer
    val glyph: Color get() = if (IsDark) darkGlyph else lightGlyph
}

/** 中性灰容器/图标色（专供 2×4 网格右下角「全部」入口使用，在 #F7F7F9 / #08080B 画布上清晰可辨）。 */
private val ServiceNeutralContainer: Color get() = if (IsDark) Color(0xFF24272F) else Color(0xFFE4E7EE)
private val ServiceNeutralGlyph: Color get() = if (IsDark) Color(0xFFD0D4DF) else Color(0xFF4A505E)

/**
 * 服务图标纯色连续圆角徽章。
 * 严禁添加边框、阴影或渐变；图标固定使用 Icons.Rounded.*。
 */
@Composable
fun ServiceIconBadge(
    icon: ImageVector,
    tone: ServiceTone,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    corner: Dp = 16.dp,
    iconSize: Dp = 28.dp,
    contentDescription: String? = null,
) {
    ServiceIconBadgeRaw(
        icon = icon,
        containerColor = tone.container,
        glyphColor = tone.glyph,
        modifier = modifier,
        size = size,
        corner = corner,
        iconSize = iconSize,
        contentDescription = contentDescription,
    )
}

@Composable
private fun ServiceIconBadgeRaw(
    icon: ImageVector,
    containerColor: Color,
    glyphColor: Color,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    corner: Dp = 16.dp,
    iconSize: Dp = 28.dp,
    contentDescription: String? = null,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedRectangle(corner, RoundedCornerStyle.Continuous))
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(iconSize),
            tint = glyphColor,
        )
    }
}

/**
 * 服务入口标准磁贴：56dp 连续圆角纯色底（16dp）+ 28dp Icons.Rounded.* + 8dp 间距 + 13sp 居中标签。
 */
@Composable
fun ServiceIconTile(
    icon: ImageVector,
    tone: ServiceTone,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
) {
    ServiceIconTileRaw(
        icon = icon,
        containerColor = tone.container,
        glyphColor = tone.glyph,
        label = label,
        onClick = onClick,
        modifier = modifier,
        muted = muted,
    )
}

/** 2×4 快捷网格右下角固定的「全部」入口磁贴（中性灰底）。 */
@Composable
fun ServiceAllTile(
    icon: ImageVector,
    label: String = "全部",
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ServiceIconTileRaw(
        icon = icon,
        containerColor = ServiceNeutralContainer,
        glyphColor = ServiceNeutralGlyph,
        label = label,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun ServiceIconTileRaw(
    icon: ImageVector,
    containerColor: Color,
    glyphColor: Color,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
) {
    Column(
        modifier = modifier
            .clip(RoundedRectangle(14.dp, RoundedCornerStyle.Continuous))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ServiceIconBadgeRaw(
            icon = icon,
            containerColor = containerColor,
            glyphColor = glyphColor,
            contentDescription = label,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = label,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            color = if (muted) InkMid else InkDark,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 瀑布流服务小组件卡片统一外框：20dp 连续圆角 + 柔和 tone.container 底色 + 顶部标题 + 内容区 + 底部角标。
 */
@Composable
fun ServiceWidgetCardFrame(
    tone: ServiceTone,
    title: String,
    footerIcon: ImageVector,
    footerLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedRectangle(20.dp, RoundedCornerStyle.Continuous))
            .background(tone.container)
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = title,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = InkDark,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        content()
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = footerIcon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = tone.glyph,
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = footerLabel,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = tone.glyph,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Service identity is local to these pages; shared chrome keeps the Yuyu brand. */
internal enum class ServiceKind {
    Drinking, Shower;

    val tone: ServiceTone get() = when (this) {
        Drinking -> ServiceTone.Blue
        Shower -> ServiceTone.Coral
    }
    val action: Color get() = when (this) {
        Drinking -> BrandGreen
        Shower -> Color(0xFF9B4D2F)
    }
    val ink: Color get() = if (!IsDark) action else when (this) {
        Drinking -> Color(0xFFA8CFFF)
        Shower -> Color(0xFFF2B69B)
    }
    val soft: Color get() = when (this) {
        Drinking -> BrandGreenSoft
        Shower -> if (IsDark) Color(0xFF38261F) else Color(0xFFF7ECE6)
    }
}
