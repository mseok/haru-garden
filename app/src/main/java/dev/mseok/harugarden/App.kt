package dev.mseok.harugarden

import android.app.Application
import dev.mseok.harugarden.data.Store
import dev.mseok.harugarden.system.Reminders
import dev.mseok.harugarden.ui.pictures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // Alarms are lost on a force stop, so every start sets them again.
        CoroutineScope(Dispatchers.Default).launch { Reminders.channels(this@App); Store.get(this@App).let { it.restoreCopy(); Reminders.rescheduleAll(this@App, it) } }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) pictures.evictAll()
    }
}
