package com.librestatic.lightforge.feature.remotealbums

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.librestatic.lightforge.core.remotestorage.RemoteTraffic
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * Whether any screen of the app is there to be seen. Without one, nothing that the app does by itself with a server
 * goes on: reading folders, making small photos, loading ahead. It waits where it is, and goes on from there when the
 * person comes back. What the person started and sees in a notification (sending, saving, playing, casting) does not
 * ask here.
 */
class RemoteInUse(initial: Boolean = true) {
    private val state = MutableStateFlow(initial)
    val flow: StateFlow<Boolean> = state.asStateFlow()

    val now: Boolean
        get() = state.value

    /** How many times the person left. Something that failed in between may have failed only because of that. */
    @Volatile
    var leaves = 0
        private set

    private val lock = ReentrantLock()
    private val back = lock.newCondition()
    private val leaving = CopyOnWriteArrayList<() -> Unit>()

    fun set(on: Boolean) {
        lock.withLock {
            if (state.value == on) return
            if (!on) leaves++
            state.value = on
            back.signalAll()
        }
        if (!on) leaving.forEach { it() }
    }

    /** [what] is called each time the person leaves, from the thread that says so: it has to be short. */
    internal fun onLeave(what: () -> Unit) {
        leaving += what
    }

    suspend fun await() {
        if (!state.value) state.first { it }
    }

    /** For the code that reads servers, which is blocking. The thread sleeps and nothing wakes it until then. */
    internal fun awaitBlocking() {
        if (state.value) return
        lock.withLock { while (!state.value) back.await() }
    }

    /**
     * Does [work] while the app is in use. If the person leaves, what fails then is done again when they are back,
     * and so is what ended without being [good].
     */
    internal inline fun <T> whileInUse(good: (T) -> Boolean = { true }, work: () -> T): T {
        while (true) {
            awaitBlocking()
            val before = leaves
            try {
                val result = work()
                if (before == leaves || good(result)) return result
            } catch (error: IOException) {
                if (before == leaves) throw error
            }
        }
    }

    companion object {
        /** The one of the app. Until somebody calls [watch], as in tests, it counts as in use. */
        val App = RemoteInUse()

        /** From here on [App] follows the screens of [application]. Before any of them is made. */
        fun watch(application: Application) {
            App.set(false)
            // The backups open their own connections, also when nothing else of the servers was ever used.
            RemoteTraffic.backups = { connectionId -> RemoteTrafficBook.of(application).backup(connectionId) }
            application.registerActivityLifecycleCallbacks(Screens(App))
        }
    }

    /** One of ours over another one starts before the other stops, so there is no gap between them. */
    internal class Screens(private val inUse: RemoteInUse, private val later: (Long, () -> Unit) -> Unit = ::onMainThread) :
        Application.ActivityLifecycleCallbacks {
        private var started = 0

        override fun onActivityStarted(activity: Activity) = started()

        override fun onActivityStopped(activity: Activity) = stopped(activity.isChangingConfigurations)

        fun started() {
            started++
            inUse.set(true)
        }

        /** With [turning] the same screen comes back at once, as when the phone is turned. */
        fun stopped(turning: Boolean) {
            started--
            if (started > 0) return
            if (turning) later(TurnMillis) { if (started == 0) inUse.set(false) } else inUse.set(false)
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit

        private companion object {
            const val TurnMillis = 1_000L

            fun onMainThread(millis: Long, what: () -> Unit) {
                Handler(Looper.getMainLooper()).postDelayed(what, millis)
            }
        }
    }
}
