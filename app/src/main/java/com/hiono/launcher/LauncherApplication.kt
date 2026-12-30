package com.hiono.launcher

class LauncherApplication : android.app.Application() {
    override fun onCreate() {
        super.onCreate()
        LockWatcher.start(this)
    }
}
