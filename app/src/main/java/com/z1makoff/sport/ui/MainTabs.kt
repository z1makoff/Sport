package com.z1makoff.sport.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import com.z1makoff.sport.R

enum class MainTab(val route: String, val label: String, val icon: Int) {
    Workouts("home", "Тренировки", R.drawable.ic_timer),
    Runs("runs", "Бег", R.drawable.ic_run),
    Body("body", "Тело", R.drawable.ic_body),
}

/** Bottom bar that switches between the top-level sections. */
@Composable
fun MainTabsBar(current: MainTab, onSelect: (MainTab) -> Unit) {
    NavigationBar {
        MainTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab == current,
                onClick = { if (tab != current) onSelect(tab) },
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(tab.label) },
            )
        }
    }
}
