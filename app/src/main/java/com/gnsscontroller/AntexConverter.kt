package com.gnsscontroller

/**
 * Converts the satellite section of an IGS ANTEX (.atx) file into the formatted .batx records used by
 * [DualFrequencyCatalog].
 *
 * Each record is
 * `<line index>&<block> & <PRN> & <SVN> & <valid from> & <valid until>`.
 * The input is streamed, so a 60 MB ANTEX file is never held in memory.
 */
internal object AntexConverter {
    data class Result(
        /** .batx records, in file order. */
        val records: List<String>,
        /** Newest GPS week mentioned in the header change log ("week 2447 ..."), if any. */
        val gpsWeek: Int?,
    ) {
        /** .batx file content: one record per line, "\n" endings. */
        val text: String get() = records.joinToString(separator = "") { it + "\n" }
    }

    private val weekPattern = Regex("""\bweek\s+(\d{4})\b""", RegexOption.IGNORE_CASE)
    private val glonassSvnCheck = setOf("R04", "R05", "R12", "R21")
    private val satelliteSystems = setOf("G", "R", "E", "C", "J")

    fun convert(lines: Sequence<String>): Result {
        val iterator = lines.iterator()
        var index = -1
        var headerEnd: String? = null
        val weeks = mutableListOf<Int>()
        while (iterator.hasNext()) {
            index++
            val line = iterator.next().let { if (index == 0) it.removePrefix("﻿") else it }
            if ("END OF HEADER" in line) {
                headerEnd = line
                break
            }
            weekPattern.findAll(line).forEach { weeks += it.groupValues[1].toInt() }
        }
        requireNotNull(headerEnd) { "Not an ANTEX file: END OF HEADER is missing." }

        val records = mutableListOf<String>()
        var type = ""
        var validFrom = ""
        var validUntil = ""
        var current: String? = headerEnd
        while (current != null) {
            val line = current
            val next = if (iterator.hasNext()) iterator.next() else null

            if ("TYPE / SERIAL NO" in line) {
                require(line.length >= 44) { "Invalid TYPE / SERIAL NO line at line ${index + 1}." }
                var block = line.substring(0, 20).trim()
                val prn = line.substring(20, 23).trim()
                val svn = line.substring(41, 44).trim()
                type = if (prn in glonassSvnCheck) {
                    val svnNumber = svn.toIntOrNull()
                    if (svnNumber != null && block == "GLONASS-M") {
                        if (svnNumber > 755) block = "GLONASS-M+"
                        "$block & $prn & $svn"
                    } else {
                        "$block & $prn & Invalid SVN"
                    }
                } else {
                    "$block & $prn & $svn"
                }
            } else if ("VALID FROM" in line) {
                dateOf(line)?.let { validFrom = it }
            } else if ("VALID UNTIL" in line) {
                dateOf(line)?.let { validUntil = it }
            }

            if (next != null && "SINEX CODE" in next && type.isNotEmpty() && validFrom.isNotEmpty()) {
                records += "$index&$type & $validFrom & $validUntil"
                type = ""
                validFrom = ""
                validUntil = ""
            }

            // Satellites come first in ANTEX; the first receiver antenna ends the satellite section.
            val system = if (line.length > 20) line.substring(20, 21).trim() else ""
            if ("TYPE / SERIAL NO" in line && system !in satelliteSystems) break

            current = next
            index++
        }
        return Result(records, weeks.maxOrNull())
    }

    /** "  1992    11    22     0     0    0.0000000 VALID FROM" -> "1992-11-22-0-0-0.0000000". */
    private fun dateOf(line: String): String? {
        val parts = line.split(' ').filter { it.isNotEmpty() }
        return if (parts.size >= 6) parts.take(6).joinToString("-") else null
    }
}
