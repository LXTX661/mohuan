package com.mohuan.app.data

import com.mohuan.app.data.local.ClothingDao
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
