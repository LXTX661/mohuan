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
    version = 7,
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
         *
         * ⚠️ 注意：v5 的建表语句有问题（date/createdAt/outfitName 曾漏掉 NOT NULL），
         * 已安装 v2.33.x 的用户 db 里 wear_records 是「可空」列，Room 校验会抛
         * IllegalStateException: Migration didn't properly handle → 启动闪退。
         * 处理：保持 MIGRATION_4_5 不变（新装用户从 v4 升上来也走它，建出的表用
         * v5+v6 修复），再叠加 MIGRATION_5_6 把 wear_records 重建为 NOT NULL。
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

        /**
         * v5 -> v6：修复 wear_records 表结构（把 date / createdAt / outfitName 三列补上 NOT NULL，
         * 与 OutfitRecord 实体一致），同时确保 wish_list 结构正确。
         * SQLite 不支持直接改列约束 → 用「新建表 → 拷贝数据 → 删除旧表 → 重命名」重建。
         *
         * 兼容两种来源：
         * - 新装用户：从 v4 经 MIGRATION_4_5 建表后再走本迁移（列已是 NOT NULL），重建无害；
         * - 已装 v2.33.0~v2.33.2 的用户：wear_records 列是可空的，重建后修复。
         */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1) 重建 wear_records（带 NOT NULL 定义）
                db.execSQL(
                    "CREATE TABLE wear_records_new (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "itemIds TEXT NOT NULL, " +
                        "date TEXT NOT NULL, " +
                        "createdAt INTEGER NOT NULL, " +
                        "outfitName TEXT NOT NULL DEFAULT '')"
                )
                db.execSQL(
                    "INSERT INTO wear_records_new (id, itemIds, date, createdAt, outfitName) " +
                        "SELECT id, COALESCE(itemIds, ''), COALESCE(date, ''), COALESCE(createdAt, 0), COALESCE(outfitName, '') " +
                        "FROM wear_records"
                )
                db.execSQL("DROP TABLE IF EXISTS wear_records")
                db.execSQL("ALTER TABLE wear_records_new RENAME TO wear_records")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_wear_records_date ON wear_records(date)")

                // 2) wish_list 也做一次同样的重建（保证结构与实体一致，避免同类问题）
                db.execSQL(
                    "CREATE TABLE wish_list_new (" +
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
                db.execSQL(
                    "INSERT INTO wish_list_new (id, name, category, subtype, color, note, photoPath, tryOnPath, purchased, createdAt) " +
                        "SELECT id, COALESCE(name, ''), COALESCE(category, ''), COALESCE(subtype, ''), COALESCE(color, ''), " +
                        "COALESCE(note, ''), COALESCE(photoPath, ''), COALESCE(tryOnPath, ''), COALESCE(purchased, 0), " +
                        "COALESCE(createdAt, 0) FROM wish_list"
                )
                db.execSQL("DROP TABLE IF EXISTS wish_list")
                db.execSQL("ALTER TABLE wish_list_new RENAME TO wish_list")
            }
        }

        /**
         * v6 -> v7：clothing_items 增加 price 列（价格，用于单次穿着成本）。
         * 注意与实体完全一致：Double → REAL，非空，默认 0.0。
         */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE clothing_items ADD COLUMN price REAL NOT NULL DEFAULT 0.0")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "mohuan.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build().also { INSTANCE = it }
            }
        }
    }
}
