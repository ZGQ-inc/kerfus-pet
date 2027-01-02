package com.zgqinc.kerfusouo

import android.app.Application
import com.zgqinc.kerfusouo.core.KerfusRuntime

/**
 * Application subclass hosting the shared [KerfusRuntime] singleton.
 */
class KerfusApp : Application() {
    val runtime: KerfusRuntime by lazy { KerfusRuntime(this) }

    override fun onCreate() {
        super.onCreate()
        runtime.ensureInitialized()
    }
}
