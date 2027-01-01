package com.librestatic.lightforge.feature.remotealbums

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.Process
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How many files the work that comes by itself takes at once: fewer while the phone is hot or saving battery. */
class RemotePace(private val usual: Int) {
    private var heat = PowerManager.THERMAL_STATUS_NONE
    private var saving = false
    private var slowsWhenHot = true
    private var slowsWhenSaving = true
    private val mutable = MutableStateFlow(usual)
    val workers: StateFlow<Int> = mutable.asStateFlow()

    /** Null while it goes as fast as usual. */
    val slowed: RemoteSlowed?
        @Synchronized get() =
            when {
                slowsWhenHot && heat >= PowerManager.THERMAL_STATUS_MODERATE -> RemoteSlowed.Hot
                slowsWhenSaving && saving -> RemoteSlowed.SavingBattery
                else -> null
            }

    /** [status] is one of [PowerManager]. */
    @Synchronized
    fun heat(status: Int) {
        heat = status
        tell()
    }

    @Synchronized
    fun saving(on: Boolean) {
        saving = on
        tell()
    }

    /** Which of the two the person lets it slow down for. */
    @Synchronized
    fun choose(whenHot: Boolean, whenSaving: Boolean) {
        slowsWhenHot = whenHot
        slowsWhenSaving = whenSaving
        tell()
    }

    private fun tell() {
        mutable.value = if (slowed != null) minOf(Calm, usual) else usual
    }

    companion object {
        const val Calm = 2

        /** Follows the phone for as long as the app lives. */
        fun of(context: Context, usual: Int): RemotePace {
            val pace = RemotePace(usual)
            val app = context.applicationContext
            val power = app.getSystemService(PowerManager::class.java) ?: return pace
            // It is told the one of the moment at once.
            power.addThermalStatusListener(Runnable::run, pace::heat)
            app.registerReceiver(
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) = pace.saving(power.isPowerSaveMode)
                },
                IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            )
            pace.saving(power.isPowerSaveMode)
            return pace
        }

        /** Does [work] leaving the processor to the screen. */
        internal fun <T> behindTheScreen(work: () -> T): T {
            val before = Process.getThreadPriority(Process.myTid())
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            try {
                return work()
            } finally {
                Process.setThreadPriority(before)
            }
        }
    }
}
