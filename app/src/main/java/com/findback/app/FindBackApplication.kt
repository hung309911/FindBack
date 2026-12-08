package com.findback.app

import android.app.Application
import androidx.work.Configuration
import com.findback.app.data.local.DeviceNotifications
import com.findback.app.data.local.MatchWorker
import com.findback.app.data.remote.SupabasePush
import com.findback.app.data.remote.SupabaseTransport
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class FindBackApplication : Application(), Configuration.Provider {

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.SUPABASE_ENABLED) {
            SupabaseTransport.initialize(this)
            DeviceNotifications.resume(this)
        }
        if (BuildConfig.FCM_ENABLED) {
            SupabasePush.initialize(this)
        }
        MatchWorker.schedule(this)
    }
}
