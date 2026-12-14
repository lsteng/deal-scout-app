package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [DealEntity::class], version = 3, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dealDao(): DealDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE deals ADD COLUMN itemsJson TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE deals ADD COLUMN isProduct INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE deals ADD COLUMN sourceArticleUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE deals ADD COLUMN sourceArticleTitle TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE deals ADD COLUMN updatedAtText TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE deals ADD COLUMN fetchedAtMillis INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    UPDATE deals
                    SET isProduct = 0
                    WHERE category != 'MANUAL'
                      AND (imageUrl IS NULL OR imageUrl = '')
                      AND salePrice IS NULL
                      AND originalPrice IS NULL
                      AND discountAmount IS NULL
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "deal_scout_db",
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
