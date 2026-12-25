package com.bitnet.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.bitnet.mobile.data.CompatibilityLevel
import com.bitnet.mobile.data.ModelCatalog
import com.bitnet.mobile.data.ModelRequirementEntry
import com.bitnet.mobile.data.formatMbArabic
import com.bitnet.mobile.ui.MainUiState
import com.bitnet.mobile.ui.theme.BitNetAmber
import com.bitnet.mobile.ui.theme.BitNetEmerald
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RequirementsScreen(
    state: MainUiState,
    onRefresh: () -> Unit,
    onOpenModels: () -> Unit
) {
    val report = state.deviceReport
    val clipboard = LocalClipboardManager.current

    // Interactive RAM estimator state
    val paramOptions = listOf(0.6f, 1.0f, 2.4f, 3.3f, 7.0f, 8.0f)
    var selectedParamsB by remember { mutableStateOf(2.4f) }
    val quantOptions = listOf("I2_S" to 0.30f, "Q4_K_M" to 0.62f, "Q8_0" to 1.08f, "F16" to 2.0f)
    var selectedQuantIdx by remember { mutableIntStateOf(0) }
    val ctxOptions = listOf(1024, 2048, 4096, 8192)
    var selectedCtx by remember { mutableIntStateOf(2048) }

    val selectedQuant = quantOptions[selectedQuantIdx]
    val estModelMb = (selectedParamsB * selectedQuant.second * 1024f).toLong()
    val estKvMb = ((selectedCtx / 1024f) * (64f + selectedParamsB * 36f)).toLong()
    val estTotalRamMb = estModelMb + estKvMb + 380L
    val deviceRamMb = report?.totalRamMb ?: 0L
    val estimatorLevel = when {
        deviceRamMb <= 0L -> CompatibilityLevel.CAUTION
        estTotalRamMb <= deviceRamMb * 0.65f -> CompatibilityLevel.READY
        estTotalRamMb <= deviceRamMb * 0.90f -> CompatibilityLevel.CAUTION
        else -> CompatibilityLevel.UNSUPPORTED
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Live Device Report Card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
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
                                imageVector = Icons.Rounded.PhoneAndroid,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text("فحص توافق جهازك الحالي", style = MaterialTheme.typography.titleMedium)
                                if (report != null) {
                                    Text(
                                        text = report.deviceModel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "إعادة الفحص")
                        }
                    }

                    report?.checks?.forEachIndexed { idx, check ->
                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(check.title, style = MaterialTheme.typography.labelLarge)
                                StatusBadge(text = check.value, level = check.status)
                            }
                            Text(
                                text = check.detail,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Interactive RAM Estimator Card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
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
                            Icon(Icons.Rounded.Calculate, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Text("حاسبة متطلبات الذاكرة (RAM)", style = MaterialTheme.typography.titleMedium)
                        }
                        StatusBadge(
                            text = when (estimatorLevel) {
                                CompatibilityLevel.READY -> "يعمل بسلاسة"
                                CompatibilityLevel.CAUTION -> "على الحد"
                                CompatibilityLevel.UNSUPPORTED -> "RAM غير كافٍ"
                            },
                            level = estimatorLevel
                        )
                    }

                    Text("عدد المعاملات (Parameters):", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        paramOptions.forEach { p ->
                            val label = if (p < 1f) "${(p * 1000).toInt()}M" else String.format(Locale.US, "%.1fB", p).removeSuffix(".0B") + if (p == 1f || p == 7f || p == 8f) "B" else ""
                            FilterChip(
                                selected = selectedParamsB == p,
                                onClick = { selectedParamsB = p },
                                label = { Text(label) }
                            )
                        }
                    }

                    Text("نوع التكميم (Quantization):", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        quantOptions.forEachIndexed { idx, opt ->
                            FilterChip(
                                selected = selectedQuantIdx == idx,
                                onClick = { selectedQuantIdx = idx },
                                label = { Text(opt.first) }
                            )
                        }
                    }

                    Text("طول السياق (Context Size):", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ctxOptions.forEach { c ->
                            FilterChip(
                                selected = selectedCtx == c,
                                onClick = { selectedCtx = c },
                                label = { Text("$c") }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricChip("حجم الأوزان", formatMbArabic(estModelMb), Modifier.weight(1f))
                        MetricChip("KV Cache", formatMbArabic(estKvMb), Modifier.weight(1f))
                        MetricChip("الإجمالي", formatMbArabic(estTotalRamMb), Modifier.weight(1f))
                    }
                    if (deviceRamMb > 0L) {
                        Text(
                            text = "ذاكرة جهازك الإجمالية: ${formatMbArabic(deviceRamMb)} (مع ترك ~35% للنظام).",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Text(
                text = "متطلبات النماذج المدعومة (BitNet و GGUF)",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(ModelCatalog.entries) { entry ->
            ModelRequirementCard(entry = entry, deviceTotalRamMb = deviceRamMb)
        }

        // Supported Formats
        item {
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
                    Text("صيغ التكميم المدعومة", style = MaterialTheme.typography.titleMedium)
                    ModelCatalog.supportedFormats.forEach { item ->
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = BitNetEmerald,
                                modifier = Modifier.size(18.dp).padding(top = 2.dp)
                            )
                            Text(item, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        // Warnings / Unsupported Formats
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)),
                border = BorderStroke(1.dp, BitNetAmber.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("قيود وتنبيهات مهمة", style = MaterialTheme.typography.titleMedium, color = BitNetAmber)
                    ModelCatalog.unsupportedNotes.forEach { note ->
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = BitNetAmber,
                                modifier = Modifier.size(18.dp).padding(top = 2.dp)
                            )
                            Text(note, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        // Host Conversion Commands
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("تحضير نموذج BitNet الأساسي (على الحاسوب)", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "المتطلبات على الحاسوب للتحويل: Python ≥ 3.10، CMake ≥ 3.22، Clang ≥ 18، وحزمة requirements.txt في مستودع BitNet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ModelCatalog.conversionCommands.forEach { cmd ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = cmd,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .weight(1f)
                                            .horizontalScroll(rememberScrollState())
                                    )
                                }
                                IconButton(
                                    onClick = { clipboard.setText(AnnotatedString(cmd)) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.ContentCopy,
                                        contentDescription = "نسخ الأمر",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                    Button(
                        onClick = onOpenModels,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("العودة لاختيار ملف GGUF")
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelRequirementCard(
    entry: ModelRequirementEntry,
    deviceTotalRamMb: Long
) {
    val deviceRamGb = deviceTotalRamMb / 1024f
    val status = when {
        !entry.isSupportedOnArm -> CompatibilityLevel.UNSUPPORTED
        deviceTotalRamMb > 0L && deviceRamGb >= entry.recommendedRamGb -> CompatibilityLevel.READY
        deviceTotalRamMb > 0L && deviceRamGb >= entry.minRamGb -> CompatibilityLevel.CAUTION
        deviceTotalRamMb > 0L -> CompatibilityLevel.UNSUPPORTED
        else -> CompatibilityLevel.CAUTION
    }
    val statusLabel = when {
        !entry.isSupportedOnArm -> "قيود ARM"
        status == CompatibilityLevel.READY -> "مناسب لجهازك"
        status == CompatibilityLevel.CAUTION -> "يعمل بحذر"
        else -> "ذاكرة غير كافية"
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (entry.isBasicBitNet) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        ),
        border = BorderStroke(
            width = if (entry.isBasicBitNet) 1.5.dp else 1.dp,
            color = if (entry.isBasicBitNet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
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
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.category,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(entry.title, style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.width(8.dp))
                StatusBadge(text = statusLabel, level = status)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricChip("المعاملات", entry.params, Modifier.weight(1f))
                MetricChip("الذاكرة (RAM)", "${entry.minRamGb}–${entry.recommendedRamGb} GB", Modifier.weight(1f))
            }

            Text(
                text = "• الحجم التقريبي: ${entry.diskSize}\n" +
                    "• نواة ARM: ${entry.armKernel}\n" +
                    "• اللغة: ${entry.languagesNote}\n" +
                    "• ملاحظة: ${entry.notes}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
