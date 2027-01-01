package com.librestatic.lightforge

import android.content.pm.ShortcutManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/** Reads the shortcuts back from the system, which is where an unresolved package would show up. */
@RunWith(AndroidJUnit4::class)
class LauncherShortcutsDeviceTest {
    @Test fun systemResolvesEveryShortcutToThisInstall() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val shortcuts = context.getSystemService(ShortcutManager::class.java).manifestShortcuts
        assertEquals(setOf("search", "trash"), shortcuts.map { it.id }.toSet())
        shortcuts.forEach { shortcut ->
            val intent = requireNotNull(shortcut.intent)
            assertEquals(context.packageName, intent.component?.packageName)
            assertNotNull(shortcut.id, intent.resolveActivity(context.packageManager))
        }
    }
}
