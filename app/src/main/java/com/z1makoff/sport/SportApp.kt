package com.z1makoff.sport

import android.app.Application
import com.z1makoff.sport.health.WeightSync
import com.z1makoff.sport.backup.Backup
import com.z1makoff.sport.body.BodyDao
import com.z1makoff.sport.body.BodyDatabase
import com.z1makoff.sport.data.SportDao
import com.z1makoff.sport.data.SportDatabase
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.strength.StrengthDatabase

class SportApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Applies a pending restore before any database is opened, then schedules Drive sync.
        Backup.install(this)
        WeightSync.install(this)
    }

    val dao: SportDao by lazy { SportDatabase.create(this).dao() }
    val strength: StrengthDao by lazy { StrengthDatabase.create(this).dao() }
    val body: BodyDao by lazy {
        BodyDatabase.create(this).dao().also { it.syncSession = { WeightSync.session(this) } }
    }
}
