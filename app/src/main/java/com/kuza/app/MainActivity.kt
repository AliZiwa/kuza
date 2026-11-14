package com.kuza.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.kuza.app.presentation.ChatScreen
import com.kuza.app.presentation.ChatViewModel
import com.kuza.app.presentation.KuzaTheme

class MainActivity : ComponentActivity() {

    // The wiring lives in ChatViewModel.Factory; each week's comment there says what changed.
    private val viewModel: ChatViewModel by viewModels {
        ChatViewModel.Factory
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { KuzaTheme { ChatScreen(viewModel) } }
    }
}
