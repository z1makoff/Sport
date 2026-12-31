package com.z1makoff.sport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.z1makoff.sport.body.BodyDao
import com.z1makoff.sport.data.SportDao
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.ui.backup.BackupScreen
import com.z1makoff.sport.ui.body.BodyScreen
import com.z1makoff.sport.ui.body.SelfieCaptureScreen
import com.z1makoff.sport.ui.body.TodayCheckInCard
import com.z1makoff.sport.ui.detail.DetailScreen
import com.z1makoff.sport.ui.edit.EditWorkoutScreen
import com.z1makoff.sport.ui.home.ActivityCalendarCard
import com.z1makoff.sport.ui.home.HomeScreen
import com.z1makoff.sport.ui.run.RunScreen
import com.z1makoff.sport.ui.running.RunningScreen
import com.z1makoff.sport.ui.strength.NextWorkoutCard
import com.z1makoff.sport.ui.strength.StrengthDayScreen
import com.z1makoff.sport.ui.strength.StrengthSessionScreen

@Composable
fun SportNav(dao: SportDao, strength: StrengthDao, body: BodyDao) {
    val nav = rememberNavController()
    val idArg = listOf(navArgument("id") { type = NavType.LongType })
    val selectTab: (MainTab) -> Unit = { tab ->
        if (tab == MainTab.Workouts) {
            nav.popBackStack("home", inclusive = false, saveState = true)
        } else {
            nav.navigate(tab.route) {
                popUpTo("home") { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    NavHost(nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                dao = dao,
                strength = strength,
                onOpen = { nav.navigate("detail/$it") },
                onCreate = { nav.navigate("edit/0") },
                onOpenDay = { nav.navigate("strength/$it") },
                onBackup = { nav.navigate("backup") },
                header = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        NextWorkoutCard(
                            dao = strength,
                            sport = dao,
                            onOpenSession = { nav.navigate("strength-session/$it") },
                            onOpenDay = { nav.navigate("strength/$it") },
                        )
                        ActivityCalendarCard(dao, strength, body)
                        TodayCheckInCard(body = body, onSelfie = { nav.navigate("selfie") })
                    }
                },
                bottomBar = { MainTabsBar(MainTab.Workouts, selectTab) },
            )
        }
        composable("strength/{id}", idArg) { entry ->
            StrengthDayScreen(
                dao = strength,
                dayId = entry.arguments!!.getLong("id"),
                onOpenSession = { nav.navigate("strength-session/$it") },
                onBack = { nav.popBackStack() },
            )
        }
        composable("strength-session/{id}", idArg) { entry ->
            StrengthSessionScreen(
                dao = strength,
                body = body,
                sessionId = entry.arguments!!.getLong("id"),
                onClose = { nav.popBackStack() },
            )
        }
        composable("backup") {
            BackupScreen(onBack = { nav.popBackStack() })
        }
        composable("runs") {
            RunningScreen(dao = dao, bottomBar = { MainTabsBar(MainTab.Runs, selectTab) })
        }
        composable("body") {
            BodyScreen(
                body = body,
                sport = dao,
                strength = strength,
                onSelfie = { nav.navigate("selfie") },
                bottomBar = { MainTabsBar(MainTab.Body, selectTab) },
            )
        }
        composable("selfie") {
            SelfieCaptureScreen(body = body, onDone = { nav.popBackStack() })
        }
        composable("edit/{id}", idArg) { entry ->
            val id = entry.arguments!!.getLong("id")
            EditWorkoutScreen(
                dao = dao,
                workoutId = id,
                onDone = { savedId ->
                    nav.popBackStack()
                    if (id == 0L && savedId != null) nav.navigate("detail/$savedId")
                },
                onDeleted = { nav.popBackStack("home", inclusive = false) },
                onBack = { nav.popBackStack() },
            )
        }
        composable("detail/{id}", idArg) { entry ->
            val id = entry.arguments!!.getLong("id")
            DetailScreen(
                dao = dao,
                workoutId = id,
                onStart = { nav.navigate("run/$id") },
                onEdit = { nav.navigate("edit/$id") },
                onBack = { nav.popBackStack() },
            )
        }
        composable("run/{id}", idArg) { entry ->
            val id = entry.arguments!!.getLong("id")
            RunScreen(dao = dao, workoutId = id, onClose = { nav.popBackStack() })
        }
    }
}
