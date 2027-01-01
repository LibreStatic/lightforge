package com.librestatic.lightforge.core.ml

import android.content.Context
import com.google.ai.edge.litert.Environment

/**
 * The one LiteRT [Environment] of the process.
 *
 * Creating an environment dlopen()s every accelerator library (GPU, OpenCL, ClGl) and closing it dlclose()s them
 * again. The ClGl accelerator allocates pthread keys in its static constructor and never gives them back, so
 * each create/close cycle leaks some; after enough cycles (a long background analysis builds one engine per
 * chunk) the constructor's key allocation fails and its CHECK aborts the whole process (SIGABRT in
 * libLiteRtClGlAccelerator.so, seen on a razr fold after ~26 minutes). Every engine therefore shares this
 * environment, which loads the libraries once and is never closed: callers must not close it.
 */
object LiteRtEnvironments {
    private val holder = OncePerProcess<Environment>()

    fun shared(context: Context): Environment = holder.get { Environment.create(context.applicationContext) }
}

/** Runs the factory until it succeeds once, then always returns that value. A failed attempt is retried. */
internal class OncePerProcess<T : Any> {
    @Volatile private var value: T? = null

    fun get(factory: () -> T): T = value ?: synchronized(this) { value ?: factory().also { value = it } }
}
