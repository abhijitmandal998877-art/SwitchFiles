package com.example.data.repository

import com.example.data.database.ConversionHistory
import com.example.data.database.HistoryDao
import kotlinx.coroutines.flow.Flow

class HistoryRepository(private val historyDao: HistoryDao) {
    val allHistory: Flow<List<ConversionHistory>> = historyDao.getAllHistory()

    suspend fun insert(history: ConversionHistory): Long {
        return historyDao.insert(history)
    }

    suspend fun update(history: ConversionHistory) {
        historyDao.update(history)
    }

    suspend fun deleteById(id: Long) {
        historyDao.deleteById(id)
    }

    suspend fun clearAll() {
        historyDao.clearAll()
    }
}
