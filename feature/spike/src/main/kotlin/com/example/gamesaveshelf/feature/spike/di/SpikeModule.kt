package com.example.gamesaveshelf.feature.spike.di

import android.os.Build
import com.example.gamesaveshelf.core.model.DeviceInfo
import com.example.gamesaveshelf.feature.spike.report.FileProviderReportExporter
import com.example.gamesaveshelf.feature.spike.report.ReportExporter
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Clock

@Module
@InstallIn(SingletonComponent::class)
abstract class SpikeModule {
    @Binds abstract fun reportExporter(impl: FileProviderReportExporter): ReportExporter

    companion object {
        @Provides
        fun deviceInfo(): DeviceInfo = DeviceInfo(
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            androidRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
        )

        @Provides
        fun clock(): Clock = Clock.systemDefaultZone()
    }
}
