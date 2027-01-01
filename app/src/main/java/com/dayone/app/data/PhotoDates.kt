package com.dayone.app.data

import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Reading a photo's date out of its name or EXIF data, and stamping one into it. */
object PhotoDates {

    private val EXIF_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

    // Digits on either side would mean a longer number (a timestamp, an id) that merely
    // happens to contain something date-shaped. Six more are fine: that's a time of day.
    private val DASHED = Regex("""(?<!\d)(\d{4})-(\d{2})-(\d{2})(?!\d)""")
    private val COMPACT = Regex("""(?<!\d)(20\d{2})(\d{2})(\d{2})(?:\d{6})?(?!\d)""")

    /**
     * Matches DayOne's own `19876_2024-06-01.jpg` and camera names such as
     * `IMG_20240601_083000.jpg`. Dates after [latest] are refused: nobody has photos from
     * the future, so it means the digits were something else.
     */
    fun fromFileName(name: String, latest: LocalDate = LocalDate.now()): LocalDate? =
        (DASHED.findAll(name) + COMPACT.findAll(name))
            .mapNotNull { match ->
                val (year, month, day) = match.destructured
                runCatching { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull()
            }
            .firstOrNull { !it.isAfter(latest) }

    fun fromExif(exif: ExifInterface): LocalDate? {
        val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            ?: return null
        return runCatching { LocalDateTime.parse(raw.trim(), EXIF_FORMAT).toLocalDate() }.getOrNull()
    }

    /**
     * Records when a photo was taken, so gallery apps file it under the right day. Without
     * this a photo copied out today shows up as taken today. Never replaces a date that is
     * already there, and a file that can't carry EXIF is simply left alone.
     */
    fun stamp(file: File, takenAt: LocalDateTime) {
        runCatching {
            val exif = ExifInterface(file.absolutePath)
            if (exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) != null) return
            val text = takenAt.format(EXIF_FORMAT)
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, text)
            exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, text)
            exif.setAttribute(ExifInterface.TAG_DATETIME, text)
            exif.saveAttributes()
        }
    }

    fun hasDate(file: File): Boolean = runCatching {
        ExifInterface(file.absolutePath).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) != null
    }.getOrDefault(false)
}
