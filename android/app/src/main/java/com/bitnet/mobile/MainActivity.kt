package com.bitnet.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bitnet.mobile.ui.BitNetApp
import com.bitnet.mobile.ui.BitNetViewModel
import com.bitnet.mobile.ui.theme.BitNetMobileTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: BitNetViewModel = viewModel()
            val state by vm.uiState.collectAsState()
            BitNetMobileTheme(
                darkTheme = state.darkThemeOverride,
                dynamicColor = state.useDynamicColor
            ) {
                BitNetApp(viewModel = vm, state = state)
            }
        }
    }
}
