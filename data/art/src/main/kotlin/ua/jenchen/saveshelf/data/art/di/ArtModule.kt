package ua.jenchen.saveshelf.data.art.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import okhttp3.OkHttpClient
import ua.jenchen.saveshelf.core.files.IoDispatcher
import ua.jenchen.saveshelf.data.art.LibretroThumbnails
import ua.jenchen.saveshelf.data.art.OkHttpGet
import ua.jenchen.saveshelf.data.art.SteamGridDb
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ArtModule {
    @Provides
    @Singleton
    fun steamGridDb(client: OkHttpClient, @IoDispatcher io: CoroutineDispatcher): SteamGridDb = SteamGridDb(OkHttpGet(client, io), log = { android.util.Log.d("MemoryCard", it) })

    @Provides
    @Singleton
    fun libretro(client: OkHttpClient, @IoDispatcher io: CoroutineDispatcher): LibretroThumbnails = LibretroThumbnails(client, io)
}
