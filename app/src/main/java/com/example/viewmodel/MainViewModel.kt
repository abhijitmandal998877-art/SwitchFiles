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

    // Splash screen state
    private val _showSplash = MutableStateFlow(true)
    val showSplash: StateFlow<Boolean> = _showSplash.asStateFlow()

    init {
        val database = AppDatabase.getDatabase(application)
        repository = HistoryRepository(database.historyDao())
        
        // Initialize notification channel
        com.example.util.NotificationHelper.initNotificationChannel(application)

        // Dismiss splash screen after 2.5 seconds
        viewModelScope.launch {
            kotlinx.coroutines.delay(2500)
            _showSplash.value = false
        }
    }

    // Dynamic Theme (Day/Night state)
    private val _isDarkMode = MutableStateFlow(true) // Startup in gorgeous Dark charcoal by default
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    fun toggleDarkMode() {
        _isDarkMode.value = !_isDarkMode.value
    }

    // Interactive Screen Feedback System State Flow
    private val _conversionMessage = MutableStateFlow<String?>(null)
    val conversionMessage: StateFlow<String?> = _conversionMessage.asStateFlow()

    private val _conversionSuccess = MutableStateFlow<Boolean?>(null) // true = success, false = fail
    val conversionSuccess: StateFlow<Boolean?> = _conversionSuccess.asStateFlow()

    fun dismissConversionMessage() {
        _conversionMessage.value = null
        _conversionSuccess.value = null
    }

    private val _compressionMessage = MutableStateFlow<String?>(null)
    val compressionMessage: StateFlow<String?> = _compressionMessage.asStateFlow()

    private val _compressionSuccess = MutableStateFlow<Boolean?>(null) // true = success, false = fail
    val compressionSuccess: StateFlow<Boolean?> = _compressionSuccess.asStateFlow()

    fun dismissCompressionMessage() {
        _compressionMessage.value = null
        _compressionSuccess.value = null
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
        dismissConversionMessage()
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
        dismissConversionMessage()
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

            val isAllImages = _selectedFilesMetadata.value.isNotEmpty() && _selectedFilesMetadata.value.all {
                val fmt = it.format.uppercase()
                fmt == "JPG" || fmt == "JPEG" || fmt == "PNG" || fmt == "WEBP"
            }

            if (target.uppercase() == "PDF" && uris.size > 1 && isAllImages) {
                // Compile multiple images into one unified PDF doc
                val firstMeta = _selectedFilesMetadata.value[0]
                val baseName = if (firstMeta.name.contains('.')) firstMeta.name.substring(0, firstMeta.name.lastIndexOf('.')) else firstMeta.name
                val mergedTargetName = "${baseName}_merged.pdf"
                val totalRawSize = _selectedFilesMetadata.value.sumOf { it.size }

                val historyId = withContext(Dispatchers.IO) {
                    repository.insert(
                        ConversionHistory(
                            sourceFileName = "${uris.size} Selected Images",
                            sourceFilePath = uris.joinToString(",") { it.toString() },
                            sourceSize = totalRawSize,
                            targetFileName = mergedTargetName,
                            targetFilePath = null,
                            targetSize = 0L,
                            operationType = "CONVERT",
                            sourceFormat = "IMAGES",
                            targetFormat = "PDF",
                            status = "PROCESSING",
                            progress = 10
                        )
                    )
                }

                try {
                    val result = withContext(Dispatchers.IO) {
                        FileProcessor.convertMultipleImagesToPdf(context, uris) { fileProgress ->
                            viewModelScope.launch {
                                uris.forEach { u -> progresses[u] = fileProgress }
                                _conversionProgresses.value = HashMap(progresses)

                                // Update DB record progress
                                val dbRecord = ConversionHistory(
                                    id = historyId,
                                    sourceFileName = "${uris.size} Selected Images",
                                    sourceFilePath = uris.joinToString(",") { it.toString() },
                                    sourceSize = totalRawSize,
                                    targetFileName = mergedTargetName,
                                    targetFilePath = null,
                                    targetSize = 0,
                                    operationType = "CONVERT",
                                    sourceFormat = "IMAGES",
                                    targetFormat = "PDF",
                                    status = "PROCESSING",
                                    progress = fileProgress
                                )
                                repository.update(dbRecord)
                            }
                        }
                    }

                    // Successful completion
                    val savedDest = withContext(Dispatchers.IO) {
                        repository.update(
                            ConversionHistory(
                                id = historyId,
                                sourceFileName = "${uris.size} Selected Images",
                                sourceFilePath = uris.joinToString(",") { it.toString() },
                                sourceSize = totalRawSize,
                                targetFileName = mergedTargetName,
                                targetFilePath = result.first,
                                targetSize = result.second,
                                operationType = "CONVERT",
                                sourceFormat = "IMAGES",
                                targetFormat = "PDF",
                                status = "SUCCESS",
                                progress = 100
                            )
                        )
                        // Trigger local file copy auto-savings
                        FileProcessor.autoSaveToDownloads(context, result.first)
                    }

                    // System Notification Dispatcher
                    val savedMessage = if (savedDest != null) "Saved to public Downloads/SwiftConvert." else "Saved to local workspace."
                    _conversionMessage.value = "Success: ${uris.size} images merged to PDF. $savedMessage"
                    _conversionSuccess.value = true
                    com.example.util.NotificationHelper.showNotification(
                        context,
                        "Conversion Success",
                        "${uris.size} images merged to PDF successfully. $savedMessage"
                    )
                } catch (e: Exception) {
                    Log.e("MainViewModel", "Merged conversion failed", e)
                    uris.forEach { u -> progresses[u] = -1 }
                    _conversionProgresses.value = HashMap(progresses)

                    withContext(Dispatchers.IO) {
                        repository.update(
                            ConversionHistory(
                                id = historyId,
                                sourceFileName = "${uris.size} Selected Images",
                                sourceFilePath = uris.joinToString(",") { it.toString() },
                                sourceSize = totalRawSize,
                                targetFileName = mergedTargetName,
                                targetFilePath = null,
                                targetSize = 0L,
                                operationType = "CONVERT",
                                sourceFormat = "IMAGES",
                                targetFormat = "PDF",
                                status = "FAILED",
                                progress = 0
                            )
                        )
                    }
                    _conversionMessage.value = "Failed: Merging ${uris.size} images to PDF failed."
                    _conversionSuccess.value = false
                    com.example.util.NotificationHelper.showNotification(
                        context,
                        "Conversion Failed",
                        "Merging images to PDF failed."
                    )
                }

            } else {
                // Loop standard separate file conversions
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
                        val baseName = if (meta.name.contains('.')) meta.name.substring(0, meta.name.lastIndexOf('.')) else meta.name
                        val savedDest = withContext(Dispatchers.IO) {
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
                            // Trigger local file copy auto-savings
                            FileProcessor.autoSaveToDownloads(context, result.first)
                        }

                        // System Notification Dispatcher
                        val savedMessage = if (savedDest != null) "Saved to public Downloads/SwiftConvert." else "Saved to local workspace."
                        _conversionMessage.value = "Success: \"${meta.name}\" changed to $target. $savedMessage"
                        _conversionSuccess.value = true
                        com.example.util.NotificationHelper.showNotification(
                            context,
                            "Conversion Success",
                            "\"${meta.name}\" changed to $target. $savedMessage"
                        )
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
                        _conversionMessage.value = "Failed: \"${meta.name}\" to $target conversion could not complete."
                        _conversionSuccess.value = false
                        com.example.util.NotificationHelper.showNotification(
                            context,
                            "Conversion Failed",
                            "\"${meta.name}\" to $target conversion could not complete."
                        )
                    }
                }
            }

            _isConverting.value = false
            _selectedUris.value = emptyList()
            _selectedFilesMetadata.value = emptyList()
            _conversionProgresses.value = emptyMap()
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
        dismissCompressionMessage()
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
        dismissCompressionMessage()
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
                    val baseName = if (meta.name.contains('.')) meta.name.substring(0, meta.name.lastIndexOf('.')) else meta.name
                    val savedDest = withContext(Dispatchers.IO) {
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
                        // Trigger local file copy auto-savings
                        FileProcessor.autoSaveToDownloads(context, result.first)
                    }

                    // System Notification Dispatcher
                    val savedMessage = if (savedDest != null) "Saved to public Downloads/SwiftConvert." else "Saved to local space."
                    com.example.util.NotificationHelper.showNotification(
                        context,
                        "Compression Success",
                        "\"${meta.name}\" packed successfully. $savedMessage"
                    )
                    _compressionMessage.value = "Success: \"${meta.name}\" packed successfully. $savedMessage"
                    _compressionSuccess.value = true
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
                    com.example.util.NotificationHelper.showNotification(
                        context,
                        "Compression Failed",
                        "\"${meta.name}\" could not be compressed."
                    )
                    _compressionMessage.value = "Failed: \"${meta.name}\" could not be compressed."
                    _compressionSuccess.value = false
                }
            }

            _isCompressing.value = false
            _compressUris.value = emptyList()
            _compressFilesMetadata.value = emptyList()
            _compressionProgresses.value = emptyMap()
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

    // ==========================================
    // DEVELOPER CONTACT FORM STATE & LOGIC
    // ==========================================
    enum class ContactFormStatus {
        IDLE,
        VALIDATION_ERROR,
        SUBMITTING,
        SUCCESS,
        ERROR
    }

    private val _contactName = MutableStateFlow("")
    val contactName: StateFlow<String> = _contactName.asStateFlow()

    private val _contactEmail = MutableStateFlow("")
    val contactEmail: StateFlow<String> = _contactEmail.asStateFlow()

    private val _contactMessage = MutableStateFlow("")
    val contactMessage: StateFlow<String> = _contactMessage.asStateFlow()

    private val _contactStatus = MutableStateFlow(ContactFormStatus.IDLE)
    val contactStatus: StateFlow<ContactFormStatus> = _contactStatus.asStateFlow()

    private val _contactFormError = MutableStateFlow("")
    val contactFormError: StateFlow<String> = _contactFormError.asStateFlow()

    fun updateContactName(name: String) {
        _contactName.value = name
        if (_contactStatus.value == ContactFormStatus.VALIDATION_ERROR) {
            _contactStatus.value = ContactFormStatus.IDLE
        }
    }

    fun updateContactEmail(email: String) {
        _contactEmail.value = email
        if (_contactStatus.value == ContactFormStatus.VALIDATION_ERROR) {
            _contactStatus.value = ContactFormStatus.IDLE
        }
    }

    fun updateContactMessage(msg: String) {
        _contactMessage.value = msg
        if (_contactStatus.value == ContactFormStatus.VALIDATION_ERROR) {
            _contactStatus.value = ContactFormStatus.IDLE
        }
    }

    fun clearContactForm() {
        _contactName.value = ""
        _contactEmail.value = ""
        _contactMessage.value = ""
        _contactStatus.value = ContactFormStatus.IDLE
        _contactFormError.value = ""
    }

    fun submitContactForm() {
        val name = _contactName.value.trim()
        val email = _contactEmail.value.trim()
        val msg = _contactMessage.value.trim()

        if (name.isEmpty()) {
            _contactFormError.value = "Name cannot be blank"
            _contactStatus.value = ContactFormStatus.VALIDATION_ERROR
            return
        }

        if (email.isEmpty()) {
            _contactFormError.value = "Email cannot be blank"
            _contactStatus.value = ContactFormStatus.VALIDATION_ERROR
            return
        }

        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            _contactFormError.value = "Please enter a valid email address"
            _contactStatus.value = ContactFormStatus.VALIDATION_ERROR
            return
        }

        if (msg.isEmpty()) {
            _contactFormError.value = "Message cannot be blank"
            _contactStatus.value = ContactFormStatus.VALIDATION_ERROR
            return
        }

        _contactStatus.value = ContactFormStatus.SUBMITTING
        _contactFormError.value = ""

        viewModelScope.launch {
            try {
                val service = com.example.data.network.NetworkClient.web3FormsService
                val response = withContext(Dispatchers.IO) {
                    service.submitContactForm(
                        accessKey = "5d9fd1ad-b7e0-456e-b8cf-cb18afe74a03",
                        name = name,
                        email = email,
                        message = msg
                    )
                }

                if (response.isSuccessful) {
                    _contactStatus.value = ContactFormStatus.SUCCESS
                    // Keep form values temporarily or clear them based on elegant animation
                    _contactName.value = ""
                    _contactEmail.value = ""
                    _contactMessage.value = ""
                } else {
                    _contactFormError.value = "Server error code: ${response.code()}"
                    _contactStatus.value = ContactFormStatus.ERROR
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Web3Forms submission failed", e)
                _contactFormError.value = e.localizedMessage ?: "No active internet connection"
                _contactStatus.value = ContactFormStatus.ERROR
            }
        }
    }
}
