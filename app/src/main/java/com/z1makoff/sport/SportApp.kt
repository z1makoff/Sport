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
        com.z1makoff.sport.health.ActivitySync.install(this)
        com.z1makoff.sport.health.Insights.refresh(this)
    }

    internal val sportsDb by lazy { SportDatabase.create(this) }
    internal val strengthDb by lazy { StrengthDatabase.create(this) }
    internal val bodyDb by lazy { BodyDatabase.create(this) }
    val dao: SportDao by lazy { sportsDb.dao() }
    val strength: StrengthDao by lazy { strengthDb.dao() }
    val body: BodyDao by lazy {
        bodyDb.dao().also { it.syncSession = { WeightSync.session(this) } }
    }
}
