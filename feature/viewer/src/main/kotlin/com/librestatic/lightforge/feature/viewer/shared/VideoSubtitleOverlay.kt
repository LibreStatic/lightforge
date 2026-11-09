package com.librestatic.lightforge.feature.viewer.shared

import android.content.Context
import android.graphics.Typeface
import android.view.accessibility.CaptioningManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.text.Cue
import com.librestatic.lightforge.core.designsystem.GalleryOverlayTokens

/**
 * How subtitles are drawn. Subtitles are the one overlay that follows the system caption style
 * (Settings > Accessibility > Captions) instead of the app's colour roles, so people who need a
 * particular size or contrast get exactly that; the defaults match the viewer's other overlays.
 */
data class SubtitleStyle(
    val foreground: Color = GalleryOverlayTokens.Content,
    val background: Color = GalleryOverlayTokens.StrongSurface,
    val edgeColor: Color = Color.Black,
    val edge: SubtitleEdge = SubtitleEdge.None,
    val fontScale: Float = 1f,
    val typeface: Typeface? = null,
)

enum class SubtitleEdge { None, Outline, DropShadow }

/** Reads the user's caption style, or the defaults when the platform has none. */
internal fun captionStyleOf(context: Context): SubtitleStyle {
    val manager = context.getSystemService(Context.CAPTIONING_SERVICE) as? CaptioningManager ?: return SubtitleStyle()
    val user = manager.userStyle
    val defaults = SubtitleStyle()
    return SubtitleStyle(
        foreground = if (user.hasForegroundColor()) Color(user.foregroundColor) else defaults.foreground,
        background = if (user.hasBackgroundColor()) Color(user.backgroundColor) else defaults.background,
        edgeColor = if (user.hasEdgeColor()) Color(user.edgeColor) else defaults.edgeColor,
        edge = when {
            !user.hasEdgeType() -> defaults.edge
            user.edgeType == CaptioningManager.CaptionStyle.EDGE_TYPE_OUTLINE -> SubtitleEdge.Outline
            user.edgeType == CaptioningManager.CaptionStyle.EDGE_TYPE_DROP_SHADOW -> SubtitleEdge.DropShadow
            else -> SubtitleEdge.None
        },
        fontScale = manager.fontScale.coerceIn(0.5f, 3f),
        typeface = user.typeface,
    )
}

/** Plain text of the text cues in [cues]; picture cues (DVD, PGS) are not drawn. */
internal fun subtitleLines(cues: List<Cue>): List<String> =
    cues.mapNotNull { it.text?.toString()?.trim()?.takeIf(String::isNotEmpty) }

/** Draws [cues] as centred lines at the bottom of its parent. */
@Composable
fun VideoSubtitleOverlay(
    cues: List<Cue>,
    modifier: Modifier = Modifier,
    style: SubtitleStyle = captionStyleOf(LocalContext.current),
) {
    val lines = remember(cues) { subtitleLines(cues) }
    if (lines.isEmpty()) return
    val family = remember(style.typeface) { style.typeface?.let(::FontFamily) }
    val shadow = when (style.edge) {
        SubtitleEdge.None -> null
        SubtitleEdge.Outline -> Shadow(style.edgeColor, Offset.Zero, 6f)
        SubtitleEdge.DropShadow -> Shadow(style.edgeColor, Offset(3f, 3f), 4f)
    }
    Column(modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.forEach { line ->
            Text(
                text = line,
                color = style.foreground,
                textAlign = TextAlign.Center,
                style = TextStyle(fontSize = (18 * style.fontScale).sp, fontFamily = family, shadow = shadow),
                modifier = Modifier
                    .align(androidx.compose.ui.Alignment.CenterHorizontally)
                    .background(style.background)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}
