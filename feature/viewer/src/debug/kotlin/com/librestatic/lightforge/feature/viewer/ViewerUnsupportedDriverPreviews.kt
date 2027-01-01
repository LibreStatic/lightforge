package com.librestatic.lightforge.feature.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme

// Debug-only entry point for the unsupported-file state, built from the real component on the black viewer stage.

@Preview
@Composable
fun ViewerUnsupportedPreview() = LightforgeTheme {
    Box(Modifier.fillMaxSize().background(Color.Black)) { ViewerUnsupportedMedia() }
}
