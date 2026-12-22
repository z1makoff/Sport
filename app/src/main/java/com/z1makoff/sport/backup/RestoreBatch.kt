package com.z1makoff.sport.backup

import java.io.File
import java.io.IOException

/**
 * Each incoming file/directory replaces one live path. Missing inputs clear stale
 * SQLite sidecars. All paths must be on the same internal filesystem. An interrupted
 * swap is rolled back before Room is allowed to open any live database.
 */
internal class RestoreBatch(private val root: File, private val targets: Map<String, File>) {
    private val ready = File(root, "validated")
    private val applying = File(root, "applying")
    private val committed = File(root, "committed")

    fun markReady() {
        ready.createNewFile().let { if (!it) throw IOException("Восстановление уже подготовлено") }
    }

    private fun move(from: File, to: File) {
        to.parentFile!!.mkdirs()
        if (!from.renameTo(to)) throw IOException("Не удалось перенести ${to.name}")
    }

    private fun rollback() {
        for ((key, live) in targets) {
            val old = File(root, "original/$key")
            if (old.exists() || File(root, "absent/$key").exists()) {
                if (live.exists() && !live.deleteRecursively()) throw IOException("Не удалось откатить $key")
                if (old.exists()) move(old, live)
            }
        }
        // The absence of a marker always means that nothing needs recovery.
        if (!applying.delete()) throw IOException("Ошибка завершения отката")
    }

    fun apply(verify: () -> Unit): Boolean {
        if (!root.exists()) return true
        if (applying.exists()) {
            rollback()
            root.deleteRecursively()
            return false
        }
        if (!ready.exists()) {
            root.deleteRecursively()
            return true
        }
        move(ready, applying)
        try {
            for ((key, live) in targets) {
                if (live.exists()) {
                    move(live, File(root, "original/$key"))
                } else {
                    val absent = File(root, "absent/$key")
                    absent.parentFile!!.mkdirs()
                    if (!absent.createNewFile()) throw IOException("Повторная замена $key")
                }
                val staged = File(root, key)
                if (staged.exists()) move(staged, live)
            }
            verify()
            move(applying, committed)
        } catch (e: Exception) {
            rollback()
            root.deleteRecursively()
            return false
        }
        root.deleteRecursively()
        return true
    }
}
