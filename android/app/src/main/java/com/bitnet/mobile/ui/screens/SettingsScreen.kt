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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.bitnet.mobile.BuildConfig
import com.bitnet.mobile.data.InferenceConfig
import com.bitnet.mobile.ui.MainUiState
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: MainUiState,
    onUpdateConfig: ((InferenceConfig) -> InferenceConfig) -> Unit,
    onApplyPreset: (String) -> Unit,
    onRunBenchmark: (Int, Int) -> Unit,
    onToggleDarkTheme: () -> Unit,
    onToggleDynamicColor: () -> Unit
) {
    val cfg = state.config
    val maxCores = (state.deviceReport?.cpuCores ?: 8).coerceAtLeast(2)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Presets + Inference Parameters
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
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("إعدادات الاستدلال والتشغيل", style = MaterialTheme.typography.titleMedium)
                    }

                    Text("أوضاع سريعة جاهزة:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = cfg.contextSize == 1024, onClick = { onApplyPreset("fast") }, label = { Text("سريع وخفيف") })
                        FilterChip(selected = cfg.contextSize == 2048 && cfg.temperature >= 0.5f, onClick = { onApplyPreset("balanced") }, label = { Text("متوازن") })
                        FilterChip(selected = cfg.temperature <= 0.3f, onClick = { onApplyPreset("precise") }, label = { Text("دقة عالية") })
                    }

                    LabeledSlider(
                        title = "عدد الخيوط (Threads)",
                        valueText = "${cfg.threads}",
                        value = cfg.threads.toFloat(),
                        range = 1f..maxCores.toFloat(),
                        steps = (maxCores - 2).coerceAtLeast(0),
                        onValueChange = { v -> onUpdateConfig { it.copy(threads = v.roundToInt()) } }
                    )

                    Text("حجم السياق (n_ctx — يتطلب إعادة تحميل النموذج):", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(512, 1024, 2048, 4096, 8192).forEach { ctx ->
                            FilterChip(
                                selected = cfg.contextSize == ctx,
                                onClick = { onUpdateConfig { it.copy(contextSize = ctx) } },
                                label = { Text("$ctx") }
                            )
                        }
                    }

                    LabeledSlider(
                        title = "الحد الأقصى للرموز المولّدة (n_predict)",
                        valueText = "${cfg.maxTokens}",
                        value = cfg.maxTokens.toFloat(),
                        range = 64f..1024f,
                        steps = 14,
                        onValueChange = { v -> onUpdateConfig { it.copy(maxTokens = (v / 64f).roundToInt() * 64) } }
                    )

                    LabeledSlider(
                        title = "درجة الحرارة (Temperature)",
                        valueText = String.format(Locale.US, "%.2f", cfg.temperature),
                        value = cfg.temperature,
                        range = 0.0f..1.5f,
                        steps = 29,
                        onValueChange = { v -> onUpdateConfig { it.copy(temperature = (v * 20f).roundToInt() / 20f) } }
                    )

                    LabeledSlider(
                        title = "Top-P",
                        valueText = String.format(Locale.US, "%.2f", cfg.topP),
                        value = cfg.topP,
                        range = 0.1f..1.0f,
                        steps = 17,
                        onValueChange = { v -> onUpdateConfig { it.copy(topP = (v * 20f).roundToInt() / 20f) } }
                    )

                    LabeledSlider(
                        title = "Top-K",
                        valueText = "${cfg.topK}",
                        value = cfg.topK.toFloat(),
                        range = 5f..100f,
                        steps = 18,
                        onValueChange = { v -> onUpdateConfig { it.copy(topK = v.roundToInt()) } }
                    )

                    LabeledSlider(
                        title = "معامل منع التكرار (Repeat Penalty)",
                        valueText = String.format(Locale.US, "%.2f", cfg.repeatPenalty),
                        value = cfg.repeatPenalty,
                        range = 1.0f..1.5f,
                        steps = 10,
                        onValueChange = { v -> onUpdateConfig { it.copy(repeatPenalty = (v * 20f).roundToInt() / 20f) } }
                    )

                    SwitchRow(
                        title = "استخدام mmap لتحميل الأوزان",
                        subtitle = "أسرع وأوفر في الذاكرة لمعظم الأجهزة.",
                        checked = cfg.useMmap,
                        onCheckedChange = { c -> onUpdateConfig { it.copy(useMmap = c) } }
                    )

                    SwitchRow(
                        title = "تفعيل قالب المحادثة (-cnv)",
                        subtitle = "يُطبّق تلقائياً إذا احتوى ملف GGUF على chat_template.",
                        checked = cfg.useChatTemplate,
                        onCheckedChange = { c -> onUpdateConfig { it.copy(useChatTemplate = c) } }
                    )

                    OutlinedTextField(
                        value = cfg.systemPrompt,
                        onValueChange = { sp -> onUpdateConfig { it.copy(systemPrompt = sp) } },
                        label = { Text("أمر النظام (System Prompt)") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4
                    )
                }
            }
        }

        // On-Device Benchmark Card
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
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Text("اختبار الأداء الفعلي (Benchmark)", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "يقيس سرعة معالجة الطلب (Prompt Processing pp=64) وسرعة التوليد (Token Generation tg=32) على النموذج المحمّل حالياً.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { onRunBenchmark(64, 32) },
                        enabled = !state.isBenchmarking && !state.isGenerating && state.loadedModelInfo != null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isBenchmarking) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("جارٍ تشغيل القياس...")
                        } else {
                            Text(if (state.loadedModelInfo != null) "تشغيل اختبار الأداء الآن" else "حمّل نموذجاً أولاً")
                        }
                    }

                    state.benchmarkResult?.let { res ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MetricChip(
                                label = "قراءة الطلب (pp${res.ppTokens})",
                                value = String.format(Locale.US, "%.1f رمز/ث", res.ppTps),
                                modifier = Modifier.weight(1f)
                            )
                            MetricChip(
                                label = "التوليد (tg${res.tgTokens})",
                                value = String.format(Locale.US, "%.1f رمز/ث", res.tgTps),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Text(
                            text = String.format(
                                Locale.US,
                                "النموذج: %s • الحجم: %.2f GiB • الخيوط: %d",
                                res.modelDesc,
                                res.sizeGiB,
                                res.threads
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Theme settings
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
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("المظهر", style = MaterialTheme.typography.titleMedium)
                    }
                    SwitchRow(
                        title = "الوضع الداكن",
                        subtitle = "مريح للقراءة ومناسب لشاشات OLED.",
                        checked = state.darkThemeOverride,
                        onCheckedChange = { onToggleDarkTheme() }
                    )
                    SwitchRow(
                        title = "الألوان الديناميكية (Material You)",
                        subtitle = "يتطلب Android 12+ لاشتقاق الألوان من الخلفية.",
                        checked = state.useDynamicColor,
                        onCheckedChange = { onToggleDynamicColor() }
                    )
                }
            }
        }

        // Engine & Build Stack Info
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
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Build, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("معلومات المحرك والبناء", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "• الإصدار: ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})\n" +
                            "• المعمارية: arm64-v8a • محاذاة 16 KB (NDK 28.2)\n" +
                            "• الأدوات: AGP 9.5.3 • Gradle 9.6.0 • Kotlin 2.4.21\n" +
                            "• الواجهة: Jetpack Compose BOM 2026.12.00 • Material 3 1.5.0\n" +
                            "• SDK: compileSdk 37.1 • targetSdk 36 • minSdk 26\n" +
                            "• التحسين والتوقيع: R8 Full Mode + D8 • مفتاح تصحيح (Debug Key)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = state.nativeSystemInfo,
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .horizontalScroll(rememberScrollState())
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
