package com.librestatic.lightforge.feature.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme

@Preview
@Composable
fun RepairVideoPreview() = LightforgeTheme {
    Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLowest) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { RepairPrompt(false) {} }
    }
}

@Preview
@Composable
fun RepairStatusPreview() = LightforgeTheme {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        RepairStatus(saving = false, saved = false, error = null) {}
    }
}
