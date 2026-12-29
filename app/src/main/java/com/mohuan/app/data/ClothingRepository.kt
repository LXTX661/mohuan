package com.mohuan.app.data

import com.mohuan.app.data.local.ClothingDao
import com.mohuan.app.data.local.OutfitRecordDao
import com.mohuan.app.data.local.WishDao
import kotlinx.coroutines.flow.Flow

/**
 * 衣物仓储：统一封装数据访问
 */
class ClothingRepository(private val dao: ClothingDao) {

    fun observeAll(): Flow<List<ClothingItem>> = dao.observeAll()

    suspend fun getAll(): List<ClothingItem> = dao.getAll()

    suspend fun getById(id: Long): ClothingItem? = dao.getById(id)

    suspend fun add(item: ClothingItem): Long = dao.insert(item)

    suspend fun update(item: ClothingItem) = dao.update(item)

    suspend fun delete(item: ClothingItem) = dao.delete(item)

    suspend fun deleteById(id: Long) = dao.deleteById(id)
}

/** 穿着记录仓储（闲置率统计） */
class OutfitRecordRepository(private val dao: OutfitRecordDao) {
    fun observeAll(): Flow<List<OutfitRecord>> = dao.observeAll()
    suspend fun getAll(): List<OutfitRecord> = dao.getAll()
    suspend fun add(record: OutfitRecord): Long = dao.insert(record)
    suspend fun insertIfAbsent(record: OutfitRecord): Long = dao.insertIfAbsent(record)
    suspend fun deleteById(id: Long) = dao.deleteById(id)
}

/** 计划购买清单仓储 */
class WishRepository(private val dao: WishDao) {
    fun observeAll(): Flow<List<WishItem>> = dao.observeAll()
    suspend fun getAll(): List<WishItem> = dao.getAll()
    suspend fun add(item: WishItem): Long = dao.insert(item)
    suspend fun update(item: WishItem) = dao.update(item)
    suspend fun deleteById(id: Long) = dao.deleteById(id)
}
