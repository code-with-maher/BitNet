package com.bitnet.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.bitnet.mobile.data.CompatibilityLevel
import com.bitnet.mobile.data.PendingImport
import com.bitnet.mobile.data.StoredModel
import com.bitnet.mobile.data.formatBytesArabic
import com.bitnet.mobile.data.formatMbArabic
import com.bitnet.mobile.ui.MainUiState
import com.bitnet.mobile.ui.theme.BitNetAmber
import com.bitnet.mobile.ui.theme.BitNetEmerald
import com.bitnet.mobile.ui.theme.BitNetRed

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
    onOpenChat: () -> Unit,
    onOpenRequirements: () -> Unit,
    onRefresh: () -> Unit
) {
    var showDirectPathDialog by remember { mutableStateOf(false) }
    var directPathInput by remember { mutableStateOf("") }
    var modelToDelete by remember { mutableStateOf<StoredModel?>(null) }

    val report = state.deviceReport

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Active Engine Hero Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (state.loadedModelInfo != null) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    }
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (state.loadedModelInfo != null) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Memory,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
                            )
                            Text(
                                text = if (state.loadedModelInfo != null) "النموذج محمّل وجاهز" else "محرك BitNet.cpp جاهز",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        if (report != null) {
                            StatusBadge(
                                text = if (report.isArm64) "ARM64" else report.primaryAbi,
                                level = if (report.isArm64) CompatibilityLevel.READY else CompatibilityLevel.UNSUPPORTED
                            )
                        }
                    }

                    val info = state.loadedModelInfo
                    if (state.isLoadingModel) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Text(
                                text = "جارٍ تحميل النموذج في الذاكرة وتهيئة KV Cache...",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    } else if (info != null) {
                        Text(
                            text = info.name.ifBlank { info.desc },
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                if (info.arch.isNotBlank()) append("المعمارية: ${info.arch} • ")
                                append("الحجم: ${formatBytesArabic(info.sizeBytes)} • ")
                                append("السياق: ${info.nCtx} • الخيوط: ${info.nThreads}")
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = onOpenChat,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("بدء المحادثة")
                            }
                            OutlinedButton(onClick = onUnloadModel) {
                                Icon(Icons.Rounded.StopCircle, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("تفريغ")
                            }
                        }
                    } else {
                        Text(
                            text = "اختر أي ملف نموذج بصيغة GGUF من جهازك (مثل BitNet-b1.58-2B-4T بنمط I2_S أو أي نموذج Qwen / Gemma / Llama القياسي).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (report != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MetricChip(
                                label = "RAM المتاحة",
                                value = formatMbArabic(report.availableRamMb),
                                modifier = Modifier.weight(1f)
                            )
                            MetricChip(
                                label = "التخزين الحر",
                                value = formatMbArabic(report.freeStorageMb),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Import Actions Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onPickGguf,
                    enabled = state.importProgress == null && !state.isLoadingModel,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 14.dp, horizontal = 12.dp)
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("اختيار ملف GGUF")
                }
                FilledTonalButton(
                    onClick = { showDirectPathDialog = true },
                    enabled = state.importProgress == null && !state.isLoadingModel,
                    contentPadding = PaddingValues(vertical = 14.dp, horizontal = 14.dp)
                ) {
                    Icon(Icons.Rounded.AddCircleOutline, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("مسار مباشر")
                }
            }
        }

        // Import Progress Banner
        state.importProgress?.let { prog ->
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "جارٍ استيراد: ${prog.fileName}",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = onCancelImport) {
                                Icon(Icons.Rounded.Close, contentDescription = "إلغاء الاستيراد")
                            }
                        }
                        if (prog.totalBytes > 0L) {
                            LinearProgressIndicator(
                                progress = { prog.fraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "${(prog.fraction * 100).toInt()}% • ${formatBytesArabic(prog.copiedBytes)} من ${formatBytesArabic(prog.totalBytes)}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "تم نسخ ${formatBytesArabic(prog.copiedBytes)}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }

        // Quick BitNet Basic Requirements Summary Card
        item {
            val ramOk = report != null && report.totalRamMb >= 3000L
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = "متطلبات نموذج BitNet الأساسي",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        StatusBadge(
                            text = if (ramOk) "متوافق" else "ذاكرة محدودة",
                            level = if (ramOk) CompatibilityLevel.READY else CompatibilityLevel.CAUTION
                        )
                    }
                    Text(
                        text = "• النموذج: BitNet-b1.58-2B-4T (صيغة GGUF / I2_S)\n" +
                            "• الذاكرة: 3 جيجابايت RAM كحد أدنى (موصى به 4+ جيجابايت)\n" +
                            "• التخزين: ~1.2 جيجابايت للنموذج (موصى به 2 جيجابايت حرة)\n" +
                            "• المعالج: ARM64 (arm64-v8a) مع NEON • ملاحظة: للعربية يُنصح أيضاً بنماذج Qwen أو Gemma بصيغة GGUF.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = onOpenRequirements) {
                        Text("عرض جميع المتطلبات وفحص الجهاز الكامل")
                    }
                }
            }
        }

        // Stored Models Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "النماذج المحفوظة (${state.storedModels.size})",
                    style = MaterialTheme.typography.titleMedium
                )
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "تحديث القائمة")
                }
            }
        }

        if (state.storedModels.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(36.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "لا توجد نماذج GGUF مستوردة بعد",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "اضغط «اختيار ملف GGUF» لاستيراد ملف نموذج من الهاتف، وسيقوم التطبيق بفحص ترويسته والتحقق من توافقه مع ذاكرة جهازك قبل النسخ.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                    availableRamMb = report?.totalRamMb ?: 0L,
                    onLoad = { onLoadModel(model) },
                    onUnload = onUnloadModel,
                    onDelete = { modelToDelete = model }
                )
            }
        }
    }

    // Pre-import GGUF verification dialog
    state.pendingImport?.let { pending ->
        ImportConfirmDialog(
            pending = pending,
            deviceTotalRamMb = report?.totalRamMb ?: 0L,
            ctxSize = state.config.contextSize,
            onConfirm = onConfirmImport,
            onDismiss = onDismissImport
        )
    }

    // Direct path input dialog
    if (showDirectPathDialog) {
        AlertDialog(
            onDismissRequest = { showDirectPathDialog = false },
            title = { Text("فتح نموذج من مسار مباشر") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "أدخل المسار الكامل لملف .gguf داخل مساحة مسموح بقراءتها:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = directPathInput,
                            onValueChange = { directPathInput = it },
                            placeholder = { Text("/sdcard/Download/ggml-model-i2_s.gguf") },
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
                    }
                ) {
                    Text("فحص وتحميل")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDirectPathDialog = false }) {
                    Text("إلغاء")
                }
            }
        )
    }

    // Delete confirmation
    modelToDelete?.let { model ->
        AlertDialog(
            onDismissRequest = { modelToDelete = null },
            title = { Text("حذف النموذج؟") },
            text = { Text("سيتم حذف «${model.fileName}» (${formatBytesArabic(model.sizeBytes)}) من تخزين التطبيق.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteModel(model)
                        modelToDelete = null
                    }
                ) {
                    Text("حذف")
                }
            },
            dismissButton = {
                TextButton(onClick = { modelToDelete = null }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
private fun StoredModelCard(
    model: StoredModel,
    ctxSize: Int,
    isLoaded: Boolean,
    isLoading: Boolean,
    availableRamMb: Long,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    onDelete: () -> Unit
) {
    val header = model.header
    val estRamMb = model.estimatedRamMb(ctxSize)
    val compatLevel = when {
        header == null || !header.isValid -> CompatibilityLevel.UNSUPPORTED
        header.isTlKernelRequired -> CompatibilityLevel.UNSUPPORTED
        availableRamMb > 0L && estRamMb > (availableRamMb * 0.85f) -> CompatibilityLevel.CAUTION
        else -> CompatibilityLevel.READY
    }

    Card(
        shape = RoundedCornerShape(18.dp),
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
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = model.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = model.fileName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusBadge(
                    text = header?.fileTypeLabel ?: "غير معروف",
                    level = compatLevel
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                MetricChip(label = "الحجم", value = formatBytesArabic(model.sizeBytes), modifier = Modifier.weight(1f))
                MetricChip(label = "RAM تقديري", value = formatMbArabic(estRamMb), modifier = Modifier.weight(1f))
            }

            if (header?.architecture?.isNotBlank() == true) {
                Text(
                    text = "المعمارية: ${header.architecture} • السياق الأصلي: ${header.contextLength.takeIf { it > 0 } ?: "غير محدد"} • قالب محادثة: ${if (header.hasChatTemplate) "متوفر" else "غير متوفر"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (header?.isTlKernelRequired == true) {
                Text(
                    text = "تنبيه: هذا الملف يعتمد على TL1/TL2؛ استخدم نسخة I2_S للعمل على هذا التطبيق.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BitNetAmber
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isLoaded) {
                    OutlinedButton(onClick = onUnload) {
                        Text("تفريغ من الذاكرة")
                    }
                } else {
                    Button(
                        onClick = onLoad,
                        enabled = !isLoading && (header?.isValid == true)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("تحميل النموذج")
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "حذف النموذج",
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
    val estRamMb = if (pending.sizeBytes > 0L) {
        (pending.sizeBytes / (1024L * 1024L)) + 450L + (ctxSize / 8L)
    } else {
        0L
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (h.isValid) "تأكيد استيراد ملف GGUF" else "ملف غير صالح") },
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
                            append("• إصدار GGUF: v${h.version}\n")
                            if (h.architecture.isNotBlank()) append("• المعمارية: ${h.architecture}\n")
                            append("• نوع التكميم: ${h.fileTypeLabel}\n")
                            if (pending.sizeBytes > 0L) append("• حجم الملف: ${formatBytesArabic(pending.sizeBytes)}\n")
                            if (h.contextLength > 0) append("• السياق المدعوم: ${h.contextLength}\n")
                            append("• قالب المحادثة: ${if (h.hasChatTemplate) "نعم" else "لا (سيُستخدم تنسيق افتراضي)"}\n")
                            if (estRamMb > 0L) append("• الذاكرة المقدرة: ~${formatMbArabic(estRamMb)}")
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (h.isTlKernelRequired) {
                        Text(
                            text = "تحذير: هذا النموذج بصيغة TL1/TL2 التي لا تعمل مباشرة بنواة I2_S المحمولة. يُنصح باستخدام نسخة I2_S.",
                            color = BitNetAmber,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else if (deviceTotalRamMb > 0L && estRamMb > deviceTotalRamMb * 0.85f) {
                        Text(
                            text = "تحذير: حجم الذاكرة المقدر قريب من أو يتجاوز ذاكرة RAM في جهازك (${formatMbArabic(deviceTotalRamMb)}). قد يحدث إغلاق تلقائي من النظام.",
                            color = BitNetAmber,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (h.isValid) {
                Button(onClick = { onConfirm(true) }) {
                    Text("استيراد وتحميل")
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (h.isValid) {
                    TextButton(onClick = { onConfirm(false) }) {
                        Text("استيراد فقط")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(if (h.isValid) "إلغاء" else "إغلاق")
                }
            }
        }
    )
}

@Composable
fun StatusBadge(text: String, level: CompatibilityLevel) {
    val (bg, fg, icon) = when (level) {
        CompatibilityLevel.READY -> Triple(BitNetEmerald.copy(alpha = 0.16f), BitNetEmerald, Icons.Rounded.CheckCircle)
        CompatibilityLevel.CAUTION -> Triple(BitNetAmber.copy(alpha = 0.16f), BitNetAmber, Icons.Rounded.WarningAmber)
        CompatibilityLevel.UNSUPPORTED -> Triple(BitNetRed.copy(alpha = 0.16f), BitNetRed, Icons.Rounded.WarningAmber)
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MetricChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
