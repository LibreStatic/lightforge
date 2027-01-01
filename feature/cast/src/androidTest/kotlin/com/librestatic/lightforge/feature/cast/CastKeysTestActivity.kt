package com.librestatic.lightforge.feature.cast

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/** Wires its window like the app does and can open the real cast sheet. */
class CastKeysTestActivity : ComponentActivity() {
    private var sheet by mutableStateOf<CastUiState?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch { window.followCastVolumeKeys(this@CastKeysTestActivity) }
        setContent {
            sheet?.let { CastSheet(it, {}, {}, {}, {}, {}, CastControls({}, {}, {}, {}, {}, {}), null) }
        }
    }

    fun showSheet(state: CastUiState) { sheet = state }
}
