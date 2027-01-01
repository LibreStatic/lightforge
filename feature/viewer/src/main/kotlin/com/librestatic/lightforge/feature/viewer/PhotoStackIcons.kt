package com.librestatic.lightforge.feature.viewer

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Glyphs for the actions of a photo stack that Material Icons does not have. */
internal object PhotoStackIcons {
    /** The photo that stands for the stack: two sheets with a star on the front one. */
    val Main: ImageVector by lazy { glyph("PhotoStackMain", BackSheet, FrontSheet, Star) }

    /** The end of a stack: two sheets crossed out. */
    val Ungroup: ImageVector by lazy { glyph("PhotoStackUngroup", BackSheet, FrontSheet, Slash) }

    private const val BackSheet = "M3,7v12c0,1.1 0.9,2 2,2h12v-2H5V7H3z"
    private const val FrontSheet =
        "M19,3H9C7.9,3 7,3.9 7,5v10c0,1.1 0.9,2 2,2h10c1.1,0 2,-0.9 2,-2V5C21,3.9 20.1,3 19,3zM19,15H9V5h10V15z"
    private const val Star =
        "M14,6.2l1.1,2.5l2.7,0.25l-2.05,1.8l0.6,2.65l-2.35,-1.4l-2.35,1.4l0.6,-2.65l-2.05,-1.8l2.7,-0.25z"
    private const val Slash = "M2.8,1.4L22.6,21.2L21.2,22.6L1.4,2.8z"

    private fun glyph(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { path ->
                addPath(addPathNodes(path), pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.Black))
            }
        }.build()
}
