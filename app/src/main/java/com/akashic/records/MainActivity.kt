package com.akashic.records

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akashic.records.di.AkashicAppContainer
import com.akashic.records.ui.IdeWorkspaceScreen
import com.akashic.records.ui.IdeWorkspaceViewModel
import com.akashic.records.ui.theme.AkashicAppTheme
import com.akashic.records.ui.theme.AkashicTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val container = remember { AkashicAppContainer(applicationContext) }
            val workspaceViewModel: IdeWorkspaceViewModel = viewModel(
                factory = IdeWorkspaceViewModel.Factory(container)
            )
            val uiState by workspaceViewModel.uiState.collectAsState()

            AkashicAppTheme(darkTheme = uiState.isDarkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = AkashicTheme.colors.editorBg
                ) {
                    IdeWorkspaceScreen(viewModel = workspaceViewModel)
                }
            }
        }
    }
}
