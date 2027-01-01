package com.dayone.app.update

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A published version: where its APK is and what it should look like once downloaded. */
data class Release(
    val version: String,
    val apkUrl: String,
    val sizeBytes: Long,
    /** Lower-case hex, as published by GitHub; null if it didn't say. */
    val sha256: String?
)

/** Numeric comparison, so 2.10 counts as newer than 2.9. Anything unreadable is never newer. */
internal fun isNewer(candidate: String, installed: String): Boolean {
    fun parts(version: String): List<Int>? = version.trim().removePrefix("v").split(".")
        .map { it.toIntOrNull() ?: return null }
    val new = parts(candidate) ?: return false
    val old = parts(installed) ?: return false
    for (i in 0 until maxOf(new.size, old.size)) {
        val difference = new.getOrElse(i) { 0 }.compareTo(old.getOrElse(i) { 0 })
        if (difference != 0) return difference > 0
    }
    return false
}

/**
 * The app's only use of the network: asking GitHub which release is the latest, and
 * fetching its APK. Both are plain downloads - nothing about the user, their photos or the
 * phone is sent beyond what any web request carries.
 */
class GitHubReleases(
    private val latestUrl: String = "https://api.github.com/repos/oliverinhalo/DayOne/releases/latest"
) {

    /** The newest published release, or null if it has no APK. Drafts and pre-releases don't count. */
    fun latest(): Release? = open(latestUrl).use { connection ->
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        when (val code = connection.responseCode) {
            HttpURLConnection.HTTP_OK -> parse(connection.inputStream.bufferedReader().readText())
            HttpURLConnection.HTTP_NOT_FOUND -> null
            else -> throw IOException("GitHub answered with error $code")
        }
    }

    /** Saves the APK to [destination], which only exists once it is complete and matches. */
    fun download(release: Release, destination: File, onProgress: (Float) -> Unit) {
        val partial = File(destination.path + ".partial")
        destination.parentFile?.mkdirs()
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            open(release.apkUrl).use { connection ->
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("The download answered with error ${connection.responseCode}")
                }
                partial.outputStream().use { out ->
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            out.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            received += count
                            // Never keep filling the phone with something that isn't the file described.
                            if (received > release.sizeBytes) throw IOException("The download was larger than expected")
                            onProgress(received.toFloat() / release.sizeBytes)
                        }
                    }
                }
            }
            if (received != release.sizeBytes) throw IOException("The download was cut short")
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (release.sha256 != null && actual != release.sha256) throw IOException("The download was damaged")
            if (!partial.renameTo(destination)) throw IOException("The download could not be saved")
        } finally {
            partial.delete()
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        // The default names the phone's model and Android version, which GitHub has no need of.
        setRequestProperty("User-Agent", "DayOne")
    }

    private inline fun <T> HttpURLConnection.use(block: (HttpURLConnection) -> T): T =
        try { block(this) } finally { disconnect() }

    companion object {
        internal fun parse(json: String): Release? {
            val root = JSONObject(json)
            if (root.optBoolean("draft") || root.optBoolean("prerelease")) return null
            val version = root.optString("tag_name").removePrefix("v").ifBlank { return null }
            val assets = root.optJSONArray("assets") ?: return null
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) } ?: return null
            val url = apk.optString("browser_download_url")
            val size = apk.optLong("size")
            if (!url.startsWith("https://github.com/") || size <= 0) return null
            return Release(
                version = version,
                apkUrl = url,
                sizeBytes = size,
                sha256 = apk.optString("digest").takeIf { it.startsWith("sha256:") }
                    ?.removePrefix("sha256:")?.lowercase()
            )
        }
    }
}
