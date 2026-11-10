package com.librestatic.lightforge.feature.cast.jupnp

/**
 * Descriptor locations that were fetched and refused (not a renderer, hostile URLs, ...). Discovery drops their
 * announcements for [ttlMs], so a printer or router that keeps sending NOTIFY does not make the phone fetch and
 * parse its description again and again. Keyed by location only: a location has to belong to the sender, so
 * nobody can get another host's renderer remembered here. Bounded and least-recently-used.
 */
internal class RejectedAnnouncements(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val entries = object : LinkedHashMap<String, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>): Boolean = size > maxEntries
    }

    fun remember(location: String) {
        synchronized(entries) { entries[location.trim()] = clock() + ttlMs }
    }

    fun isRejected(location: String): Boolean = synchronized(entries) {
        val key = location.trim()
        val until = entries[key] ?: return false
        if (clock() >= until) {
            entries.remove(key)
            false
        } else {
            true
        }
    }

    fun clear() = synchronized(entries) { entries.clear() }

    companion object {
        const val DEFAULT_TTL_MS = 5 * 60_000L
        const val DEFAULT_MAX_ENTRIES = 256
    }
}
