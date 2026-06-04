package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.database.AppDatabase
import com.example.data.database.ConversionHistory
import com.example.data.repository.HistoryRepository
import com.example.util.FileMetadata
import com.example.util.FileProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: HistoryRepository

    init {
        val database = AppDatabase.getDatabase(application)
        repository = HistoryRepository(database.historyDao())
    }

    // Dynamic Theme (Day/Night state)
    private val _isDarkMode = MutableStateFlow(true) // Startup in gorgeous Dark charcoal by default
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    fun toggleDarkMode() {
        _isDarkMode.value = !_isDarkMode.value
    }

    // App Navigation state (0 = Convert, 1 = Compress, 2 = History)
    private val _selectedTab = MutableStateFlow(0)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    fun selectTab(index: Int) {
        _selectedTab.value = index
    }

    // Room database records
    val historyItems: StateFlow<List<ConversionHistory>> = repository.allHistory
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // ==========================================
    // SECTION 1: CONVERTER STATE & LOGIC
    // ==========================================
    private val _selectedUris = MutableStateFlow<List<Uri>>(emptyList())
    val selectedUris: StateFlow<List<Uri>> = _selectedUris.asStateFlow()

    private val _selectedFilesMetadata = MutableStateFlow<List<FileMetadata>>(emptyList())
    val selectedFilesMetadata: StateFlow<List<FileMetadata>> = _selectedFilesMetadata.asStateFlow()

    private val _targetFormat = MutableStateFlow("PDF")
    val targetFormat: StateFlow<String> = _targetFormat.asStateFlow()

    private val _isConverting = MutableStateFlow(false)
    val isConverting: StateFlow<Boolean> = _isConverting.asStateFlow()

    // File URI -> progress percent (0-100)
    private val _conversionProgresses = MutableStateFlow<Map<Uri, Int>>(emptyMap())
    val conversionProgresses: StateFlow<Map<Uri, Int>> = _conversionProgresses.asStateFlow()

    fun setSelectedFiles(uris: List<Uri>, context: Context) {
        _selectedUris.value = uris
        viewModelScope.launch(Dispatchers.IO) {
            val list = uris.mapNotNull { uri ->
                FileProcessor.getMetadata(context, uri)
            }
            _selectedFilesMetadata.value = list
        }
    }

    fun setTargetFormat(format: String) {
        _targetFormat.value = format
    }

    fun clearSelectedFiles() {
        _selectedUris.value = emptyList()
        _selectedFilesMetadata.value = emptyList()
        _conversionProgresses.value = emptyMap()
    }

    fun startConversion(context: Context) {
        val uris = _selectedUris.value
        if (uris.isEmpty()) return

        val target = _targetFormat.value
        _isConverting.value = true

        viewModelScope.launch {
            val progresses = uris.associateWith { 0 }.toMutableMap()
            _conversionProgresses.value = progresses

            uris.forEachIndexed { index, uri ->
                val meta = FileProcessor.getMetadata(context, uri)
                if (meta == null) {
                    progresses[uri] = 100
                    _conversionProgresses.value = HashMap(progresses)
                    return@forEachIndexed
                }

                // Insert into db as processing
                val historyId = withContext(Dispatchers.IO) {
                    val baseName = if (meta.name.contains('.')) meta.name.substring(0, meta.name.lastIndexOf('.')) else meta.name
                    repository.insert(
                        ConversionHistory(
                            sourceFileName = meta.name,
                            sourceFilePath = uri.toString(),
                            sourceSize = meta.size,
                            targetFileName = "${baseName}_converted.${target.lowercase()}",
                            targetFilePath = null,
                            targetSize = 0L,
                            operationType = "CONVERT",
                            sourceFormat = meta.format,
                            targetFormat = target,
                            status = "PROCESSING",
                            progress = 10
                        )
                    )
                }

                try {
                    val result = withContext(Dispatchers.IO) {
                        FileProcessor.convert(context, uri, target) { fileProgress ->
                            viewModelScope.launch {
                                progresses[uri] = fileProgress
                                _conversionProgresses.value = HashMap(progresses)
                                
                                // Update DB record progress
                                val dbRecord = ConversionHistory(
                                    id = historyId,
                                    sourceFileName = meta.name,
                                    sourceFilePath = uri.toString(),
                                    sourceSize = meta.size,
                                    targetFileName = "${meta.name}_converted.${target.lowercase()}",
                                    targetFilePath = null,
                                    targetSize = 0,
                                    operationType = "CONVERT",
                                    sourceFormat = meta.format,
                                    targetFormat = target,
                                    status = "PROCESSING",
                                    progress = fileProgress
                                )
                                repository.update(dbRecord)
                            }
                        }
                    }

                    // Successful completion
                    withContext(Dispatchers.IO) {
                        val baseName = if (meta.name.contains('.')) meta.name.substring(0, meta.name.lastIndexOf('.')) else meta.name
                        repository.update(
                            ConversionHistory(
                                id = historyId,
                                sourceFileName = meta.name,
                                sourceFilePath = uri.toString(),
                                sourceSize = meta.size,
                                targetFileName = "${baseName}_converted.${target.lowercase()}",
                                targetFilePath = result.first,
                                targetSize = result.second,
                                operationType = "CONVERT",
                                sourceFormat = meta.format,
                                targetFormat = target,
                                status = "SUCCESS",
                                progress = 100
                            )
                        )
                    }
                } catch (e: Exception) {
                    Log.e("MainViewModel", "Conversion failed", e)
                    progresses[uri] = -1 // Error flag
                    _conversionProgresses.value = HashMap(progresses)

                    withContext(Dispatchers.IO) {
                        val baseName = if (meta.name.contains('.')) meta.name.substring(0, meta.name.lastIndexOf('.')) else meta.name
                        repository.update(
                            ConversionHistory(
                                id = historyId,
                                sourceFileName = meta.name,
                                sourceFilePath = uri.toString(),
                                sourceSize = meta.size,
                                targetFileName = "${baseName}_converted.${target.lowercase()}",
                                targetFilePath = null,
                                targetSize = 0L,
                                operationType = "CONVERT",
                                sourceFormat = meta.format,
                                targetFormat = target,
                                status = "FAILED",
                                progress = 0
                            )
                        )
                    }
                }
            }

            _isConverting.value = false
            clearSelectedFiles()
        }
    }


    // ==========================================
    // SECTION 2: COMPRESSOR STATE & LOGIC
    // ==========================================
    private val _compressUris = MutableStateFlow<List<Uri>>(emptyList())
    val compressUris: StateFlow<List<Uri>> = _compressUris.asStateFlow()

    private val _compressFilesMetadata = MutableStateFlow<List<FileMetadata>>(emptyList())
    val compressFilesMetadata: StateFlow<List<FileMetadata>> = _compressFilesMetadata.asStateFlow()

    private val _compressionLevel = MutableStateFlow(0.5f) // Quality scale (0.5 = 50% size/quality ratio)
    val compressionLevel: StateFlow<Float> = _compressionLevel.asStateFlow()

    private val _isCompressing = MutableStateFlow(false)
    val isCompressing: StateFlow<Boolean> = _isCompressing.asStateFlow()

    // File URI -> progress percent (0-100)
    private val _compressionProgresses = MutableStateFlow<Map<Uri, Int>>(emptyMap())
    val compressionProgresses: StateFlow<Map<Uri, Int>> = _compressionProgresses.asStateFlow()

    fun setCompressFiles(uris: List<Uri>, context: Context) {
        _compressUris.value = uris
        viewModelScope.launch(Dispatchers.IO) {
            val list = uris.mapNotNull { uri ->
                FileProcessor.getMetadata(context, uri)
            }
            _compressFilesMetadata.value = list
        }
    }

    fun setCompressionLevel(level: Float) {
        _compressionLevel.value = level
    }

    fun clearCompressFiles() {
        _compressUris.value = emptyList()
        _compressFilesMetadata.value = emptyList()
        _compressionProgresses.value = emptyMap()
    }

    fun startCompression(context: Context) {
        val uris = _compressUris.value
        if (uris.isEmpty()) return

        val level = _compressionLevel.value
        _isCompressing.value = true

        viewModelScope.launch {
            val progresses = uris.associateWith { 0 }.toMutableMap()
            _compressionProgresses.value = progresses

            uris.forEachIndexed { index, uri ->
                val meta = FileProcessor.getMetadata(context, uri)
                if (meta == null) {
                    progresses[uri] = 100
                    _compressionProgresses.value = HashMap(progresses)
                    return@forEachIndexed
                }

                // Insert into db as processing
                val historyId = withContext(Dispatchers.IO) {
                    val baseName = if (meta.name.contains('.')) meta.name.substring(0, meta.name.lastIndexOf('.')) else meta.name
                    repository.insert(
                        ConversionHistory(
                            sourceFileName = meta.name,
                            sourceFilePath = uri.toString(),
                            sourceSize = meta.size,
                            targetFileName = "${baseName}_compressed.${meta.format.lowercase()}",
                            targetFilePath = null,
                            targetSize = 0L,
                            operationType = "COMPRESS",
                            sourceFormat = meta.format,
                            targetFormat = meta.format,
                            status = "PROCESSING",
                            progress = 10
                        )
                    )
                }

                try {
                    val result = withContext(Dispatchers.IO) {
                        FileProcessor.compress(context, uri, level) { fileProgress ->
                            viewModelScope.launch {
                                progresses[uri] = fileProgress
                                _compressionProgresses.value = HashMap(progresses)

                                // Update process state in DB
                                val dbRecord = ConversionHistory(
                                    id = historyId,
                                    sourceFileName = meta.name,
                                    sourceFilePath = uri.toString(),
                                    sourceSize = meta.size,
                                    targetFileName = "${meta.name}_compressed.${meta.format.lowercase()}",
                                    targetFilePath = null,
                                    targetSize = 0L,
                                    operationType = "COMPRESS",
                                    sourceFormat = meta.format,
                                    targetFormat = meta.format,
                                    status = "PROCESSING",
                                    progress = fileProgress
                                )
                                repository.update(dbRecord)
                            }
                        }
                    }

                    // Successful completion
                    withContext(Dispatchers.IO) {
                        val baseName = if (meta.name.contains('.')) meta.name.substring(0, meta.name.lastIndexOf('.')) else meta.name
                        repository.update(
                            ConversionHistory(
                                id = historyId,
                                sourceFileName = meta.name,
                                sourceFilePath = uri.toString(),
                                sourceSize = meta.size,
                                targetFileName = "${baseName}_compressed.${meta.format.lowercase()}",
                                targetFilePath = result.first,
                                targetSize = result.second,
                                operationType = "COMPRESS",
                                sourceFormat = meta.format,
                                targetFormat = meta.format,
                                status = "SUCCESS",
                                progress = 100
                            )
                        )
                    }
                } catch (e: Exception) {
                    Log.e("MainViewModel", "Compression failed", e)
                    progresses[uri] = -1 // Error flag
                    _compressionProgresses.value = HashMap(progresses)

                    withContext(Dispatchers.IO) {
                        val baseName = if (meta.name.contains('.')) meta.name.substring(0, meta.name.lastIndexOf('.')) else meta.name
                        repository.update(
                            ConversionHistory(
                                id = historyId,
                                sourceFileName = meta.name,
                                sourceFilePath = uri.toString(),
                                sourceSize = meta.size,
                                targetFileName = "${baseName}_compressed.${meta.format.lowercase()}",
                                targetFilePath = null,
                                targetSize = 0L,
                                operationType = "COMPRESS",
                                sourceFormat = meta.format,
                                targetFormat = meta.format,
                                status = "FAILED",
                                progress = 0
                            )
                        )
                    }
                }
            }

            _isCompressing.value = false
            clearCompressFiles()
        }
    }

    // ==========================================
    // HISTORY DASHBOARD TRIGGERS
    // ==========================================
    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteById(id)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearAll()
        }
    }
}
