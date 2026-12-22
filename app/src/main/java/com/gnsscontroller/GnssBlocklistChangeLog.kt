package com.gnsscontroller

import android.content.Context
import java.io.File
import java.time.Instant

/** Append-only record of verified GNSS blocklist writes in the user-visible media folder. */
internal object GnssBlocklistChangeLog {
    const val FILE_NAME = "gnss-blocklist-changes.csv"
    private const val HEADER =
        "timestamp_utc,source,previous_blocklist,new_blocklist,added_entries,removed_entries\n"

    /** One logged write. [added] entries became blocked, [removed] entries were unblocked. */
    data class Change(val time: Instant?, val source: String,
        val added: List<GnssBlocklist.Entry>, val removed: List<GnssBlocklist.Entry>)

    fun file(context: Context): File = File(ControllerFiles.directory(context), FILE_NAME)

    /** Permanently deletes the log. The next write starts a new file with a header. */
    @Synchronized
    fun clear(context: Context) {
        val file = file(context)
        if (file.exists() && !file.delete()) throw java.io.IOException("Could not delete ${file.name}.")
    }

    /** All logged changes, oldest first. Rows that can't be parsed are skipped. */
    fun read(context: Context): List<Change> {
        val file = file(context)
        if (!file.isFile) return emptyList()
        return parse(file.readLines(Charsets.UTF_8))
    }

    internal fun parse(lines: List<String>): List<Change> = lines
        .filter { it.isNotBlank() && !it.startsWith("timestamp_utc") }
        .mapNotNull { line ->
            val fields = splitCsv(line)
            if (fields.size < 6) return@mapNotNull null
            Change(runCatching { Instant.parse(fields[0]) }.getOrNull(), fields[1],
                GnssBlocklist.parse(fields[4]).orEmpty(), GnssBlocklist.parse(fields[5]).orEmpty())
        }

    /** Splits one CSV line as written by [csv]: quoted fields, "" for a literal quote. */
    private fun splitCsv(line: String): List<String> {
        val fields = mutableListOf<String>()
        val current = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { current.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { fields += current.toString(); current.clear() }
                else -> current.append(c)
            }
            i++
        }
        fields += current.toString()
        return fields
    }

    @Synchronized
    fun append(context: Context, source: String, before: String?, after: String?) {
        val file = File(ControllerFiles.directory(context), FILE_NAME)
        val needsHeader = !file.exists() || file.length() == 0L
        file.appendText((if (needsHeader) HEADER else "") + row(Instant.now(), source, before, after),
            Charsets.UTF_8)
    }

    internal fun row(time: Instant, source: String, before: String?, after: String?): String {
        val old = GnssBlocklist.parse(before)?.toSet()
        val new = GnssBlocklist.parse(after)?.toSet()
        val added = if (old != null && new != null) GnssBlocklist.serialize((new - old).sortedEntries()) else ""
        val removed = if (old != null && new != null) GnssBlocklist.serialize((old - new).sortedEntries()) else ""
        return listOf(time.toString(), source, before.orEmpty(), after.orEmpty(), added, removed)
            .joinToString(",") { csv(it) } + "\n"
    }

    private fun Set<GnssBlocklist.Entry>.sortedEntries() =
        sortedWith(compareBy<GnssBlocklist.Entry> { it.constellation }.thenBy { it.svid })

    private fun csv(value: String) = "\"${value.replace("\"", "\"\"")}\""
}
