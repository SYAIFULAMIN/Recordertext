package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [RecordingEntity::class, ScriptEntity::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun studioDao(): StudioDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /** Menambah kolom equalizer dan noise. Rekaman yang sudah ada tetap utuh. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE recordings ADD COLUMN sourcePath TEXT")
                db.execSQL("ALTER TABLE recordings ADD COLUMN eqGains TEXT")
                db.execSQL("ALTER TABLE recordings ADD COLUMN noiseLevel TEXT")
                // Versi 1.1 hanya mencatat tingkat noise di judul
                listOf("LIGHT" to "ringan", "MEDIUM" to "sedang", "STRONG" to "kuat").forEach { (level, label) ->
                    db.execSQL("UPDATE recordings SET noiseLevel = '$level' WHERE title LIKE '%(bersih, $label)%'")
                }
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: build(context, "nara_studio.db").also { INSTANCE = it }
            }
        }

        internal fun build(context: Context, name: String): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
