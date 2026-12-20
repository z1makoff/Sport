package com.z1makoff.sport.health

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.z1makoff.sport.SportApp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal enum class Channel(val label: String, val table: String) {
    FOOD("Питание", "meals"), RUN("Бег", "runs"), TIMER("На время", "attempts"), LIFT("Силовые", "sessions");

    fun room(app: SportApp): RoomDatabase = when (this) {
        FOOD -> app.bodyDb
        RUN, TIMER -> app.sportsDb
        LIFT -> app.strengthDb
    }
    val timeColumn get() = if (this == FOOD) "date" else "started_at"
}

internal fun mealTime(date: LocalDate, entered: Long, zone: ZoneId, now: Instant): Long {
    val stamp = Instant.ofEpochMilli(entered).atZone(zone)
    val chosen = if (stamp.toLocalDate() == date) stamp else date.atTime(12, 0).atZone(zone)
    return if (date == now.atZone(zone).toLocalDate()) minOf(chosen.toInstant(), now).toEpochMilli()
        else chosen.toInstant().toEpochMilli()
}

internal data class Ticket(val id: Long, val token: String, val sent: Boolean, val choice: Int)
internal data class LocalEvent(
    val id: Long, val start: Long, val duration: Long, val label: String, val amount: Int = 0
) {
    val date get() = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate()
}

// Each trigger runs inside the original Room transaction, including cascading deletes.
// No health values are duplicated. A new token protects a concurrent edit from stale acknowledgements.
internal class ActivityQueue(private val db: SupportSQLiteDatabase, private val kind: Channel) {
    private val table = kind.table
    private val queue = "hc_$table"
    private val dirty = "lower(hex(randomblob(16)))"

    fun enable(reset: Boolean) {
        db.beginTransaction()
        try {
            db.execSQL("CREATE TABLE IF NOT EXISTS $queue (item INTEGER PRIMARY KEY, token TEXT, sent INTEGER NOT NULL DEFAULT 0, choice INTEGER NOT NULL DEFAULT 0)")
            if (reset) db.execSQL("DELETE FROM $queue")
            fun trigger(source: String, action: String, key: String, condition: String = "") {
                // Room's outer UPDATE OR ABORT overrides OR IGNORE inside triggers.
                if (reset) db.execSQL("DROP TRIGGER IF EXISTS ${queue}_${source}_$action")
                db.execSQL("""CREATE TRIGGER IF NOT EXISTS ${queue}_${source}_$action AFTER $action ON $source
                    $condition BEGIN
                    INSERT INTO $queue(item) SELECT $key WHERE NOT EXISTS (SELECT 1 FROM $queue WHERE item=$key);
                    UPDATE $queue SET token=$dirty, choice=0 WHERE item=$key;
                    END""")
            }
            for (action in listOf("INSERT", "UPDATE", "DELETE")) {
                val row = if (action == "DELETE") "OLD" else "NEW"
                val condition = if (kind != Channel.LIFT) "" else if (action == "UPDATE")
                    "WHEN OLD.finished=1 OR NEW.finished=1" else "WHEN $row.finished=1"
                trigger(table, action, "$row.id", condition)
                if (kind == Channel.LIFT) trigger("entries", action, "$row.session_id",
                    "WHEN EXISTS(SELECT 1 FROM sessions WHERE id=$row.session_id AND finished=1)")
            }
            if (kind == Channel.LIFT || kind == Channel.TIMER) {
                val parent = if (kind == Channel.LIFT) "days" else "workouts"
                val column = if (kind == Channel.LIFT) "day_id" else "workout_id"
                db.execSQL("""CREATE TRIGGER IF NOT EXISTS ${queue}_rename AFTER UPDATE OF name ON $parent
                    BEGIN UPDATE $queue SET token=$dirty WHERE item IN
                    (SELECT id FROM $table WHERE $column=NEW.id); END""")
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun disable() {
        for (source in listOf(table, "entries")) for (action in listOf("INSERT", "UPDATE", "DELETE"))
            db.execSQL("DROP TRIGGER IF EXISTS ${queue}_${source}_$action")
        db.execSQL("DROP TRIGGER IF EXISTS ${queue}_rename")
        db.execSQL("DROP TABLE IF EXISTS $queue")
    }

    fun history(from: LocalDate, until: LocalDate) {
        val filter = if (kind == Channel.LIFT) " AND finished=1" else ""
        val ids = "SELECT id FROM $table WHERE ${kind.timeColumn}>=? AND ${kind.timeColumn}<?$filter"
        val zone = ZoneId.systemDefault()
        fun boundary(day: LocalDate): Any = if (kind == Channel.FOOD) day.toString()
            else day.atStartOfDay(zone).toInstant().toEpochMilli()
        val args = arrayOf(boundary(from), boundary(until))
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR IGNORE INTO $queue(item) $ids", args)
            db.execSQL("UPDATE $queue SET token=$dirty WHERE item IN ($ids)", args)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun tickets(includeSent: Boolean = false): List<Ticket> {
        val filter = if (includeSent) "" else " WHERE token IS NOT NULL"
        return db.query("SELECT item,token,sent,choice FROM $queue$filter ORDER BY item").use { c ->
            buildList { while (c.moveToNext()) add(Ticket(c.getLong(0), c.getString(1).orEmpty(), c.getInt(2) != 0, c.getInt(3))) }
        }
    }

    fun choose(id: Long, choice: Int) {
        db.execSQL("UPDATE $queue SET choice=?,token=$dirty WHERE item=?", arrayOf(choice, id))
    }
    fun ack(t: Ticket, removed: Boolean = false) {
        val action = if (removed) "DELETE FROM $queue" else "UPDATE $queue SET token=NULL,sent=1"
        db.execSQL("$action WHERE item=? AND coalesce(token,'')=?", arrayOf(t.id, t.token))
    }

    fun event(id: Long): LocalEvent? {
        val sql = when (kind) {
            Channel.FOOD -> "SELECT eaten_at,1,name,kcal,date FROM meals WHERE id=?"
            Channel.RUN -> "SELECT started_at,duration_ms,'Running',distance_m FROM runs WHERE id=?"
            Channel.TIMER -> "SELECT a.started_at,a.total_ms,w.name,0 FROM attempts a JOIN workouts w ON w.id=a.workout_id WHERE a.id=?"
            Channel.LIFT -> """SELECT s.started_at,coalesce(s.duration_ms,s.finished_at-s.started_at,0),d.name,0
                FROM sessions s JOIN days d ON d.id=s.day_id WHERE s.id=? AND s.finished=1"""
        }
        return db.query(sql, arrayOf<Any>(id)).use { c ->
            if (!c.moveToFirst()) return@use null
            val start = if (kind == Channel.FOOD)
                mealTime(LocalDate.parse(c.getString(4)), c.getLong(0), ZoneId.systemDefault(), Instant.now())
            else c.getLong(0)
            LocalEvent(id,start,c.getLong(1),c.getString(2),c.getInt(3))
        }
    }
}
