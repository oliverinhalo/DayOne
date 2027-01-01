package com.dayone.app

import com.dayone.app.update.GitHubReleases
import com.dayone.app.update.Release
import com.dayone.app.update.isNewer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread

class UpdatesTest : DeviceTestBase() {

    private val body = ByteArray(200_000) { (it * 31).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }
    private val target get() = File(app.cacheDir, "updates/new.apk")

    /** Just enough of a web server: fixed answers by path, one request per connection. */
    private val pages = mutableMapOf<String, Pair<Int, ByteArray>>()
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val root = "http://127.0.0.1:${server.localPort}"

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    val path = reader.readLine().split(" ")[1]
                    while (reader.readLine().isNotEmpty()) Unit
                    val (status, bytes) = pages[path] ?: (404 to ByteArray(0))
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 $status x\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(bytes)
                        flush()
                    }
                }
            }
        }
    }

    @After fun stopServer() = server.close()

    private fun serve(path: String, status: Int, bytes: ByteArray) {
        pages[path] = status to bytes
    }

    private fun json(
        tag: String = "v2.5",
        url: String = "https://github.com/oliverinhalo/DayOne/releases/download/v2.5/DayOne-v2.5.apk",
        digest: String? = "\"sha256:ABCD\"",
        extra: String = ""
    ) = """{"tag_name":"$tag","draft":false,"prerelease":false,$extra"assets":[
        {"name":"DayOne-v2.5.aab","size":3,"browser_download_url":"https://github.com/x.aab"},
        {"name":"DayOne-v2.5.apk","size":51561348,"digest":$digest,"browser_download_url":"$url"}]}"""

    @Test fun `versions compare as numbers`() {
        assertTrue(isNewer("2.10", "2.9"))
        assertTrue(isNewer("v2.4.1", "2.4"))
        assertTrue(isNewer("3.0", "2.9"))
        assertFalse(isNewer("2.4", "2.4"))
        assertFalse(isNewer("2.4.0", "2.4"))
        assertFalse(isNewer("2.3", "2.4"))
        assertFalse(isNewer("nightly", "2.4"))
    }

    @Test fun `the apk is picked out of a release, not the bundle`() {
        val release = GitHubReleases.parse(json())!!
        assertEquals("2.5", release.version)
        assertEquals(51561348L, release.sizeBytes)
        assertEquals("abcd", release.sha256)
        assertTrue(release.apkUrl.endsWith("DayOne-v2.5.apk"))
    }

    @Test fun `a release without a checksum is still usable`() =
        assertNull(GitHubReleases.parse(json(digest = "null"))!!.sha256)

    @Test fun `unusable releases are ignored`() {
        assertNull(GitHubReleases.parse(json(url = "https://example.com/DayOne.apk")))
        assertNull(GitHubReleases.parse("""{"tag_name":"v9","assets":[]}"""))
        assertNull(GitHubReleases.parse("""{"tag_name":"v9","prerelease":true,"assets":[]}"""))
        assertNull(GitHubReleases.parse("{}"))
    }

    @Test fun `asking for the latest release`() {
        serve("/latest", 200, json().toByteArray())
        serve("/none", 404, "{}".toByteArray())
        serve("/broken", 500, "{}".toByteArray())
        assertNotNull(GitHubReleases("$root/latest").latest())
        assertNull(GitHubReleases("$root/none").latest())
        assertThrows(IOException::class.java) { GitHubReleases("$root/broken").latest() }
    }

    @Test fun `a good download is kept`() {
        serve("/apk", 200, body)
        var progress = 0f
        GitHubReleases().download(Release("2.5", "$root/apk", body.size.toLong(), sha), target) { progress = it }
        assertArrayEquals(body, target.readBytes())
        assertEquals(1f, progress, 0f)
    }

    @Test fun `a wrong download leaves nothing behind`() {
        serve("/apk", 200, body)
        val size = body.size.toLong()
        listOf(
            Release("2.5", "$root/apk", size, "0".repeat(64)),
            Release("2.5", "$root/apk", size - 1, null),
            Release("2.5", "$root/apk", size + 1, null),
            Release("2.5", "$root/missing", size, null)
        ).forEach { release ->
            assertThrows(IOException::class.java) { GitHubReleases().download(release, target) {} }
            assertTrue(target.parentFile!!.listFiles()!!.isEmpty())
        }
    }

    @Test fun `a file that isn't an app is refused`() {
        val notAnApk = File(app.cacheDir, "x.apk").apply { writeBytes(body) }
        assertEquals("The update isn't a working app file", app.updates.problemWith(notAnApk))
    }
}
