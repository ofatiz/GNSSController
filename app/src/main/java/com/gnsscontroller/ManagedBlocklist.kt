package com.gnsscontroller

/** Keeps dual-frequency blocks independent of manual and constellation blocks. */
internal object ManagedBlocklist {
    data class Plan(val entries: List<GnssBlocklist.Entry>,
        val dualOwned: Set<GnssBlocklist.Entry>)

    fun updateDual(current: List<GnssBlocklist.Entry>, oldDual: Set<GnssBlocklist.Entry>,
        desiredDual: Set<GnssBlocklist.Entry>): Plan {
        val manual = current.filterNot { it in oldDual }
        val manualSet = manual.toSet()
        val dual = desiredDual - manualSet
        return Plan((manual + dual).distinct(), dual)
    }
}
