package com.bitnet.mobile.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import com.bitnet.mobile.ui.components.AppIcons
import com.bitnet.mobile.ui.screens.ChatScreen
import com.bitnet.mobile.ui.screens.ModelsScreen
import com.bitnet.mobile.ui.screens.SettingsScreen

enum class AppTab(
    val label: String,
    val title: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon
) {
    MODELS("النماذج", "النماذج", AppIcons.Memory),
    CHAT("المحادثة", "المحادثة", AppIcons.ChatBubbleOutline, AppIcons.ChatBubbleFilled),
    SETTINGS("الإعدادات", "الإعدادات", AppIcons.Settings)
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

    LaunchedEffect(state.openChatEvent) {
        if (state.openChatEvent > 0L) {
            currentTab = AppTab.CHAT
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = currentTab.title,
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    AppTab.entries.forEach { tab ->
                        val isSelected = currentTab == tab
                        NavigationBarItem(
                            selected = isSelected,
                            onClick = { currentTab = tab },
                            icon = {
                                Icon(
                                    imageVector = if (isSelected) tab.selectedIcon else tab.icon,
                                    contentDescription = null
                                )
                            },
                            label = {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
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
                AnimatedContent(
                    targetState = currentTab,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "tab_switch"
                ) { tab ->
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
                            onStartDownload = { m -> viewModel.startOrResumeDownload(m, autoLoadAfter = true) },
                            onPauseDownload = viewModel::pauseDownload,
                            onDiscardPartial = viewModel::discardPartialDownload,
                            onOpenChat = { currentTab = AppTab.CHAT },
                            onRefresh = { viewModel.refreshAll(reapplySmartConfig = false) }
                        )

                        AppTab.CHAT -> ChatScreen(
                            state = state,
                            onSend = viewModel::sendMessage,
                            onStop = viewModel::stopGeneration,
                            onClear = viewModel::clearChat,
                            onGoToModels = { currentTab = AppTab.MODELS },
                            onQuickDownloadRecommended = {
                                val recId = state.smartProfile?.recommendedModelId
                                val rec = com.bitnet.mobile.data.ModelCatalog.downloadableModels
                                    .firstOrNull { it.id == recId }
                                    ?: com.bitnet.mobile.data.ModelCatalog.downloadableModels.first()
                                currentTab = AppTab.MODELS
                                viewModel.startOrResumeDownload(rec, autoLoadAfter = true)
                            }
                        )

                        AppTab.SETTINGS -> SettingsScreen(
                            state = state,
                            onSetAutoTune = viewModel::setAutoTuneEnabled,
                            onUpdateConfig = viewModel::updateConfig,
                            onRunBenchmark = viewModel::runBenchmark,
                            onToggleDarkTheme = viewModel::toggleDarkTheme,
                            onToggleDynamicColor = viewModel::toggleDynamicColor
                        )
                    }
                }
            }
        }
    }
}
