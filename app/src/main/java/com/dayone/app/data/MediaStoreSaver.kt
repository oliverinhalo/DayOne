package com.dayone.app.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDateTime

/**
 * Publishes files into the phone's *shared* storage, so they show up in the Gallery,
 * the Files app, and on a PC over USB - unlike the app's private folder, which only
 * DayOne itself can see.
 *
 * On Android 10+ this goes through MediaStore (no storage permission needed). On older
 * releases it writes to the public Movies/ or Pictures/ directory, which is why
 * WRITE_EXTERNAL_STORAGE is declared with maxSdkVersion="28" in the manifest.
 */
object MediaStoreSaver {

    data class Saved(val uri: Uri, val displayPath: String)

    fun saveVideo(context: Context, source: File, displayName: String, subFolder: String = "DayOne"): Saved? =
        save(
            context = context,
            source = source,
            displayName = displayName,
            mimeType = "video/mp4",
            collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            relativeDir = "${Environment.DIRECTORY_MOVIES}/$subFolder",
            legacyDir = Environment.DIRECTORY_MOVIES,
            subFolder = subFolder
        )

    /**
     * @param takenAt the day the photo belongs to. Written into the copy so gallery apps
     *   file it there instead of under the day it happened to be copied.
     *
     * A photo already in that folder under the same name is replaced, so retaking a day
     * doesn't leave the rejected shot behind as well.
     */
    fun saveImage(
        context: Context,
        source: File,
        displayName: String,
        subFolder: String = "DayOne",
        takenAt: LocalDateTime? = null
    ): Saved? {
        if (!source.exists()) return null
        var dated: File? = null
        return try {
            if (takenAt != null && !PhotoDates.hasDate(source)) {
                dated = File.createTempFile("gallery_", ".jpg", context.cacheDir)
                source.copyTo(dated, overwrite = true)
                PhotoDates.stamp(dated, takenAt)
            }
            save(
                context = context,
                source = dated ?: source,
                displayName = displayName,
                mimeType = "image/jpeg",
                collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                relativeDir = "${Environment.DIRECTORY_PICTURES}/$subFolder",
                legacyDir = Environment.DIRECTORY_PICTURES,
                subFolder = subFolder,
                replaceExisting = true
            )
        } catch (e: java.io.IOException) {
            null
        } finally {
            dated?.delete()
        }
    }

    /**
     * Backups land in Documents/ so they survive an uninstall and are easy to find.
     *
     * [write] streams straight into the destination: a backup can be as big as every photo
     * in the app, and staging a second copy first would need twice the free space.
     */
    suspend fun writeDocument(
        context: Context,
        displayName: String,
        mimeType: String,
        subFolder: String = "DayOne",
        write: suspend (OutputStream) -> Unit
    ): Saved {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), subFolder
            ).apply { mkdirs() }
            val dest = File(dir, displayName)
            try {
                dest.outputStream().use { write(it) }
            } catch (t: Throwable) {
                dest.delete()
                throw t
            }
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
            return Saved(Uri.fromFile(dest), dest.absolutePath)
        }

        val resolver = context.contentResolver
        val relativeDir = "${Environment.DIRECTORY_DOCUMENTS}/$subFolder"
        val uri = resolver.insert(
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            pendingValues(displayName, mimeType, relativeDir)
        ) ?: throw IOException("Android refused to create a file in $relativeDir")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Could not write to $relativeDir")
            out.use { write(it) }
            publish(context, uri)
            return Saved(uri, "$relativeDir/$displayName")
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    private fun pendingValues(displayName: String, mimeType: String, relativeDir: String) =
        ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

    private fun publish(context: Context, uri: Uri) {
        val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        context.contentResolver.update(uri, done, null, null)
    }

    private fun save(
        context: Context,
        source: File,
        displayName: String,
        mimeType: String,
        collection: Uri,
        relativeDir: String,
        legacyDir: String,
        subFolder: String,
        replaceExisting: Boolean = false
    ): Saved? {
        if (!source.exists()) return null

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return legacySave(context, source, displayName, mimeType, legacyDir, subFolder)
        }

        val resolver = context.contentResolver
        if (replaceExisting) {
            val existing = find(context, collection, displayName, "$relativeDir/")
            if (existing != null && overwrite(context, existing, source)) {
                return Saved(existing, "$relativeDir/$displayName")
            }
        }

        val uri = resolver.insert(collection, pendingValues(displayName, mimeType, relativeDir)) ?: return null
        return try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("No output stream for $uri")
            out.use { source.inputStream().use { input -> input.copyTo(it) } }
            publish(context, uri)
            Saved(uri, "$relativeDir/$displayName")
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    /** A file this install already put there. After a reinstall Android no longer shows us the old ones. */
    private fun find(context: Context, collection: Uri, displayName: String, relativePath: String): Uri? =
        runCatching {
            context.contentResolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf(relativePath, displayName),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
            }
        }.getOrNull()

    private fun overwrite(context: Context, uri: Uri, source: File): Boolean = runCatching {
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: return false
        out.use { source.inputStream().use { input -> input.copyTo(it) } }
        true
    }.getOrDefault(false)

    private fun legacySave(
        context: Context,
        source: File,
        displayName: String,
        mimeType: String,
        legacyDir: String,
        subFolder: String
    ): Saved? = try {
        val dir = File(Environment.getExternalStoragePublicDirectory(legacyDir), subFolder).apply { mkdirs() }
        val dest = File(dir, displayName)
        source.inputStream().use { input -> dest.outputStream().use { out -> input.copyTo(out) } }
        MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
        Saved(Uri.fromFile(dest), dest.absolutePath)
    } catch (t: Throwable) {
        null
    }
}
