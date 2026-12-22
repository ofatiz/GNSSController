package com.gnsscontroller

import android.content.Context
import java.io.File
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Classifies the current PRN assignments in a formatted IGS satellite history file. */
internal object DualFrequencyCatalog {
    const val BUNDLED_NAME = "formatted_igs20_2447.batx"
    private val fileNamePattern = Regex("""formatted_[A-Za-z0-9._-]+""")
    private val datePattern = Regex("""(\d{4})-(\d{1,2})-(\d{1,2})-(\d{1,2})-(\d{1,2})-(\d{1,2})\.(\d{1,9})""")

    data class Selection(val fileName: String, val blocked: Set<GnssBlocklist.Entry>,
        val gpsIirAPrns: List<String>, val gpsIirBPrns: List<String>,
        val gpsIirMPrns: List<String>, val bdsPrns: List<String>) {
        val gpsPrns: List<String> get() = (gpsIirAPrns + gpsIirBPrns + gpsIirMPrns).sorted()
    }

    fun ensureBundled(context: Context): File {
        val folder = ControllerFiles.directory(context)
        val bundled = File(folder, BUNDLED_NAME)
        if (!bundled.exists()) {
            val temporary = File.createTempFile(".formatted-", ".tmp", folder)
            try {
                context.assets.open(BUNDLED_NAME).use { input ->
                    temporary.outputStream().use { output -> input.copyTo(output) }
                }
                try {
                    Files.move(temporary.toPath(), bundled.toPath(), StandardCopyOption.ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temporary.toPath(), bundled.toPath())
                }
            } finally {
                temporary.delete()
            }
        }
        return bundled
    }

    fun read(context: Context, name: String, now: Instant = Instant.now()): Selection {
        require(fileNamePattern.matches(name)) { "Select a formatted_ file with Update first." }
        if (name == BUNDLED_NAME) ensureBundled(context)
        val file = File(ControllerFiles.directory(context), name)
        require(file.isFile) { "Selected catalog is missing. Select it again with Update." }
        val text = file.readText(Charsets.UTF_8)
        return classify(file.name, text.lineSequence(), now)
    }

    fun importFile(context: Context, name: String, source: InputStream,
        now: Instant = Instant.now()): Selection {
        require(fileNamePattern.matches(name)) { "File name must begin with formatted_." }
        val folder = ControllerFiles.directory(context)
        val temporary = File.createTempFile(".formatted-", ".tmp", folder)
        try {
            source.use { input ->
                temporary.outputStream().buffered().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 8 * 1024 * 1024) { "formatted_ file is too large." }
                        output.write(buffer, 0, count)
                    }
                }
            }
            val selection = classify(name, temporary.readText(Charsets.UTF_8).lineSequence(), now)
            val destination = File(folder, name)
            try {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            return selection
        } finally {
            temporary.delete()
        }
    }

    fun classify(fileName: String, lines: Sequence<String>, now: Instant): Selection {
        data class Record(val type: String, val prn: String, val start: Instant)
        val current = linkedMapOf<String, Record>()
        for (line in lines) {
            if (line.isBlank()) continue
            val fields = line.split('&').map(String::trim)
            require(fields.size == 6) { "Invalid formatted_ record: $line" }
            val prn = fields[2]
            if (!prn.startsWith('G') && !prn.startsWith('C')) continue
            val start = parseStart(fields[4])
            if (fields[5].isNotEmpty() || start > now) continue
            val previous = current[prn]
            if (previous == null || start > previous.start) current[prn] = Record(fields[1], prn, start)
        }
        require(current.keys.any { it.startsWith('G') } && current.keys.any { it.startsWith('C') }) {
            "The formatted_ file has no current GPS or BeiDou assignments."
        }
        fun gpsOfType(type: String) = current.values.filter {
            it.prn.startsWith('G') && it.type == type
        }.map { it.prn }.sorted()
        val gpsIirA = gpsOfType("BLOCK IIR-A")
        val gpsIirB = gpsOfType("BLOCK IIR-B")
        val gpsIirM = gpsOfType("BLOCK IIR-M")
        val gps = gpsIirA + gpsIirB + gpsIirM
        val bds = current.values.filter { it.prn.startsWith('C') &&
            (it.type.startsWith("BEIDOU-2") || it.type.startsWith("BEIDOU-3G")) }
            .map { it.prn }.sorted()
        val blocked = (gps + bds).map { prn ->
            BlocklistStatus.entryFor(prn) ?: error("Unsupported PRN in formatted_ file: $prn")
        }.toSet() + setOf(3, 4, 7).map { GnssBlocklist.Entry(it, 0) }
        return Selection(fileName, blocked, gpsIirA, gpsIirB, gpsIirM, bds)
    }

    private fun parseStart(value: String): Instant {
        val match = datePattern.matchEntire(value)
            ?: throw IllegalArgumentException("Invalid start date in formatted_ file: $value")
        val parts = match.groupValues.drop(1)
        val nanos = parts[6].padEnd(9, '0').toInt()
        return LocalDateTime.of(parts[0].toInt(), parts[1].toInt(), parts[2].toInt(),
            parts[3].toInt(), parts[4].toInt(), parts[5].toInt(), nanos).toInstant(ZoneOffset.UTC)
    }
}
