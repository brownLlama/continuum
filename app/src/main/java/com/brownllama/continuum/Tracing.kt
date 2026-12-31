// Sections of a system trace (Perfetto): where the keyboard's time goes, seen on the phone.
package com.brownllama.continuum

import android.os.Trace

/** False off Android (plain unit tests), where [Trace] has no body. */
@PublishedApi internal val canTrace = runCatching { Trace.beginSection("check"); Trace.endSection() }.isSuccess

/** Runs [block] as the section [name] of a system trace; next to free unless a trace of this app is recording. */
internal inline fun <T> traced(name: String, block: () -> T): T {
    if (!canTrace) return block()
    Trace.beginSection(name)
    try {
        return block()
    } finally {
        Trace.endSection()
    }
}
