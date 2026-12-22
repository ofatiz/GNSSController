package com.gnsscontroller

import android.content.Context
import java.io.File
import java.io.IOException

/** Files visible to the user under Android/media. */
internal object ControllerFiles {
    const val FOLDER = "GNSS_Controller"

    fun displayPath(context: Context): String =
        "Android/media/${context.packageName}/files/$FOLDER"

    @Suppress("DEPRECATION")
    fun directory(context: Context): File {
        val root = context.externalMediaDirs.firstOrNull { it != null }
            ?: throw IOException("External media storage is unavailable")
        val folder = File(root, "files/$FOLDER")
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Cannot create $folder")
        return folder
    }
}
