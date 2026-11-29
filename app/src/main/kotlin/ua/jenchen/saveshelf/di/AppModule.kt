package ua.jenchen.saveshelf.di

import ua.jenchen.saveshelf.BuildConfig
import ua.jenchen.saveshelf.core.model.AppBuildInfo
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    fun appBuildInfo(): AppBuildInfo = AppBuildInfo(versionName = BuildConfig.VERSION_NAME, flavor = BuildConfig.FLAVOR, debug = BuildConfig.DEBUG)
}
