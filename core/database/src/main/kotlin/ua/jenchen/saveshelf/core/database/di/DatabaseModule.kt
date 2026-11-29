package ua.jenchen.saveshelf.core.database.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import ua.jenchen.saveshelf.core.database.GameDao
import ua.jenchen.saveshelf.core.database.HiddenSaveDao
import ua.jenchen.saveshelf.core.database.MIGRATION_1_2
import ua.jenchen.saveshelf.core.database.MIGRATION_2_3
import ua.jenchen.saveshelf.core.database.MIGRATION_3_4
import ua.jenchen.saveshelf.core.database.SaveShelfDatabase
import ua.jenchen.saveshelf.core.database.SaveSourceDao
import ua.jenchen.saveshelf.core.database.SaveUnitDao
import ua.jenchen.saveshelf.core.database.SaveVersionDao
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): SaveShelfDatabase =
        Room.databaseBuilder(context, SaveShelfDatabase::class.java, "saveshelf.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .build()

    @Provides fun sourceDao(db: SaveShelfDatabase): SaveSourceDao = db.sources()
    @Provides fun gameDao(db: SaveShelfDatabase): GameDao = db.games()
    @Provides fun unitDao(db: SaveShelfDatabase): SaveUnitDao = db.units()
    @Provides fun versionDao(db: SaveShelfDatabase): SaveVersionDao = db.versions()
    @Provides fun hiddenDao(db: SaveShelfDatabase): HiddenSaveDao = db.hidden()
}
