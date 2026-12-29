package com.mohuan.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.mohuan.app.data.OutfitRecord
import com.mohuan.app.data.WishItem
import kotlinx.coroutines.flow.Flow

/** 穿着记录（闲置率统计） */
@Dao
interface OutfitRecordDao {
    @Query("SELECT * FROM wear_records ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<OutfitRecord>>

    @Query("SELECT * FROM wear_records ORDER BY createdAt DESC")
    suspend fun getAll(): List<OutfitRecord>

    @Insert
    suspend fun insert(record: OutfitRecord): Long

    /**
     * 云端恢复时用：按 (date, itemIds) 去重插入，避免重启后重复；
     * 返回插入的行 id（0 表示已存在未插入）。
     */
    suspend fun insertIfAbsent(record: OutfitRecord): Long {
        val exists = getAll().any { it.date == record.date && it.itemIds == record.itemIds }
        return if (exists) 0 else insert(record)
    }

    @Query("DELETE FROM wear_records WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM wear_records")
    suspend fun clearAll()
}

/** 计划购买清单 */
@Dao
interface WishDao {
    @Query("SELECT * FROM wish_list ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<WishItem>>

    @Query("SELECT * FROM wish_list ORDER BY createdAt DESC")
    suspend fun getAll(): List<WishItem>

    @Insert
    suspend fun insert(item: WishItem): Long

    @Update
    suspend fun update(item: WishItem)

    @Query("DELETE FROM wish_list WHERE id = :id")
    suspend fun deleteById(id: Long)
}
