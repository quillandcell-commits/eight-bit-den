package com.quillandcell.eightbitden.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        RomFolderEntity::class,
        GameEntity::class,
        SaveStateEntity::class,
        CheatEntity::class,
        GameSettingsEntity::class,
    ],
    version = 4,
    exportSchema = true, // JSON schemas in app/schemas/: keep every version, migrations are checked against them
    autoMigrations = [
        // v2: game_settings.crop_overscan + run_ahead (new nullable columns, no data changes)
        AutoMigration(from = 1, to = 2),
        // v3 (8-Bit Den): game_settings.palette, crop_sides, ntsc_filter, no_sprite_limit, overclock
        AutoMigration(from = 2, to = 3),
        // v4: games.local_cover_uri (cover image found next to the game file)
        AutoMigration(from = 3, to = 4),
    ],
)
abstract class DenDatabase : RoomDatabase() {
    abstract fun romFolders(): RomFolderDao
    abstract fun games(): GameDao
    abstract fun saveStates(): SaveStateDao
    abstract fun cheats(): CheatDao
    abstract fun gameSettings(): GameSettingsDao

    companion object {
        fun create(context: Context): DenDatabase =
            Room.databaseBuilder(context.applicationContext, DenDatabase::class.java, "den.db").build()
    }
}
