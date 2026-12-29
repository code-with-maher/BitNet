package com.bitnet.mobile.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bitnet.mobile.data.BenchmarkResult
import com.bitnet.mobile.data.BitNetEngine
import com.bitnet.mobile.data.ChatMessage
import com.bitnet.mobile.data.DeviceInspector
import com.bitnet.mobile.data.DeviceReport
import com.bitnet.mobile.data.DownloadPhase
import com.bitnet.mobile.data.DownloadState
import com.bitnet.mobile.data.DownloadableModel
import com.bitnet.mobile.data.GenerationStats
import com.bitnet.mobile.data.InferenceConfig
import com.bitnet.mobile.data.LoadedModelInfo
import com.bitnet.mobile.data.MessageRole
import com.bitnet.mobile.data.ModelCatalog
import com.bitnet.mobile.data.ModelDownloader
import com.bitnet.mobile.data.ModelRepository
import com.bitnet.mobile.data.PendingImport
import com.bitnet.mobile.data.SettingsStore
import com.bitnet.mobile.data.SmartConfigTuner
import com.bitnet.mobile.data.SmartProfile
import com.bitnet.mobile.data.StoredModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

data class ImportProgress(
    val fileName: String,
    val fraction: Float,
    val copiedBytes: Long,
    val totalBytes: Long
)

data class MainUiState(
    val deviceReport: DeviceReport? = null,
    val smartProfile: SmartProfile? = null,
    val autoTuneEnabled: Boolean = true,
    val storedModels: List<StoredModel> = emptyList(),
    val partialDownloadBytes: Map<String, Long> = emptyMap(),
    val activeDownload: DownloadState? = null,
    val pendingImport: PendingImport? = null,
    val importProgress: ImportProgress? = null,
    val loadedModelPath: String? = null,
    val loadedModelInfo: LoadedModelInfo? = null,
    val isLoadingModel: Boolean = false,
    val isGenerating: Boolean = false,
    val isBenchmarking: Boolean = false,
    val config: InferenceConfig = InferenceConfig(),
    val messages: List<ChatMessage> = emptyList(),
    val lastStats: GenerationStats? = null,
    val benchmarkResult: BenchmarkResult? = null,
    val statusBanner: String? = null,
    val openChatEvent: Long = 0L,
    val darkTheme: Boolean = true,
    val useDynamicColor: Boolean = false
)

class BitNetViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ModelRepository(application)
    private val downloader = ModelDownloader(repository.modelsDir)
    private val settingsStore = SettingsStore(application)
    private val engine = BitNetEngine()
    private val messageIdGen = AtomicLong(1L)

    private val _uiState = MutableStateFlow(
        MainUiState(
            autoTuneEnabled = settingsStore.autoTuneEnabled,
            darkTheme = settingsStore.darkTheme,
            useDynamicColor = settingsStore.dynamicColor
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var importJob: Job? = null
    private var downloadJob: Job? = null
    private var generationJob: Job? = null

    init {
        refreshAll(reapplySmartConfig = true)
    }

    fun refreshAll(reapplySmartConfig: Boolean = false) {
        viewModelScope.launch {
            val report = DeviceInspector.inspect(getApplication())
            val profile = SmartConfigTuner.buildProfile(report, settingsStore.systemPrompt)
            val models = repository.listStoredModels()
            val partials = ModelCatalog.downloadableModels.associate { m ->
                m.id to downloader.partialBytesFor(m.fileName)
            }.filterValues { it > 0L }

            _uiState.update { state ->
                val nextConfig = when {
                    state.autoTuneEnabled && reapplySmartConfig -> profile.config
                    !state.autoTuneEnabled && reapplySmartConfig -> settingsStore.restoreManualConfig(profile.config)
                    else -> state.config
                }
                state.copy(
                    deviceReport = report,
                    smartProfile = profile,
                    storedModels = models,
                    partialDownloadBytes = partials,
                    config = nextConfig
                )
            }
        }
    }

    fun setAutoTuneEnabled(enabled: Boolean) {
        settingsStore.autoTuneEnabled = enabled
        val profile = _uiState.value.smartProfile
        val nextConfig = when {
            enabled && profile != null -> profile.config.copy(systemPrompt = _uiState.value.config.systemPrompt)
            !enabled -> settingsStore.restoreManualConfig(_uiState.value.config)
            else -> _uiState.value.config
        }
        _uiState.update { it.copy(autoTuneEnabled = enabled, config = nextConfig) }
        viewModelScope.launch { engine.updateSampler(nextConfig) }
        showMessage(
            if (enabled) "تم تفعيل الضبط الذكي المتوافق مع جهازك."
            else "تم تفعيل الضبط اليدوي للإعدادات."
        )
    }

    fun startOrResumeDownload(model: DownloadableModel, autoLoadAfter: Boolean = false) {
        if (_uiState.value.activeDownload != null || _uiState.value.importProgress != null) {
            showMessage("يوجد تنزيل أو استيراد قيد التنفيذ حالياً.")
            return
        }
        val report = _uiState.value.deviceReport
        if (report != null && !report.isArm64) {
            showMessage("تنبيه: هذا الجهاز ليس 64-بت (arm64-v8a) وقد لا يعمل النموذج عليه.")
        }

        val existing = downloader.partialBytesFor(model.fileName)
        _uiState.update {
            it.copy(
                activeDownload = DownloadState(
                    modelId = model.id,
                    fileName = model.fileName,
                    phase = DownloadPhase.DOWNLOADING,
                    downloadedBytes = existing,
                    totalBytes = model.sizeBytes
                )
            )
        }

        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            val result = downloader.download(model) { progress ->
                _uiState.update { it.copy(activeDownload = progress) }
            }
            _uiState.update { it.copy(activeDownload = null) }
            result.onSuccess { stored ->
                refreshAll(reapplySmartConfig = false)
                showMessage("اكتمل تنزيل «${model.title}».")
                if (autoLoadAfter) {
                    loadModel(stored)
                }
            }.onFailure { err ->
                refreshAll(reapplySmartConfig = false)
                showMessage(err.localizedMessage ?: "تعذّر إكمال التنزيل.")
            }
        }
    }

    fun pauseDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _uiState.update { it.copy(activeDownload = null) }
        refreshAll(reapplySmartConfig = false)
        showMessage("تم إيقاف التنزيل مؤقتاً. يمكنك الاستئناف في أي وقت.")
    }

    fun discardPartialDownload(model: DownloadableModel) {
        if (_uiState.value.activeDownload?.modelId == model.id) {
            downloadJob?.cancel()
            downloadJob = null
            _uiState.update { it.copy(activeDownload = null) }
        }
        downloader.deletePartial(model.fileName)
        refreshAll(reapplySmartConfig = false)
        showMessage("تم حذف التنزيل المؤقت.")
    }

    fun inspectSelectedUri(uri: Uri) {
        viewModelScope.launch {
            repository.inspectUriForImport(uri)
                .onSuccess { pending -> _uiState.update { it.copy(pendingImport = pending) } }
                .onFailure { err -> showMessage(err.localizedMessage ?: "تعذّر فحص الملف.") }
        }
    }

    fun dismissPendingImport() {
        _uiState.update { it.copy(pendingImport = null) }
    }

    fun confirmPendingImport(autoLoadAfter: Boolean) {
        val pending = _uiState.value.pendingImport ?: return
        _uiState.update {
            it.copy(
                pendingImport = null,
                importProgress = ImportProgress(pending.displayName, 0f, 0L, pending.sizeBytes)
            )
        }
        importJob?.cancel()
        importJob = viewModelScope.launch {
            val result = repository.importUriToAppStorage(pending) { frac, copied, total ->
                _uiState.update {
                    it.copy(importProgress = ImportProgress(pending.displayName, frac, copied, total))
                }
            }
            _uiState.update { it.copy(importProgress = null) }
            result.onSuccess { model ->
                refreshAll(reapplySmartConfig = false)
                showMessage("تمت إضافة «${model.displayName}».")
                if (autoLoadAfter) loadModel(model)
            }.onFailure { err ->
                showMessage(err.localizedMessage ?: "فشل استيراد ملف GGUF.")
            }
        }
    }

    fun cancelImport() {
        importJob?.cancel()
        importJob = null
        _uiState.update { it.copy(importProgress = null) }
        showMessage("تم إلغاء الاستيراد.")
    }

    fun loadFromDirectPath(path: String) {
        viewModelScope.launch {
            repository.inspectDirectPath(path)
                .onSuccess { model -> loadModel(model) }
                .onFailure { err -> showMessage(err.localizedMessage ?: "تعذّر فتح المسار.") }
        }
    }

    fun loadModel(model: StoredModel) {
        if (_uiState.value.isLoadingModel) return
        if (_uiState.value.isGenerating) stopGeneration()

        val state = _uiState.value
        val effectiveConfig = if (state.autoTuneEnabled) {
            SmartConfigTuner.tuneForModel(state.deviceReport, state.config, model)
        } else {
            state.config
        }

        _uiState.update { it.copy(isLoadingModel = true, config = effectiveConfig) }
        viewModelScope.launch {
            engine.loadModel(model.path, effectiveConfig)
                .onSuccess { info ->
                    val introNote = ChatMessage(
                        id = messageIdGen.getAndIncrement(),
                        role = MessageRole.SYSTEM_NOTE,
                        text = "تم تشغيل «${model.displayName}»"
                    )
                    _uiState.update {
                        it.copy(
                            isLoadingModel = false,
                            loadedModelPath = model.path,
                            loadedModelInfo = info,
                            messages = listOf(introNote),
                            lastStats = GenerationStats(ctxUsed = 0, ctxMax = info.nCtx),
                            openChatEvent = it.openChatEvent + 1L
                        )
                    }
                    refreshAll(reapplySmartConfig = false)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoadingModel = false) }
                    showMessage(err.localizedMessage ?: "تعذّر تشغيل النموذج.")
                }
        }
    }

    fun unloadModel() {
        if (_uiState.value.isGenerating) stopGeneration()
        viewModelScope.launch {
            engine.unload()
            _uiState.update {
                it.copy(
                    loadedModelPath = null,
                    loadedModelInfo = null,
                    lastStats = null,
                    benchmarkResult = null
                )
            }
            refreshAll(reapplySmartConfig = false)
            showMessage("تم إيقاف النموذج وتحرير الذاكرة.")
        }
    }

    fun deleteStoredModel(model: StoredModel) {
        viewModelScope.launch {
            if (_uiState.value.loadedModelPath == model.path) {
                engine.unload()
                _uiState.update {
                    it.copy(
                        loadedModelPath = null,
                        loadedModelInfo = null,
                        lastStats = null,
                        benchmarkResult = null
                    )
                }
            }
            val deleted = repository.deleteModel(model.path)
            if (deleted) {
                refreshAll(reapplySmartConfig = false)
                showMessage("تم حذف «${model.displayName}».")
            } else {
                showMessage("لا يمكن حذف ملف خارج تخزين التطبيق.")
            }
        }
    }

    fun sendMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || _uiState.value.isGenerating) return
        if (_uiState.value.loadedModelInfo == null) {
            showMessage("اختر نموذجاً أو نزّله أولاً لبدء المحادثة.")
            return
        }

        val userMsg = ChatMessage(
            id = messageIdGen.getAndIncrement(),
            role = MessageRole.USER,
            text = prompt
        )
        val assistantId = messageIdGen.getAndIncrement()
        val placeholder = ChatMessage(
            id = assistantId,
            role = MessageRole.ASSISTANT,
            text = "",
            isStreaming = true
        )

        _uiState.update {
            it.copy(
                isGenerating = true,
                messages = it.messages + userMsg + placeholder
            )
        }

        val config = _uiState.value.config
        generationJob = viewModelScope.launch {
            val acc = StringBuilder()
            val result = engine.generateResponse(prompt, config) { chunk ->
                acc.append(chunk)
                val snapshot = acc.toString()
                _uiState.update { state ->
                    state.copy(
                        messages = state.messages.map { m ->
                            if (m.id == assistantId) m.copy(text = snapshot, isStreaming = true) else m
                        }
                    )
                }
            }

            result.onSuccess { stats ->
                val finalText = acc.toString().ifBlank {
                    if (stats.stopped) "(تم إيقاف الرد)" else "(لم يُنتَج نص)"
                }
                _uiState.update { state ->
                    state.copy(
                        isGenerating = false,
                        lastStats = stats,
                        messages = state.messages.map { m ->
                            if (m.id == assistantId) {
                                m.copy(text = finalText, isStreaming = false, stats = stats)
                            } else {
                                m
                            }
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update { state ->
                    state.copy(
                        isGenerating = false,
                        messages = state.messages.map { m ->
                            if (m.id == assistantId) {
                                m.copy(
                                    text = "حدث خطأ أثناء التوليد: ${err.localizedMessage ?: "خطأ غير معروف"}",
                                    isStreaming = false
                                )
                            } else {
                                m
                            }
                        }
                    )
                }
            }
        }
    }

    fun stopGeneration() {
        engine.requestStop()
    }

    fun clearChat() {
        if (_uiState.value.isGenerating) stopGeneration()
        val cfg = _uiState.value.config
        viewModelScope.launch {
            val info = _uiState.value.loadedModelInfo
            if (info != null) engine.resetChat(cfg)
            _uiState.update {
                it.copy(
                    messages = if (info != null) {
                        listOf(
                            ChatMessage(
                                id = messageIdGen.getAndIncrement(),
                                role = MessageRole.SYSTEM_NOTE,
                                text = "محادثة جديدة"
                            )
                        )
                    } else emptyList(),
                    lastStats = info?.let { m -> GenerationStats(ctxUsed = 0, ctxMax = m.nCtx) }
                )
            }
        }
    }

    fun updateConfig(transform: (InferenceConfig) -> InferenceConfig) {
        val next = transform(_uiState.value.config)
        _uiState.update { it.copy(config = next) }
        if (!_uiState.value.autoTuneEnabled) {
            settingsStore.saveManualConfig(next)
        } else {
            settingsStore.systemPrompt = next.systemPrompt
        }
        viewModelScope.launch { engine.updateSampler(next) }
    }

    fun runBenchmark() {
        if (_uiState.value.isBenchmarking || _uiState.value.isGenerating) return
        if (_uiState.value.loadedModelInfo == null) {
            showMessage("شغّل نموذجاً أولاً لإجراء القياس.")
            return
        }
        _uiState.update { it.copy(isBenchmarking = true, benchmarkResult = null) }
        val threads = _uiState.value.config.threads
        viewModelScope.launch {
            engine.benchmark(64, 32, threads)
                .onSuccess { res -> _uiState.update { it.copy(isBenchmarking = false, benchmarkResult = res) } }
                .onFailure { err ->
                    _uiState.update { it.copy(isBenchmarking = false) }
                    showMessage(err.localizedMessage ?: "تعذّر إجراء الاختبار.")
                }
        }
    }

    fun toggleDarkTheme() {
        val next = !_uiState.value.darkTheme
        settingsStore.darkTheme = next
        _uiState.update { it.copy(darkTheme = next) }
    }

    fun toggleDynamicColor() {
        val next = !_uiState.value.useDynamicColor
        settingsStore.dynamicColor = next
        _uiState.update { it.copy(useDynamicColor = next) }
    }

    fun consumeStatusBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    private fun showMessage(msg: String) {
        _uiState.update { it.copy(statusBanner = msg) }
    }

    override fun onCleared() {
        downloadJob?.cancel()
        importJob?.cancel()
        engine.requestStop()
        engine.close()
        super.onCleared()
    }
}
