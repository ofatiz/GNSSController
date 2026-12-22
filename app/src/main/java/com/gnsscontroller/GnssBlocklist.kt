package com.gnsscontroller

/** Pure blocklist operations; an SVID of zero always means a whole constellation. */
internal object GnssBlocklist {
    data class Entry(val constellation: Int, val svid: Int)

    fun parse(raw: String?): List<Entry>? {
        if (raw.isNullOrBlank()) return emptyList()
        val parts = raw.split(',')
        if (parts.size % 2 != 0) return null
        val values = parts.map { it.trim().toIntOrNull() ?: return null }
        return values.chunked(2).map { pair ->
            if (pair[0] !in 1..7 || pair[1] < 0) return null
            Entry(pair[0], pair[1])
        }
    }

    fun serialize(entries: List<Entry>): String =
        entries.joinToString(",") { "${it.constellation},${it.svid}" }

    /** Android GnssStatus.getSvid conventions. Zero is reserved for whole-constellation blocking. */
    fun validSatellite(constellation: Int, svid: Int): Boolean = when (constellation) {
        1 -> svid in 1..32
        2 -> svid in 120..151 || svid in 183..192
        3 -> svid in 1..25 || svid in 93..106
        4 -> svid in 183..212
        5 -> svid in 1..63
        6 -> svid in 1..36
        7 -> svid in 1..14
        else -> false
    }

    /** Null means a requested constellation is disabled in the current blocklist. */
    fun applyManual(current: List<Entry>, changes: Map<Entry, Boolean>): List<Entry>? {
        if (changes.keys.any { it.svid == 0 || current.contains(Entry(it.constellation, 0)) }) return null
        val result = current.toMutableList()
        changes.forEach { (entry, block) ->
            if (block) {
                if (entry !in result) result.add(entry)
            } else {
                result.removeAll { it == entry }
            }
        }
        return result
    }

    fun sameEntries(first: List<Entry>, second: List<Entry>): Boolean =
        first.toSet() == second.toSet()
}
