package com.akashic.records

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.akashic.records.di.AkashicAppContainer
import com.akashic.records.ui.IdeWorkspaceScreen
import com.akashic.records.ui.IdeWorkspaceViewModel

/**
 * Akashic Re Cords 통합 모바일 IDE 메인 진입점 (10개 모듈 전체 통합).
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val container = remember { AkashicAppContainer(applicationContext) }
            val workspaceViewModel: IdeWorkspaceViewModel = viewModel(
                factory = IdeWorkspaceViewModel.Factory(container)
            )
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    IdeWorkspaceScreen(viewModel = workspaceViewModel)
                }
            }
        }
    }
}
