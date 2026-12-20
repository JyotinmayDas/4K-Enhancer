package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AppThemeMode
import com.example.ui.EnhanceViewModel
import com.example.ui.screens.StudioScreen
import com.example.ui.theme.UltraEnhanceTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        setContent {
            val studioViewModel: EnhanceViewModel = viewModel()
            val themeMode by studioViewModel.themeMode.collectAsStateWithLifecycle()
            UltraEnhanceTheme(darkTheme = themeMode == AppThemeMode.NIGHT) {
                StudioScreen(viewModel = studioViewModel)
            }
        }
    }
}
