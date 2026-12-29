package com.bitnet.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.bitnet.mobile.data.CompatibilityLevel
import com.bitnet.mobile.data.DownloadPhase
import com.bitnet.mobile.data.DownloadState
import com.bitnet.mobile.data.DownloadableModel
import com.bitnet.mobile.data.ModelCatalog
import com.bitnet.mobile.data.PendingImport
import com.bitnet.mobile.data.SmartConfigTuner
import com.bitnet.mobile.data.StoredModel
import com.bitnet.mobile.data.formatBytesArabic
import com.bitnet.mobile.data.formatMbArabic
import com.bitnet.mobile.data.formatSpeedArabic
import com.bitnet.mobile.ui.MainUiState
import com.bitnet.mobile.ui.components.AppIcons
import com.bitnet.mobile.ui.theme.LocalStatusColors

@Composable
fun ModelsScreen(
    state: MainUiState,
    onPickGguf: () -> Unit,
    onConfirmImport: (Boolean) -> Unit,
    onDismissImport: () -> Unit,
    onCancelImport: () -> Unit,
    onLoadDirectPath: (String) -> Unit,
    onLoadModel: (StoredModel) -> Unit,
    onUnloadModel: () -> Unit,
    onDeleteModel: (StoredModel) -> Unit,
    onStartDownload: (DownloadableModel) -> Unit,
    onPauseDownload: () -> Unit,
    onDiscardPartial: (DownloadableModel) -> Unit,
    onOpenChat: () -> Unit,
    onRefresh: () -> Unit
) {
    var selectedSegment by rememberSaveable { mutableIntStateOf(if (state.storedModels.isEmpty()) 1 else 0) }
    var showDirectPathDialog by remember { mutableStateOf(false) }
    var directPathInput by remember { mutableStateOf("") }
    var modelToDelete by remember { mutableStateOf<StoredModel?>(null) }

    val report = state.deviceReport
    val recommendedId = state.smartProfile?.recommendedModelId
    val sortedCatalog = remember(report, recommendedId) {
        ModelCatalog.downloadableModels.sortedWith(
            compareBy<DownloadableModel> {
                when {
                    it.id == recommendedId -> 0
                    it.isOfficialBitNet -> 1
                    else -> 2
                }
            }.thenBy {
                SmartConfigTuner.evaluateCompatibility(it, report).ordinal
            }.thenBy { it.sizeBytes }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Active or loading model banner (only when relevant)
        if (state.isLoadingModel || state.loadedModelInfo != null) {
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (state.isLoadingModel) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                Text(
                                    text = "جارٍ تجهيز النموذج للمحادثة...",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        } else {
                            val info = state.loadedModelInfo
                            if (info != null) {
                                Text(
                                    text = info.name.ifBlank { info.desc },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = onOpenChat,
                                        modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)
                                    ) {
                                        Icon(AppIcons.ChatBubbleFilled, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("متابعة المحادثة")
                                    }
                                    OutlinedButton(
                                        onClick = onUnloadModel,
                                        modifier = Modifier.sizeIn(minHeight = 48.dp)
                                    ) {
                                        Icon(AppIcons.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("إيقاف")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Active local file import progress
        state.importProgress?.let { prog ->
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "جارٍ استيراد: ${prog.fileName}",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = onCancelImport,
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            ) {
                                Icon(AppIcons.Close, contentDescription = "إلغاء الاستيراد")
                            }
                        }
                        if (prog.totalBytes > 0L) {
                            LinearProgressIndicator(progress = { prog.fraction }, modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "${(prog.fraction * 100).toInt()}% • ${formatBytesArabic(prog.copiedBytes)} من ${formatBytesArabic(prog.totalBytes)}",
                                style = MaterialTheme.typography.labelMedium
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }

        // Clean segmented pill switcher
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedSegment == 0,
                    onClick = { selectedSegment = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    modifier = Modifier.sizeIn(minHeight = 48.dp)
                ) {
                    Text("نماذجي (${state.storedModels.size})")
                }
                SegmentedButton(
                    selected = selectedSegment == 1,
                    onClick = { selectedSegment = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    modifier = Modifier.sizeIn(minHeight = 48.dp)
                ) {
                    Text("تنزيل بنقرة")
                }
            }
        }

        if (selectedSegment == 0) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onPickGguf,
                        enabled = state.importProgress == null && state.activeDownload == null && !state.isLoadingModel,
                        modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)
                    ) {
                        Icon(AppIcons.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("ملف من الجهاز")
                    }
                    FilledTonalButton(
                        onClick = { showDirectPathDialog = true },
                        enabled = state.importProgress == null && !state.isLoadingModel,
                        modifier = Modifier.sizeIn(minHeight = 48.dp)
                    ) {
                        Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("مسار")
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(AppIcons.Refresh, contentDescription = "تحديث النماذج")
                    }
                }
            }

            if (state.storedModels.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Download,
                                contentDescription = null,
                                modifier = Modifier.size(34.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text("لا توجد نماذج محفوظة", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "نزّل النموذج الأنسب لجهازك بنقرة واحدة وسيبدأ التشغيل تلقائياً.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val rec = sortedCatalog.firstOrNull()
                            if (rec != null) {
                                Button(
                                    onClick = {
                                        selectedSegment = 1
                                        onStartDownload(rec)
                                    },
                                    enabled = state.activeDownload == null,
                                    modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)
                                ) {
                                    Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("تنزيل وتشغيل ${rec.title}")
                                }
                            }
                        }
                    }
                }
            } else {
                items(state.storedModels, key = { it.path }) { model ->
                    StoredModelCard(
                        model = model,
                        ctxSize = state.config.contextSize,
                        isLoaded = state.loadedModelPath == model.path,
                        isLoading = state.isLoadingModel,
                        totalRamMb = report?.totalRamMb ?: 0L,
                        onLoad = { onLoadModel(model) },
                        onUnload = onUnloadModel,
                        onDelete = { modelToDelete = model }
                    )
                }
            }
        } else {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeading("جاهزة للتشغيل الفوري")
                    if (report != null) {
                        MetaPill("متاح ${formatMbArabic(report.freeStorageMb)}")
                    }
                }
            }

            items(sortedCatalog, key = { it.id }) { catalogModel ->
                val storedMatch = state.storedModels.firstOrNull {
                    it.fileName.equals(catalogModel.fileName, ignoreCase = true)
                }
                val partialBytes = state.partialDownloadBytes[catalogModel.id] ?: 0L
                val activeDownload = state.activeDownload?.takeIf { it.modelId == catalogModel.id }
                val compat = SmartConfigTuner.evaluateCompatibility(catalogModel, report)
                val isRecommended = catalogModel.id == recommendedId && compat == CompatibilityLevel.READY

                DownloadableModelCard(
                    model = catalogModel,
                    compatLevel = compat,
                    isRecommended = isRecommended,
                    storedModel = storedMatch,
                    isLoaded = storedMatch != null && state.loadedModelPath == storedMatch.path,
                    isLoadingModel = state.isLoadingModel,
                    isAnotherDownloadActive = state.activeDownload != null && activeDownload == null,
                    activeDownload = activeDownload,
                    partialBytes = partialBytes,
                    onDownloadAndRun = { onStartDownload(catalogModel) },
                    onPause = onPauseDownload,
                    onDiscardPartial = { onDiscardPartial(catalogModel) },
                    onLoad = { storedMatch?.let(onLoadModel) },
                    onOpenChat = onOpenChat
                )
            }
        }
    }

    state.pendingImport?.let { pending ->
        ImportConfirmDialog(
            pending = pending,
            deviceTotalRamMb = report?.totalRamMb ?: 0L,
            ctxSize = state.config.contextSize,
            onConfirm = onConfirmImport,
            onDismiss = onDismissImport
        )
    }

    if (showDirectPathDialog) {
        AlertDialog(
            onDismissRequest = { showDirectPathDialog = false },
            title = { Text("فتح ملف من مسار") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "أدخل مسار ملف GGUF:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = directPathInput,
                            onValueChange = { directPathInput = it },
                            placeholder = { Text("/sdcard/Download/model.gguf") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDirectPathDialog = false
                        onLoadDirectPath(directPathInput)
                    },
                    modifier = Modifier.sizeIn(minHeight = 48.dp)
                ) {
                    Text("فحص وتشغيل")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDirectPathDialog = false },
                    modifier = Modifier.sizeIn(minHeight = 48.dp)
                ) {
                    Text("إلغاء")
                }
            }
        )
    }

    modelToDelete?.let { model ->
        AlertDialog(
            onDismissRequest = { modelToDelete = null },
            title = { Text("حذف النموذج؟") },
            text = { Text("سيتم حذف «${model.displayName}» (${formatBytesArabic(model.sizeBytes)}).") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteModel(model)
                        modelToDelete = null
                    },
                    modifier = Modifier.sizeIn(minHeight = 48.dp)
                ) {
                    Text("حذف")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { modelToDelete = null },
                    modifier = Modifier.sizeIn(minHeight = 48.dp)
                ) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadableModelCard(
    model: DownloadableModel,
    compatLevel: CompatibilityLevel,
    isRecommended: Boolean,
    storedModel: StoredModel?,
    isLoaded: Boolean,
    isLoadingModel: Boolean,
    isAnotherDownloadActive: Boolean,
    activeDownload: DownloadState?,
    partialBytes: Long,
    onDownloadAndRun: () -> Unit,
    onPause: () -> Unit,
    onDiscardPartial: () -> Unit,
    onLoad: () -> Unit,
    onOpenChat: () -> Unit
) {
    val statusColors = LocalStatusColors.current

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isRecommended || isLoaded) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        ),
        border = BorderStroke(
            width = if (isRecommended || isLoaded) 1.5.dp else 1.dp,
            color = if (isRecommended || isLoaded) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = model.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = model.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusBadge(
                        text = if (isRecommended) "الأنسب لجهازك" else SmartConfigTuner.compatibilityLabel(compatLevel),
                        level = compatLevel
                    )
                    MetaPill(formatBytesArabic(model.sizeBytes))
                    if (model.supportsArabicWell) {
                        MetaPill("عربي ممتاز")
                    }
                }
            }

            if (activeDownload != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (activeDownload.phase == DownloadPhase.VERIFYING) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "جارٍ التحقق والتشغيل التلقائي...",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { activeDownload.fraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                        val speed = formatSpeedArabic(activeDownload.speedBytesPerSec)
                        Text(
                            text = buildString {
                                append("${(activeDownload.fraction * 100).toInt()}% • ")
                                append("${formatBytesArabic(activeDownload.downloadedBytes)} / ${formatBytesArabic(activeDownload.totalBytes)}")
                                if (speed.isNotEmpty()) append(" • $speed")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onPause,
                            modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)
                        ) {
                            Icon(AppIcons.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("إيقاف مؤقت")
                        }
                        IconButton(
                            onClick = onDiscardPartial,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                AppIcons.Close,
                                contentDescription = "إلغاء وحذف التنزيل المؤقت",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            } else if (storedModel != null) {
                Button(
                    onClick = if (isLoaded) onOpenChat else onLoad,
                    enabled = !isLoadingModel,
                    modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)
                ) {
                    Icon(
                        imageVector = if (isLoaded) AppIcons.ChatBubbleFilled else AppIcons.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (isLoaded) "متابعة المحادثة" else "تشغيل")
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val btnText = when {
                        partialBytes > 0L -> "استئناف وتشغيل"
                        else -> "تنزيل وتشغيل"
                    }
                    Button(
                        onClick = onDownloadAndRun,
                        enabled = !isAnotherDownloadActive,
                        modifier = Modifier.weight(1f).sizeIn(minHeight = 48.dp)
                    ) {
                        Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(btnText)
                    }
                    if (partialBytes > 0L) {
                        IconButton(
                            onClick = onDiscardPartial,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(
                                AppIcons.Delete,
                                contentDescription = "حذف الجزء المحمّل",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                if (compatLevel == CompatibilityLevel.UNSUPPORTED) {
                    Text(
                        text = "يتطلب ذاكرة RAM لا تقل عن ${formatMbArabic(model.minRamMb)}.",
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColors.cautionFg
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoredModelCard(
    model: StoredModel,
    ctxSize: Int,
    isLoaded: Boolean,
    isLoading: Boolean,
    totalRamMb: Long,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    onDelete: () -> Unit
) {
    val header = model.header
    val estRamMb = model.estimatedRamMb(ctxSize)
    val compatLevel = when {
        header == null || !header.isValid -> CompatibilityLevel.UNSUPPORTED
        header.isTlKernelRequired -> CompatibilityLevel.UNSUPPORTED
        totalRamMb > 0L && estRamMb > (totalRamMb * 0.85f) -> CompatibilityLevel.CAUTION
        else -> CompatibilityLevel.READY
    }
    val statusColors = LocalStatusColors.current

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            width = if (isLoaded) 1.5.dp else 1.dp,
            color = if (isLoaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = model.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusBadge(
                        text = if (isLoaded) "يعمل الآن" else when (compatLevel) {
                            CompatibilityLevel.READY -> "جاهز"
                            CompatibilityLevel.CAUTION -> "ذاكرة قريبة من الحد"
                            CompatibilityLevel.UNSUPPORTED -> "غير مدعوم"
                        },
                        level = if (isLoaded) CompatibilityLevel.READY else compatLevel
                    )
                    MetaPill(formatBytesArabic(model.sizeBytes))
                }
            }

            if (header?.isTlKernelRequired == true) {
                Text(
                    text = "صيغة TL1/TL2 غير مدعومة مباشرة. استخدم نسخة I2_S.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = statusColors.cautionFg
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isLoaded) {
                    OutlinedButton(
                        onClick = onUnload,
                        modifier = Modifier.sizeIn(minHeight = 48.dp)
                    ) {
                        Text("إيقاف")
                    }
                } else {
                    Button(
                        onClick = onLoad,
                        enabled = !isLoading && (header?.isValid == true) && !header.isTlKernelRequired,
                        modifier = Modifier.sizeIn(minHeight = 48.dp)
                    ) {
                        Icon(AppIcons.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تشغيل")
                    }
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics { contentDescription = "حذف ${model.displayName}" }
                ) {
                    Icon(
                        imageVector = AppIcons.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportConfirmDialog(
    pending: PendingImport,
    deviceTotalRamMb: Long,
    ctxSize: Int,
    onConfirm: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val h = pending.header
    val statusColors = LocalStatusColors.current
    val estRamMb = if (pending.sizeBytes > 0L) {
        (pending.sizeBytes / (1024L * 1024L)) + 450L + (ctxSize / 8L)
    } else 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (h.isValid) "إضافة نموذج" else "ملف غير صالح") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(pending.displayName, fontWeight = FontWeight.SemiBold)
                if (!h.isValid) {
                    Text(
                        text = h.errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    Text(
                        text = buildString {
                            if (pending.sizeBytes > 0L) append("الحجم: ${formatBytesArabic(pending.sizeBytes)}\n")
                            if (estRamMb > 0L) append("الذاكرة المتوقعة: ~${formatMbArabic(estRamMb)}")
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (h.isTlKernelRequired) {
                        Text(
                            text = "هذا النموذج يتطلب نواة TL1/TL2 غير مدعومة. استخدم نسخة I2_S.",
                            color = statusColors.cautionFg,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else if (deviceTotalRamMb > 0L && estRamMb > deviceTotalRamMb * 0.85f) {
                        Text(
                            text = "قد يكون ثقيلاً على ذاكرة جهازك (${formatMbArabic(deviceTotalRamMb)}).",
                            color = statusColors.cautionFg,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (h.isValid && !h.isTlKernelRequired) {
                Button(
                    onClick = { onConfirm(true) },
                    modifier = Modifier.sizeIn(minHeight = 48.dp)
                ) {
                    Text("إضافة وتشغيل")
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (h.isValid && !h.isTlKernelRequired) {
                    TextButton(
                        onClick = { onConfirm(false) },
                        modifier = Modifier.sizeIn(minHeight = 48.dp)
                    ) {
                        Text("إضافة فقط")
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.sizeIn(minHeight = 48.dp)
                ) {
                    Text(if (h.isValid) "إلغاء" else "إغلاق")
                }
            }
        }
    )
}
