package com.bitnet.mobile.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.bitnet.mobile.BuildConfig
import com.bitnet.mobile.data.CompatibilityLevel
import com.bitnet.mobile.data.InferenceConfig
import com.bitnet.mobile.data.formatMbArabic
import com.bitnet.mobile.ui.MainUiState
import com.bitnet.mobile.ui.components.AppIcons
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: MainUiState,
    onSetAutoTune: (Boolean) -> Unit,
    onUpdateConfig: ((InferenceConfig) -> InferenceConfig) -> Unit,
    onRunBenchmark: () -> Unit,
    onToggleDarkTheme: () -> Unit,
    onToggleDynamicColor: () -> Unit
) {
    val cfg = state.config
    val report = state.deviceReport
    val profile = state.smartProfile
    val maxCores = (report?.cpuCores ?: 8).coerceAtLeast(2)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (report != null) {
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SectionHeading("جهازك")
                            StatusBadge(
                                text = if (report.isArm64) "متوافق" else "غير مدعوم",
                                level = if (report.isArm64) CompatibilityLevel.READY else CompatibilityLevel.UNSUPPORTED
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MetricChip(
                                label = "الذاكرة",
                                value = formatMbArabic(report.totalRamMb),
                                modifier = Modifier.weight(1f)
                            )
                            MetricChip(
                                label = "المساحة",
                                value = formatMbArabic(report.freeStorageMb),
                                modifier = Modifier.weight(1f)
                            )
                            MetricChip(
                                label = "الفئة",
                                value = profile?.tier?.labelAr ?: "—",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(AppIcons.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        SectionHeading("الأداء الذكي")
                    }

                    AccessibleSwitchRow(
                        title = "الضبط التلقائي للجهاز",
                        subtitle = profile?.summaryAr ?: "يختار أفضل إعدادات تلقائياً.",
                        checked = state.autoTuneEnabled,
                        onCheckedChange = onSetAutoTune
                    )

                    if (state.autoTuneEnabled && profile != null) {
                        Text(
                            text = profile.reasonAr,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = !state.autoTuneEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            StatefulLabeledSlider(
                                title = "عدد الخيوط",
                                valueText = "${cfg.threads}",
                                value = cfg.threads.toFloat(),
                                range = 1f..maxCores.toFloat(),
                                steps = (maxCores - 2).coerceAtLeast(0),
                                onValueChange = { v -> onUpdateConfig { it.copy(threads = v.roundToInt()) } }
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("طول السياق", style = MaterialTheme.typography.labelLarge)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(512, 1024, 2048, 4096, 8192).forEach { ctx ->
                                        FilterChip(
                                            selected = cfg.contextSize == ctx,
                                            onClick = { onUpdateConfig { it.copy(contextSize = ctx) } },
                                            label = { Text("$ctx") },
                                            modifier = Modifier.sizeIn(minHeight = 48.dp)
                                        )
                                    }
                                }
                            }

                            StatefulLabeledSlider(
                                title = "أقصى طول للرد",
                                valueText = "${cfg.maxTokens}",
                                value = cfg.maxTokens.toFloat(),
                                range = 64f..1024f,
                                steps = 14,
                                onValueChange = { v -> onUpdateConfig { it.copy(maxTokens = (v / 64f).roundToInt() * 64) } }
                            )

                            StatefulLabeledSlider(
                                title = "تنوع الإجابات",
                                valueText = String.format(Locale.US, "%.2f", cfg.temperature),
                                value = cfg.temperature,
                                range = 0.0f..1.5f,
                                steps = 29,
                                onValueChange = { v -> onUpdateConfig { it.copy(temperature = (v * 20f).roundToInt() / 20f) } }
                            )

                            AccessibleSwitchRow(
                                title = "تحميل اقتصادي للذاكرة",
                                subtitle = "يقلل استهلاك RAM عند فتح النماذج.",
                                checked = cfg.useMmap,
                                onCheckedChange = { c -> onUpdateConfig { it.copy(useMmap = c) } }
                            )

                            AccessibleSwitchRow(
                                title = "تنسيق المحادثة التلقائي",
                                subtitle = "يستخدم قالب النموذج إن توفّر.",
                                checked = cfg.useChatTemplate,
                                onCheckedChange = { c -> onUpdateConfig { it.copy(useChatTemplate = c) } }
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    OutlinedTextField(
                        value = cfg.systemPrompt,
                        onValueChange = { sp -> onUpdateConfig { it.copy(systemPrompt = sp) } },
                        label = { Text("توجيه المساعد") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4
                    )
                }
            }
        }

        if (state.loadedModelInfo != null) {
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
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
                            Icon(AppIcons.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            SectionHeading("قياس السرعة")
                        }
                        Button(
                            onClick = onRunBenchmark,
                            enabled = !state.isBenchmarking && !state.isGenerating,
                            modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)
                        ) {
                            if (state.isBenchmarking) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("جارٍ القياس...")
                            } else {
                                Text("اختبار سرعة النموذج الحالي")
                            }
                        }

                        state.benchmarkResult?.let { res ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { liveRegion = LiveRegionMode.Polite },
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MetricChip(
                                    label = "القراءة",
                                    value = String.format(Locale.US, "%.1f ر/ث", res.ppTps),
                                    modifier = Modifier.weight(1f)
                                )
                                MetricChip(
                                    label = "التوليد",
                                    value = String.format(Locale.US, "%.1f ر/ث", res.tgTps),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SectionHeading("المظهر")
                    AccessibleSwitchRow(
                        title = "الوضع الداكن",
                        subtitle = "مريح للعين وموفّر للطاقة.",
                        checked = state.darkTheme,
                        onCheckedChange = { onToggleDarkTheme() }
                    )
                    AccessibleSwitchRow(
                        title = "ألوان النظام الديناميكية",
                        subtitle = "تتبع خلفية هاتفك على أندرويد 12+.",
                        checked = state.useDynamicColor,
                        onCheckedChange = { onToggleDynamicColor() }
                    )
                }
            }
        }

        item {
            Text(
                text = "بت نت • الإصدار ${BuildConfig.VERSION_NAME} • خصوصية كاملة على جهازك",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun StatefulLabeledSlider(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    val sliderState = remember(range, steps) {
        SliderState(
            value = value.coerceIn(range.start, range.endInclusive),
            steps = steps,
            trackRange = range
        )
    }

    LaunchedEffect(value) {
        val clamped = value.coerceIn(range.start, range.endInclusive)
        if (sliderState.value != clamped) {
            sliderState.value = clamped
        }
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            state = sliderState,
            onValueChange = { newValue ->
                sliderState.value = newValue
                onValueChange(newValue)
            },
            modifier = Modifier.semantics {
                contentDescription = "$title، القيمة الحالية $valueText"
            }
        )
    }
}

@Composable
private fun AccessibleSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .sizeIn(minHeight = 52.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .semantics {
                stateDescription = if (checked) "مفعّل" else "معطّل"
            }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null
        )
    }
}
