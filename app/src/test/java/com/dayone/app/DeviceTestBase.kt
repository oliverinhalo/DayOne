package com.dayone.app

import android.app.AlarmManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.dayone.app.data.db.AppDatabase
import com.dayone.app.data.db.PhotoEntry
import com.dayone.app.data.db.Project
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** A fresh install for each test: empty database, default settings, no photos. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
// Real image decoding; the default pretends any file at all is a valid picture.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class DeviceTestBase {

    protected lateinit var app: DayOneApp
    protected val repo get() = app.repository
    protected val settings get() = app.settingsRepository

    @Before
    fun start() {
        app = ApplicationProvider.getApplicationContext()
        // Start-up arms the alarms in the background; let that finish before looking at them.
        runBlocking { repo.getAllProjects() }
    }

    @After
    fun stop() {
        // The database is a process-wide singleton, and one process runs every test here.
        AppDatabase.getInstance(app).close()
        AppDatabase::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }.set(null, null)
    }

    protected fun jpeg(name: String = "photo.jpg", width: Int = 40, height: Int = 60): File {
        val file = File(app.cacheDir, name)
        file.outputStream().use {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
        }
        return file
    }

    protected suspend fun addPhoto(project: Project, date: LocalDate, note: String? = null, favorite: Boolean = false): PhotoEntry {
        val file = checkNotNull(repo.copyFileToProject(project, Uri.fromFile(jpeg()), app, date))
        return repo.saveEntry(
            project, date, file, face = null, note = note, favorite = favorite,
            capturedAtMillis = date.toEpochDay() * 86_400_000L + 1234
        )
    }

    protected fun alarms(): List<Long> =
        shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.map { it.triggerAtMs }.sorted()
}
