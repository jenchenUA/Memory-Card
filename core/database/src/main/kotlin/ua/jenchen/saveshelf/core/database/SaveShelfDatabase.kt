package ua.jenchen.saveshelf.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [SaveSourceEntity::class, GameEntity::class, SaveUnitEntity::class, SaveVersionEntity::class, HiddenSaveEntity::class],
    version = 4,
    exportSchema = true,
)
abstract class SaveShelfDatabase : RoomDatabase() {
    abstract fun sources(): SaveSourceDao
    abstract fun games(): GameDao
    abstract fun units(): SaveUnitDao
    abstract fun versions(): SaveVersionDao
    abstract fun hidden(): HiddenSaveDao
}
