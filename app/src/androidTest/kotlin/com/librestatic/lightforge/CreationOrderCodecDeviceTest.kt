package com.librestatic.lightforge

import android.net.Uri
import com.librestatic.lightforge.core.editing.video.MemoryVideoRequest
import com.librestatic.lightforge.core.editing.video.MemoryVideoSource
import com.librestatic.lightforge.feature.collage.CreationCollageCrop
import com.librestatic.lightforge.feature.collage.CreationCollageLayout
import com.librestatic.lightforge.feature.collage.CreationCollageOrder
import com.librestatic.lightforge.feature.collage.CreationCollageSource
import com.librestatic.lightforge.feature.collage.CreationCollageTemplate
import com.librestatic.lightforge.feature.collage.CreationGifOrder
import com.librestatic.lightforge.feature.collage.CreationGifRequest
import com.librestatic.lightforge.feature.collage.CreationGifSource
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class CreationOrderCodecDeviceTest {
    private fun uri(id: Int) = Uri.parse("content://media/external_primary/images/media/$id")

    @Test
    fun gifComesBackWithItsPhotosPaceAndOrder() {
        val order = CreationGifOrder("gif-1", CreationGifRequest(List(3) { CreationGifSource(uri(it + 1), 5L + it, 2L) }, 3), listOf(2, 0))
        assertEquals(order, CreationOrderCodec.decode(CreationOrderCodec.encode(order)))
    }

    @Test
    fun collageComesBackWithItsLayoutAndCrops() {
        val order = CreationCollageOrder(
            "collage-1", List(3) { CreationCollageSource(uri(it + 1)) },
            CreationCollageLayout(CreationCollageTemplate.Strip3, listOf(1, 2, 0), List(3) { CreationCollageCrop(1.5f, -.25f, it / 4f) }),
        )
        assertEquals(order, CreationOrderCodec.decode(CreationOrderCodec.encode(order)))
    }

    @Test
    fun memoryVideoComesBackWithAndWithoutMusic() {
        val silent = MemoryVideoRequest(List(2) { MemoryVideoSource(uri(it + 1), 7, 3) }, 4)
        assertEquals(silent, CreationOrderCodec.decodeMemoryVideo(CreationOrderCodec.encode(silent)))
        val music = silent.copy(music = Uri.parse("content://music/1"))
        assertEquals(music, CreationOrderCodec.decodeMemoryVideo(CreationOrderCodec.encode(music)))
    }
}
