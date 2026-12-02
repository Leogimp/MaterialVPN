package com.materialvpn

import android.app.Application
import com.materialvpn.di.AppContainer
import com.materialvpn.di.AppGraph

/**
 * Owns the application-scope composition root. Repositories and the demo
 * tunnel are created once per process: an active demo session survives
 * activity recreation, and process death restores persisted data with the
 * tunnel disconnected.
 */
class MaterialVpnApplication : Application() {
    lateinit var appGraph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        appGraph = AppGraph(AppContainer(this))
    }
}
