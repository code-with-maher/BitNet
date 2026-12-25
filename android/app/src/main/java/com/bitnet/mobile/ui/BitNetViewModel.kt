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
import com.bitnet.mobile.data.GenerationStats
import com.bitnet.mobile.data.InferenceConfig
import com.bitnet.mobile.data.LoadedModelInfo
import com.bitnet.mobile.data.MessageRole
import com.bitnet.mobile.data.ModelRepository
import com.bitnet.mobile.data.PendingImport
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
    val storedModels: List<StoredModel> = emptyList(),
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
    val nativeSystemInfo: String = "جارٍ فحص المحرك...",
    val statusBanner: String? = null,
    val darkThemeOverride: Boolean = true,
    val useDynamicColor: Boolean = false
)

class BitNetViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ModelRepository(application)
    private val engine = BitNetEngine()
    private val messageIdGen = AtomicLong(1L)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var importJob: Job? = null
    private var generationJob: Job? = null

    init {
        refreshDeviceAndModels(applyRecommendedThreads = true)
        viewModelScope.launch {
            val info = engine.systemInfo()
            _uiState.update { it.copy(nativeSystemInfo = info) }
        }
    }

    fun refreshDeviceAndModels(applyRecommendedThreads: Boolean = false) {
        viewModelScope.launch {
            val report = DeviceInspector.inspect(getApplication())
            val models = repository.listStoredModels()
            _uiState.update { state ->
                val updatedConfig = if (applyRecommendedThreads) {
                    state.config.copy(threads = report.recommendedThreads)
                } else {
                    state.config
                }
                state.copy(
                    deviceReport = report,
                    storedModels = models,
                    config = updatedConfig
                )
            }
        }
    }

    fun inspectSelectedUri(uri: Uri) {
        viewModelScope.launch {
            repository.inspectUriForImport(uri)
                .onSuccess { pending ->
                    _uiState.update { it.copy(pendingImport = pending) }
                }
                .onFailure { err ->
                    showMessage("تعذّر فحص الملف: ${err.localizedMessage ?: "خطأ غير معروف"}")
                }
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
                    it.copy(
                        importProgress = ImportProgress(pending.displayName, frac, copied, total)
                    )
                }
            }
            _uiState.update { it.copy(importProgress = null) }
            result.onSuccess { model ->
                val models = repository.listStoredModels()
                _uiState.update { it.copy(storedModels = models) }
                showMessage("تم استيراد النموذج بنجاح: ${model.displayName}")
                if (autoLoadAfter) {
                    loadModel(model)
                }
            }.onFailure { err ->
                showMessage(err.localizedMessage ?: "فشل استيراد ملف GGUF.")
            }
        }
    }

    fun cancelImport() {
        importJob?.cancel()
        importJob = null
        _uiState.update { it.copy(importProgress = null) }
        showMessage("تم إلغاء الاستيراد وحذف الملف المؤقت.")
    }

    fun loadFromDirectPath(path: String) {
        viewModelScope.launch {
            repository.inspectDirectPath(path)
                .onSuccess { model ->
                    loadModel(model)
                }
                .onFailure { err ->
                    showMessage(err.localizedMessage ?: "تعذّر فتح المسار المحدد.")
                }
        }
    }

    fun loadModel(model: StoredModel) {
        if (_uiState.value.isLoadingModel) return
        if (_uiState.value.isGenerating) stopGeneration()
        val report = _uiState.value.deviceReport
        if (report != null && !report.isArm64) {
            showMessage("تنبيه: هذا الجهاز ليس arm64-v8a؛ قد يفشل تحميل المكتبة الأصلية.")
        }

        _uiState.update { it.copy(isLoadingModel = true) }
        val config = _uiState.value.config
        viewModelScope.launch {
            engine.loadModel(model.path, config)
                .onSuccess { info ->
                    val introNote = ChatMessage(
                        id = messageIdGen.getAndIncrement(),
                        role = MessageRole.SYSTEM_NOTE,
                        text = buildString {
                            append("تم تحميل «${info.name.ifBlank { model.displayName }}»")
                            if (info.arch.isNotBlank()) append(" • المعمارية: ${info.arch}")
                            append(" • السياق: ${info.nCtx} • الخيوط: ${info.nThreads}")
                        }
                    )
                    _uiState.update {
                        it.copy(
                            isLoadingModel = false,
                            loadedModelPath = model.path,
                            loadedModelInfo = info,
                            messages = listOf(introNote),
                            lastStats = GenerationStats(ctxUsed = 0, ctxMax = info.nCtx)
                        )
                    }
                    refreshDeviceAndModels()
                    showMessage("النموذج جاهز الآن للمحادثة.")
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoadingModel = false) }
                    showMessage(err.localizedMessage ?: "فشل تحميل النموذج.")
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
                    lastStats = null
                )
            }
            refreshDeviceAndModels()
            showMessage("تم تفريغ النموذج وتحرير الذاكرة.")
        }
    }

    fun deleteStoredModel(model: StoredModel) {
        viewModelScope.launch {
            if (_uiState.value.loadedModelPath == model.path) {
                engine.unload()
                _uiState.update {
                    it.copy(loadedModelPath = null, loadedModelInfo = null, lastStats = null)
                }
            }
            val deleted = repository.deleteModel(model.path)
            if (deleted) {
                refreshDeviceAndModels()
                showMessage("تم حذف ${model.fileName} وتحرير المساحة.")
            } else {
                showMessage("لا يمكن حذف ملف خارج تخزين التطبيق.")
            }
        }
    }

    fun sendMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || _uiState.value.isGenerating) return
        if (_uiState.value.loadedModelInfo == null) {
            showMessage("يرجى اختيار وتحميل نموذج GGUF أولاً من تبويب «النماذج».")
            return
        }

        val userMsg = ChatMessage(
            id = messageIdGen.getAndIncrement(),
            role = MessageRole.USER,
            text = prompt
        )
        val assistantId = messageIdGen.getAndIncrement()
        val assistantPlaceholder = ChatMessage(
            id = assistantId,
            role = MessageRole.ASSISTANT,
            text = "",
            isStreaming = true
        )

        _uiState.update {
            it.copy(
                isGenerating = true,
                messages = it.messages + userMsg + assistantPlaceholder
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
                    if (stats.stopped) "(تم إيقاف التوليد)" else "(لم يُنتَج أي نص)"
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
                                    text = "خطأ أثناء التوليد: ${err.localizedMessage ?: "خطأ غير معروف"}",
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
            if (info != null) {
                engine.resetChat(cfg)
            }
            _uiState.update {
                it.copy(
                    messages = if (info != null) {
                        listOf(
                            ChatMessage(
                                id = messageIdGen.getAndIncrement(),
                                role = MessageRole.SYSTEM_NOTE,
                                text = "تم مسح المحادثة وإعادة تهيئة الذاكرة المؤقتة (KV Cache)."
                            )
                        )
                    } else {
                        emptyList()
                    },
                    lastStats = info?.let { m -> GenerationStats(ctxUsed = 0, ctxMax = m.nCtx) }
                )
            }
        }
    }

    fun updateConfig(transform: (InferenceConfig) -> InferenceConfig) {
        val next = transform(_uiState.value.config)
        _uiState.update { it.copy(config = next) }
        viewModelScope.launch {
            engine.updateSampler(next)
        }
    }

    fun applyPreset(preset: String) {
        val cores = _uiState.value.deviceReport?.recommendedThreads ?: 4
        when (preset) {
            "fast" -> updateConfig {
                it.copy(
                    contextSize = 1024,
                    threads = cores,
                    batchSize = 128,
                    maxTokens = 160,
                    temperature = 0.6f,
                    topP = 0.85f,
                    topK = 32,
                    repeatPenalty = 1.1f
                )
            }
            "balanced" -> updateConfig {
                it.copy(
                    contextSize = 2048,
                    threads = cores,
                    batchSize = 256,
                    maxTokens = 256,
                    temperature = 0.7f,
                    topP = 0.9f,
                    topK = 40,
                    repeatPenalty = 1.1f
                )
            }
            "precise" -> updateConfig {
                it.copy(
                    contextSize = 2048,
                    threads = cores,
                    batchSize = 256,
                    maxTokens = 384,
                    temperature = 0.2f,
                    topP = 0.8f,
                    topK = 20,
                    repeatPenalty = 1.05f
                )
            }
        }
        showMessage("تم تطبيق الإعدادات المسبقة. أعد تحميل النموذج لتطبيق السياق والخيوط.")
    }

    fun runBenchmark(nPrompt: Int = 64, nGen: Int = 32) {
        if (_uiState.value.isBenchmarking || _uiState.value.isGenerating) return
        if (_uiState.value.loadedModelInfo == null) {
            showMessage("يرجى تحميل نموذج أولاً قبل تشغيل اختبار الأداء.")
            return
        }
        _uiState.update { it.copy(isBenchmarking = true, benchmarkResult = null) }
        val threads = _uiState.value.config.threads
        viewModelScope.launch {
            engine.benchmark(nPrompt, nGen, threads)
                .onSuccess { res ->
                    _uiState.update { it.copy(isBenchmarking = false, benchmarkResult = res) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isBenchmarking = false) }
                    showMessage(err.localizedMessage ?: "فشل اختبار الأداء.")
                }
        }
    }

    fun toggleDarkTheme() {
        _uiState.update { it.copy(darkThemeOverride = !it.darkThemeOverride) }
    }

    fun toggleDynamicColor() {
        _uiState.update { it.copy(useDynamicColor = !it.useDynamicColor) }
    }

    fun consumeStatusBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    private fun showMessage(msg: String) {
        _uiState.update { it.copy(statusBanner = msg) }
    }

    override fun onCleared() {
        engine.requestStop()
        engine.close()
        super.onCleared()
    }
}
