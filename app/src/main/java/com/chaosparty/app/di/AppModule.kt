package com.chaosparty.app.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import com.chaosparty.app.data.db.ChaosDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

private val Context.chaosDataStore: DataStore<Preferences> by preferencesDataStore(name = "chaos_settings")

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): ChaosDatabase =
        Room.databaseBuilder(context, ChaosDatabase::class.java, ChaosDatabase.NAME)
            .addMigrations(*ChaosDatabase.ALL_MIGRATIONS)
            .build()

    @Provides @Singleton
    fun dataStore(@ApplicationContext context: Context): DataStore<Preferences> = context.chaosDataStore
}
