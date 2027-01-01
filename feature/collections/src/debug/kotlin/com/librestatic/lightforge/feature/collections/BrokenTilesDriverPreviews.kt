package com.librestatic.lightforge.feature.collections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.database.MomentMemberEntity
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.thumbnail.ThumbnailLoader
import com.librestatic.lightforge.core.thumbnail.ThumbnailSource
import java.io.IOException

/** Debug-only: a library whose photos are all damaged. */
internal fun brokenThumbnailLoader() =
    ThumbnailLoader(ThumbnailSource { _, _ -> throw IOException("damaged") }, maxCacheBytes = 1L * 1024 * 1024, threadCount = 1)

/** Debug-only: the tiles of this module when the photo is damaged. None of them may stay blank. */
@Composable
fun BrokenTilesPreview() = LightforgeTheme {
    val loader = remember { brokenThumbnailLoader() }
    val keys = remember { List(4) { MediaKey("external_primary", 900L + it) } }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CollectionTile(CollectionCardSpec("a", "Damaged cover", "4 items", {}, cover = keys[0]), loader, Modifier.weight(1f))
                CollectionTile(CollectionCardSpec("b", "Damaged folder", "4 albums", {}, mosaic = keys), loader, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PersonThumbnail(keys[0], loader, Modifier.size(48.dp))
                PersonThumbnail(keys[0], loader, Modifier.size(64.dp))
                PersonThumbnail(keys[0], loader, Modifier.size(152.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(Modifier.size(120.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    MemoryImage(MomentMemberUi(MomentMemberEntity("m", 0, "external_primary", 900, 1, "MANUAL", 1f), keys[0]), loader, Modifier.fillMaxSize())
                }
                Surface(Modifier.size(120.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    ManualMomentImage(photos(1).first(), 256, { _, _ -> throw IOException("damaged") }, Modifier.fillMaxSize())
                }
            }
            DocumentImage(keys[0], 1, loader, Modifier.height(140.dp).weight(1f, fill = false).size(300.dp, 140.dp))
        }
    }
}
