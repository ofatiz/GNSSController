package com.gnsscontroller

/** Changes whole-constellation entries while preserving satellite-specific exclusions. */
internal object ConstellationSelection {
    val displayOrder = listOf(
        Triple(1, "🇺🇸", "GPS"), Triple(3, "🇷🇺", "GLONASS"),
        Triple(6, "🇪🇺", "Galileo"), Triple(5, "🇨🇳", "BeiDou"),
        Triple(4, "🇯🇵", "QZSS"), Triple(7, "🇮🇳", "NavIC"),
        Triple(2, "🌐", "SBAS"))

    fun alwaysOn(constellation: Int): Boolean = constellation == 1 || constellation == 2

    fun enabled(entries: List<GnssBlocklist.Entry>, constellation: Int): Boolean =
        alwaysOn(constellation) || GnssBlocklist.Entry(constellation, 0) !in entries

    fun apply(entries: List<GnssBlocklist.Entry>, enabled: Map<Int, Boolean>): List<GnssBlocklist.Entry> {
        require((3..7).all { it in enabled })
        val individual = entries.filter { it.svid != 0 }
        val disabled = (3..7).filterNot { enabled.getValue(it) }
            .map { GnssBlocklist.Entry(it, 0) }
        return individual + disabled
    }
}
