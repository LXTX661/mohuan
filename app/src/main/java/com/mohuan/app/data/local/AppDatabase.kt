package com.mohuan.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.mohuan.app.data.ClothingItem
import com.mohuan.app.data.OutfitRecord
import com.mohuan.app.data.WishItem

@Database(
    entities = [ClothingItem::class, OutfitRecord::class, WishItem::class],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun clothingDao(): ClothingDao
    abstract fun outfitRecordDao(): OutfitRecordDao
    abstract fun wishDao(): WishDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /** v1 -> v2：新增 cloud_id 列 */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE clothing_items ADD COLUMN cloudId INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v2 -> v3：新增 subtype 列（衣物细分类型） */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE clothing_items ADD COLUMN subtype TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v3 -> v4：新增 dirty 列（本地已修改未同步云端的标识） */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE clothing_items ADD COLUMN dirty INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v4 -> v5：新增 wear_records（穿着记录/闲置率）与 wish_list（计划购买清单）两张表，
         * 并给 clothing_items 增加 excluded 列（「暂不参与推荐」开关）。
         */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE clothing_items ADD COLUMN excluded INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS wear_records (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "itemIds TEXT NOT NULL, " +
                        "date TEXT NOT NULL, " +
                        "createdAt INTEGER NOT NULL, " +
                        "outfitName TEXT NOT NULL DEFAULT '')"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_wear_records_date ON wear_records(date)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS wish_list (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "name TEXT NOT NULL DEFAULT '', " +
                        "category TEXT NOT NULL DEFAULT '', " +
                        "subtype TEXT NOT NULL DEFAULT '', " +
                        "color TEXT NOT NULL DEFAULT '', " +
                        "note TEXT NOT NULL DEFAULT '', " +
                        "photoPath TEXT NOT NULL DEFAULT '', " +
                        "tryOnPath TEXT NOT NULL DEFAULT '', " +
                        "purchased INTEGER NOT NULL DEFAULT 0, " +
                        "createdAt INTEGER NOT NULL)"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "mohuan.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build().also { INSTANCE = it }
            }
        }
    }
}
