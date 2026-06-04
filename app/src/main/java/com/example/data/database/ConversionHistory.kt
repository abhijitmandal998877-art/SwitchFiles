package com.example.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversion_history")
data class ConversionHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceFileName: String,
    val sourceFilePath: String?,
    val sourceSize: Long,
    val targetFileName: String,
    val targetFilePath: String?,
    val targetSize: Long,
    val operationType: String, // "CONVERT" or "COMPRESS"
    val sourceFormat: String,
    val targetFormat: String,
    val timestamp: Long = System.currentTimeMillis(),
    val status: String, // "SUCCESS", "PROCESSING", "FAILED"
    val progress: Int = 100
)
