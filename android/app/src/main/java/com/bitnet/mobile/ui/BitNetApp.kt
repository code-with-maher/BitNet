package com.bitnet.mobile.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.bitnet.mobile.ui.screens.ChatScreen
import com.bitnet.mobile.ui.screens.ModelsScreen
import com.bitnet.mobile.ui.screens.RequirementsScreen
import com.bitnet.mobile.ui.screens.SettingsScreen

enum class AppTab(val label: String, val title: String, val icon: ImageVector) {
    MODELS("النماذج", "محرك بت نت (GGUF)", Icons.Rounded.Memory),
    CHAT("المحادثة", "محادثة محلية", Icons.Rounded.ChatBubble),
    REQUIREMENTS("المتطلبات", "متطلبات التشغيل", Icons.Rounded.Checklist),
    SETTINGS("الإعدادات", "الضبط والاختبار", Icons.Rounded.Tune)
}

@Composable
fun BitNetApp(
    viewModel: BitNetViewModel,
    state: MainUiState
) {
    var currentTab by rememberSaveable { mutableStateOf(AppTab.MODELS) }
    val snackbarHostState = remember { SnackbarHostState() }

    val ggufPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.inspectSelectedUri(uri)
        }
    }

    LaunchedEffect(state.statusBanner) {
        val msg = state.statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeStatusBanner()
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = currentTab.title,
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    actions = {
                        if (state.loadedModelInfo != null && currentTab != AppTab.CHAT) {
                            IconButton(onClick = { currentTab = AppTab.CHAT }) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = "الانتقال للمحادثة",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            },
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    AppTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label
                                )
                            },
                            label = { Text(tab.label, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                AnimatedContent(targetState = currentTab, label = "tab_switch") { tab ->
                    when (tab) {
                        AppTab.MODELS -> ModelsScreen(
                            state = state,
                            onPickGguf = { ggufPicker.launch(arrayOf("*/*")) },
                            onConfirmImport = { autoLoad -> viewModel.confirmPendingImport(autoLoad) },
                            onDismissImport = viewModel::dismissPendingImport,
                            onCancelImport = viewModel::cancelImport,
                            onLoadDirectPath = viewModel::loadFromDirectPath,
                            onLoadModel = viewModel::loadModel,
                            onUnloadModel = viewModel::unloadModel,
                            onDeleteModel = viewModel::deleteStoredModel,
                            onOpenChat = { currentTab = AppTab.CHAT },
                            onOpenRequirements = { currentTab = AppTab.REQUIREMENTS },
                            onRefresh = { viewModel.refreshDeviceAndModels(false) }
                        )

                        AppTab.CHAT -> ChatScreen(
                            state = state,
                            onSend = viewModel::sendMessage,
                            onStop = viewModel::stopGeneration,
                            onClear = viewModel::clearChat,
                            onGoToModels = { currentTab = AppTab.MODELS }
                        )

                        AppTab.REQUIREMENTS -> RequirementsScreen(
                            state = state,
                            onRefresh = { viewModel.refreshDeviceAndModels(false) },
                            onOpenModels = { currentTab = AppTab.MODELS }
                        )

                        AppTab.SETTINGS -> SettingsScreen(
                            state = state,
                            onUpdateConfig = viewModel::updateConfig,
                            onApplyPreset = viewModel::applyPreset,
                            onRunBenchmark = { pp, tg -> viewModel.runBenchmark(pp, tg) },
                            onToggleDarkTheme = viewModel::toggleDarkTheme,
                            onToggleDynamicColor = viewModel::toggleDynamicColor
                        )
                    }
                }
            }
        }
    }
}
