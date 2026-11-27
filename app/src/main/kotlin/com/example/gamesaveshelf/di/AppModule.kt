package com.example.gamesaveshelf.di

import com.example.gamesaveshelf.BuildConfig
import com.example.gamesaveshelf.core.model.AppBuildInfo
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    fun appBuildInfo(): AppBuildInfo = AppBuildInfo(versionName = BuildConfig.VERSION_NAME, flavor = BuildConfig.FLAVOR)
}
