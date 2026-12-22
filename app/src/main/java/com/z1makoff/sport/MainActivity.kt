package com.z1makoff.sport

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.z1makoff.sport.body.importStrengthWeights
import kotlinx.coroutines.launch
import com.z1makoff.sport.ui.SportNav
import com.z1makoff.sport.ui.UndoHost
import com.z1makoff.sport.ui.theme.SportTheme

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        val sync = com.z1makoff.sport.health.ActivitySync
        if (sync.status.value.values.any { it.active }) {
            lifecycleScope.launch { sync.drain(application as SportApp) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val app = application as SportApp
        val dao = app.dao
        val strength = app.strength
        val body = app.body
        lifecycleScope.launch { importStrengthWeights(body, strength) }
        setContent {
            SportTheme { UndoHost { SportNav(dao, strength, body) } }
        }
    }
}
