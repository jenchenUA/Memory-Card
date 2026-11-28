package ua.jenchen.saveshelf.data.cloud.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import ua.jenchen.saveshelf.core.sync.CloudProvider
import ua.jenchen.saveshelf.data.cloud.DriveCloudProvider
import ua.jenchen.saveshelf.data.cloud.GoogleDriveAuth
import ua.jenchen.saveshelf.data.cloud.OkHttpTransport
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CloudModule {
    @Provides
    @Singleton
    fun driveAuth(@ApplicationContext context: Context): GoogleDriveAuth = GoogleDriveAuth(context)

    @Provides
    @Singleton
    fun okHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun cloudProvider(client: OkHttpClient, auth: GoogleDriveAuth): CloudProvider =
        DriveCloudProvider(OkHttpTransport(client, Dispatchers.IO), auth)
}
