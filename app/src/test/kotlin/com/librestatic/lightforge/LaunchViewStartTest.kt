package com.librestatic.lightforge

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchViewStartTest {
    @Test
    fun savedViewIsStillThereWhenTheLibraryOpensFirst() {
        // Unconfined runs everything at once, as the main thread does when the library is already open.
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        val shown = flowOf("library").startingWith("saved", scope)
        // What the first frame reads, before it starts to collect.
        assertEquals("saved", shown.value)
        scope.launch { shown.collect {} }
        assertEquals("library", shown.value)
        scope.cancel()
    }
}
