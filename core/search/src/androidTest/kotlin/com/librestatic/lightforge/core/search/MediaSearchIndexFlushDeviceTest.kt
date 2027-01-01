package com.librestatic.lightforge.core.search

import androidx.appsearch.app.AppSearchSession
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit

/** A killed app keeps only what was flushed, so every change has to end with a flush. */
@RunWith(AndroidJUnit4::class)
class MediaSearchIndexFlushDeviceTest {
    @Test
    fun everyChangeIsFlushedBeforeItReturns() = runBlocking {
        val calls = mutableListOf<String>()
        val index = AppSearchMediaIndex(
            InstrumentationRegistry.getInstrumentation().targetContext,
            "flush-test",
        ) { owner, name -> recording(owner.open(name).get(30, TimeUnit.SECONDS), calls) }

        suspend fun assertFlushedLast(operation: String, block: suspend () -> Unit) {
            calls.clear()
            block()
            assertEquals(operation, "requestFlushAsync", calls.lastOrNull())
        }

        index.use {
            val key = MediaKey("external_primary", 1L)
            assertFlushedLast("schema") { index.ensureSchema(forceOverride = true) }
            assertFlushedLast("put") {
                index.put(listOf(MediaSearchDocument(key, MediaKind.Image, "image/jpeg", "a.jpg", "Camera", 1L, 1L, false)))
            }
            assertFlushedLast("remove") { index.remove(listOf(key)) }
            assertFlushedLast("purge") { index.purgeVolume("external_primary") }
            assertFlushedLast("clear") { index.clear() }
        }
    }

    private fun recording(real: AppSearchSession, calls: MutableList<String>) = Proxy.newProxyInstance(
        AppSearchSession::class.java.classLoader,
        arrayOf(AppSearchSession::class.java),
    ) { _, method, args ->
        calls += method.name
        try {
            method.invoke(real, *(args ?: emptyArray()))
        } catch (error: InvocationTargetException) {
            throw error.targetException
        }
    } as AppSearchSession
}
