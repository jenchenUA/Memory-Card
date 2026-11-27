package ua.jenchen.saveshelf.data.saves.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import ua.jenchen.saveshelf.data.saves.IdGenerator
import ua.jenchen.saveshelf.data.saves.RoomSaveIndex
import ua.jenchen.saveshelf.data.saves.SaveIndex
import java.util.UUID

@Module
@InstallIn(SingletonComponent::class)
abstract class SavesModule {
    @Binds abstract fun saveIndex(impl: RoomSaveIndex): SaveIndex

    companion object {
        @Provides fun idGenerator(): IdGenerator = IdGenerator { UUID.randomUUID().toString() }
    }
}
