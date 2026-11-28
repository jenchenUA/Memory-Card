package ua.jenchen.saveshelf.data.art.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import okhttp3.OkHttpClient
import ua.jenchen.saveshelf.core.files.IoDispatcher
import ua.jenchen.saveshelf.data.art.BoxartIndex
import java.io.File
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ArtModule {
    @Provides
    @Singleton
    fun boxartIndex(@ApplicationContext context: Context, client: OkHttpClient, clock: Clock, @IoDispatcher io: CoroutineDispatcher): BoxartIndex =
        BoxartIndex(client, File(context.filesDir, "art-index"), clock, io)
}
