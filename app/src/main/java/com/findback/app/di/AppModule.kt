package com.findback.app.di

import android.content.Context
import androidx.room.Room
import com.findback.app.BuildConfig
import com.findback.app.core.network.NetworkMonitor
import com.findback.app.data.local.FindBackDatabase
import com.findback.app.data.local.RoomPersistence
import com.findback.app.data.local.SettingsStore
import com.findback.app.data.remote.SupabaseRepository
import com.findback.app.domain.repository.FakeRepository
import com.findback.app.domain.repository.FindBackRepository
import com.findback.app.domain.repository.StatePersistence
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): FindBackDatabase =
        Room.databaseBuilder(
            context,
            FindBackDatabase::class.java,
            if (BuildConfig.SUPABASE_ENABLED) "findback-supabase.db" else "findback-demo.db",
        ).build()

    @Provides
    @Singleton
    fun persistence(
        db: FindBackDatabase,
        @ApplicationContext context: Context,
    ): StatePersistence = RoomPersistence(db, context)

    @Provides
    @Singleton
    fun repository(
        @ApplicationContext context: Context,
        store: StatePersistence,
    ): FindBackRepository =
        if (BuildConfig.SUPABASE_ENABLED) {
            SupabaseRepository(context, store)
        } else {
            FakeRepository(store)
        }

    @Provides
    @Singleton
    fun settings(@ApplicationContext context: Context): SettingsStore = SettingsStore(context)

    @Provides
    @Singleton
    fun network(@ApplicationContext context: Context): NetworkMonitor = NetworkMonitor(context)
}
