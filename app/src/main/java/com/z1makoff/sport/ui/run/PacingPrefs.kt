package com.z1makoff.sport.ui.run

import android.content.Context
import com.z1makoff.sport.core.PbGoalMode

/** The record goal chosen on the start screen: a 1% buffer (default) or 1 s. */
fun savedGoalMode(context: Context): PbGoalMode =
    if (context.getSharedPreferences("pacing", Context.MODE_PRIVATE).getString("goal_mode", null) == PbGoalMode.OneSecond.name)
        PbGoalMode.OneSecond else PbGoalMode.Buffer
