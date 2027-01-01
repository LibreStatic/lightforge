package com.librestatic.lightforge.core.frameinterpolation

import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ZzCctvProbeTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun probe() = runBlocking {
        val source = File("/data/local/tmp/cctv.mp4")
        assumeTrue(source.exists())
        val clip = File(context.cacheDir, "cctv.mp4").also { if (!it.exists()) source.copyTo(it) }
        val reader = VideoFrameReader(context, Uri.fromFile(clip), maxLongEdge = 1280)
        var t = SystemClock.elapsedRealtime()
        reader.seekTo(16_000)
        val frames = mutableListOf<DecodedVideoFrame>()
        repeat(12) {
            val s = SystemClock.elapsedRealtime()
            val f = reader.next() ?: return@repeat
            Log.i("ZZPROBE", "frame ${f.timeMillis} ${f.bitmap.width}x${f.bitmap.height} took ${SystemClock.elapsedRealtime() - s} ms convert=${reader.lastConvertNanos / 1_000_000} ms")
            frames += f
        }
        Log.i("ZZPROBE", "decode total ${SystemClock.elapsedRealtime() - t} ms")
        repeat(2) {
            val c = SystemClock.elapsedRealtime()
            val r = RifeFrameInterpolator(context)
            Log.i("ZZPROBE", "create $it ${r.capability.backend} took ${SystemClock.elapsedRealtime() - c} ms")
            val o = r.interpolateFactorGuided(Bitmap.createScaledBitmap(frames[0].bitmap, 320, 180, true), Bitmap.createScaledBitmap(frames[1].bitmap, 320, 180, true), frames[0].bitmap, frames[1].bitmap, 4)
            Log.i("ZZPROBE", "first pair $it took ${SystemClock.elapsedRealtime() - c} ms total")
            o.forEach { b -> b.recycle() }
            r.close()
        }
        val rife = RifeFrameInterpolator(context)
        fun low(b: Bitmap) = Bitmap.createScaledBitmap(b, 320, 180, true)
        for (i in 0 until 2) {
            t = SystemClock.elapsedRealtime()
            val out = rife.interpolateFactorGuided(low(frames[i].bitmap), low(frames[i + 1].bitmap), frames[i].bitmap, frames[i + 1].bitmap, 4)
            Log.i("ZZPROBE", "guided x4 pair $i took ${SystemClock.elapsedRealtime() - t} ms")
            out.forEach { it.recycle() }
        }
        rife.close()
        reader.close()
    }
}
