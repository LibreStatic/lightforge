package com.librestatic.lightforge.feature.settings

import androidx.compose.runtime.*
import com.librestatic.lightforge.core.designsystem.LightforgeTheme

@Composable
fun WhatsNewPreview() {
    var visible by remember { mutableStateOf(true) }
    LightforgeTheme {
        if (visible) WhatsNewDialog { visible = false }
    }
}
