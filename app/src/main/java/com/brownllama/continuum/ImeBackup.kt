// The keyboard's part in a backup (Backup): everything it learned written to its files first.
package com.brownllama.continuum

/**
 * Starts writing everything learned to its file (main thread: the tables are copied here); the waiting it returns,
 * done on another thread, returns once every file is written, so a backup taken next has it all.
 */
internal fun ContinuumIME.saveEverything(): () -> Unit {
    flushTouch()
    val models = users.values.toList()
    models.forEach { it.save() }
    saveNetsNow()
    touch.save()
    stats.save()
    return {
        models.forEach { it.awaitSaved() }
        DiskIo.drain()
    }
}
