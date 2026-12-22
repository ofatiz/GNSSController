package com.gnsscontroller

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection

/**
 * Downloads the latest IGS ANTEX file and turns it into a formatted .batx satellite file.
 * Both files are saved in [ControllerFiles.directory]:
 * `igs20_<week>.atx.gz` (the original download, for traceability) and
 * `formatted_igs20_<week>.batx` (produced by [AntexConverter]).
 * Runs blocking network and file I/O: call it off the main thread.
 */
internal object IgsAntexDownloader {
    /** IGS "latest" link; it always points to the newest igs20_<week>.atx.gz. */
    const val LATEST_URL = "https://files.igs.org/pub/station/general/igs20.atx.gz"
    private const val MAX_DOWNLOAD_BYTES = 64L * 1024 * 1024
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 60_000

    data class Outcome(
        val selection: DualFrequencyCatalog.Selection,
        val atxFileName: String,
        /** GPS week from the ANTEX header, or null when the file name uses the download date. */
        val gpsWeek: Int?,
    )

    /** [onProgress] receives downloaded bytes and the total (-1 if the server doesn't say). */
    fun downloadLatest(context: Context, onProgress: (Long, Long) -> Unit): Outcome {
        val folder = ControllerFiles.directory(context)
        val partial = File.createTempFile(".igs20-", ".atx.gz.part", folder)
        try {
            download(partial, onProgress)
            val result = GZIPInputStream(partial.inputStream().buffered()).bufferedReader(Charsets.UTF_8)
                .useLines { AntexConverter.convert(it) }
            if (result.records.isEmpty()) throw IOException("The IGS file contains no satellite antennas.")
            val tag = result.gpsWeek?.toString()
                ?: LocalDate.now(ZoneOffset.UTC).format(DateTimeFormatter.BASIC_ISO_DATE)
            val selection = DualFrequencyCatalog.importFile(context, "formatted_igs20_$tag.batx",
                result.text.byteInputStream(Charsets.UTF_8))
            val atxName = "igs20_$tag.atx.gz"
            move(partial, File(folder, atxName))
            return Outcome(selection, atxName, result.gpsWeek)
        } finally {
            partial.delete()
        }
    }

    private fun download(target: File, onProgress: (Long, Long) -> Unit) {
        val connection = URL(LATEST_URL).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            val code = connection.responseCode
            if (code != HttpsURLConnection.HTTP_OK) throw IOException("IGS server returned HTTP $code.")
            val total = connection.contentLengthLong
            if (total > MAX_DOWNLOAD_BYTES) throw IOException("The IGS file is unexpectedly large.")
            connection.inputStream.use { input ->
                target.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var reported = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        done += count
                        if (done > MAX_DOWNLOAD_BYTES) throw IOException("The IGS file is unexpectedly large.")
                        output.write(buffer, 0, count)
                        if (done - reported >= 256 * 1024) {
                            reported = done
                            onProgress(done, total)
                        }
                    }
                    onProgress(done, total)
                    if (total > 0 && done != total) throw IOException("Download was incomplete. Try again.")
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun move(source: File, destination: File) {
        try {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
