package satti.ibraheem.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [PcProfileEntity::class], version = 7, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun pcProfileDao(): PcProfileDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pc_profiles_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `host` TEXT NOT NULL,
                        `agentPort` INTEGER NOT NULL,
                        `vlcPort` INTEGER NOT NULL,
                        `vlcPassword` TEXT NOT NULL,
                        `macAddress` TEXT NOT NULL,
                        `isWolEnabled` INTEGER NOT NULL,
                        `osType` TEXT NOT NULL,
                        `isDefault` INTEGER NOT NULL,
                        `authToken` TEXT NOT NULL,
                        `useHttps` INTEGER NOT NULL,
                        `role` TEXT NOT NULL,
                        `subnetPrefixLength` INTEGER NOT NULL DEFAULT 24
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `pc_profiles_new` (
                        `id`, `name`, `host`, `agentPort`, `vlcPort`, `vlcPassword`,
                        `macAddress`, `isWolEnabled`, `osType`, `isDefault`,
                        `authToken`, `useHttps`, `role`, `subnetPrefixLength`
                    )
                    SELECT
                        `id`, `name`, `host`, `agentPort`, `vlcPort`, `vlcPassword`,
                        `macAddress`, `isWolEnabled`, `osType`, `isDefault`,
                        `authToken`, `useHttps`, `role`, 24
                    FROM `pc_profiles`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `pc_profiles`")
                db.execSQL("ALTER TABLE `pc_profiles_new` RENAME TO `pc_profiles`")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `pc_profiles` ADD COLUMN `serverId` TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `pc_profiles` ADD COLUMN `discoveryKey` TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "lazyass_db"
                )
                    .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
