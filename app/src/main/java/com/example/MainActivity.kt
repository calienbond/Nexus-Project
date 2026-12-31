package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.LocalForgeApp
import com.example.ui.LocalForgeViewModel
import com.example.ui.theme.LocalForgeTheme

class MainActivity : ComponentActivity() {
    private val viewModel: LocalForgeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val darkTheme by viewModel.darkTheme.collectAsStateWithLifecycle()
            val uiManifest by viewModel.uiManifest.collectAsStateWithLifecycle()
            LocalForgeTheme(darkTheme = darkTheme, uiManifest = uiManifest) {
                LocalForgeApp(viewModel = viewModel)
            }
        }
    }
}
