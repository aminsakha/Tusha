package com.example.tusha.di

import android.content.Context
import androidx.room.Room
import com.example.tusha.data.local.LedgerDb
import com.example.tusha.data.local.MIGRATION_1_2
import com.example.tusha.data.local.MIGRATION_2_3
import com.example.tusha.data.local.MIGRATION_3_4
import com.example.tusha.data.local.MIGRATION_4_5
import com.example.tusha.data.local.MIGRATION_5_6
import com.example.tusha.data.local.MIGRATION_6_7
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): LedgerDb =
        Room.databaseBuilder(context, LedgerDb::class.java, "tusha.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
            .build()
}
