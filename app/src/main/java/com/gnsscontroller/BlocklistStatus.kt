package com.gnsscontroller

/** Read-only interpretation of Android GNSS blocklist entries for RINEX satellite IDs. */
internal object BlocklistStatus {
    fun entryFor(prn: String): GnssBlocklist.Entry? {
        if (prn.length < 2) return null
        val constellation = when (prn.first()) {
            'G' -> 1
            'R' -> 3
            'J' -> 4
            'C' -> 5
            'E' -> 6
            'I' -> 7
            else -> return null
        }
        val rinexNumber = prn.substring(1).toIntOrNull() ?: return null
        val svid = if (constellation == 4) rinexNumber + 192 else rinexNumber
        if (!GnssBlocklist.validSatellite(constellation, svid)) return null
        return GnssBlocklist.Entry(constellation, svid)
    }

    fun enabled(prn: String, entries: Collection<GnssBlocklist.Entry>?): Boolean? {
        if (entries == null) return null
        val entry = entryFor(prn) ?: return null
        return GnssBlocklist.Entry(entry.constellation, 0) !in entries && entry !in entries
    }
}
