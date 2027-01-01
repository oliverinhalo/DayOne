package com.dayone.app.ui.screens

import android.app.Application
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dayone.app.DayOneApp
import com.dayone.app.camera.EdgeMap
import com.dayone.app.camera.FaceCropper
import com.dayone.app.camera.FrameGeometry
import com.dayone.app.camera.PhotoDecoder
import com.dayone.app.data.AppSettings
import com.dayone.app.data.GalleryMigrator
import com.dayone.app.data.GhostReference
import com.dayone.app.data.PhotoDates
import com.dayone.app.data.StreakCalculator
import com.dayone.app.data.db.PhotoEntry
import com.dayone.app.data.db.Project
import com.dayone.app.notify.ReminderScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** A shot that has been processed but not yet committed, while the user reviews it. */
data class PendingShot(
    val processedFile: File,
    val preview: ImageBitmap,
    val face: android.graphics.RectF?,
    /** When the shutter went. Kept because "Save" can be pressed after midnight. */
    val takenAt: LocalDateTime
)

data class CaptureUiState(
    val project: Project? = null,
    val reference: ImageBitmap? = null,
    val referenceOutline: ImageBitmap? = null,
    val referenceLabel: String = "",
    val alreadyCapturedToday: Boolean = false,
    val dayNumber: Int = 1,
    val streak: Int = 0,
    /** From the moment the shutter is pressed until the shot is ready, or saved. */
    val saving: Boolean = false,
    val pending: PendingShot? = null,
    val lastSavedEntry: PhotoEntry? = null,
    val error: String? = null
)

class CaptureViewModel(app: Application) : AndroidViewModel(app) {

    private val repo get() = getApplication<DayOneApp>().repository
    private val settingsRepo get() = getApplication<DayOneApp>().settingsRepository

    private val _state = MutableStateFlow(CaptureUiState())
    val state: StateFlow<CaptureUiState> = _state.asStateFlow()

    val settings: StateFlow<AppSettings> get() = settingsRepo.settings

    private var loadedProjectId: Long = -1

    fun load(projectId: Long) {
        if (loadedProjectId == projectId && _state.value.project != null) return
        loadedProjectId = projectId
        viewModelScope.launch {
            val project = repo.getProject(projectId)
            if (project == null) {
                _state.update { it.copy(error = "This project no longer exists") }
                return@launch
            }
            val entries = repo.getEntries(projectId)
            val today = LocalDate.now().toEpochDay()

            val stats = StreakCalculator.compute(
                capturedDays = entries.map { it.dateEpochDay }.toSet(),
                activeDaysMask = project.activeDaysMask,
                skippedDays = settingsRepo.skippedDays(projectId)
            )

            _state.update {
                it.copy(
                    project = project,
                    alreadyCapturedToday = stats.doneToday,
                    // A retake is still the same day, not the next one.
                    dayNumber = entries.count { entry -> entry.dateEpochDay < today } + 1,
                    streak = stats.current
                )
            }
            loadReference(project, entries)
        }
    }

    /** Re-reads the overlay reference photo, e.g. after the reference setting changes. */
    fun reloadReference() {
        val project = _state.value.project ?: return
        viewModelScope.launch { loadReference(project, repo.getEntries(project.id)) }
    }

    private suspend fun loadReference(project: Project, entries: List<PhotoEntry>) {
        val settings = settingsRepo.current
        val pinnedDay = settingsRepo.pinnedReferenceDay(project.id)
        val today = LocalDate.now().toEpochDay()

        val entry = when (settings.ghostReference) {
            GhostReference.FIRST -> entries.minByOrNull { it.dateEpochDay }
            GhostReference.PINNED -> entries.firstOrNull { it.dateEpochDay == pinnedDay }
                ?: entries.filter { it.dateEpochDay != today }.maxByOrNull { it.dateEpochDay }
            GhostReference.PREVIOUS -> entries.filter { it.dateEpochDay != today }.maxByOrNull { it.dateEpochDay }
                ?: entries.maxByOrNull { it.dateEpochDay }
        }

        if (entry == null) {
            _state.update { it.copy(reference = null, referenceOutline = null, referenceLabel = "") }
            return
        }

        val (bitmap, outline) = withContext(Dispatchers.Default) {
            val decoded = runCatching {
                // Squared the way it is shown everywhere else: the overlay box is square, and
                // an imported portrait photo would otherwise be squashed to fit it.
                PhotoDecoder.decodeUpright(File(entry.filePath), minSide = REFERENCE_SIZE)
                    ?.let { PhotoDecoder.centreSquare(it) }
            }.getOrNull()
            // The outline is precomputed once here rather than per frame - a Sobel pass on
            // every recomposition would make the viewfinder stutter.
            val edges = decoded?.let { runCatching { EdgeMap.build(it) }.getOrNull() }
            decoded to edges
        }

        _state.update {
            it.copy(
                reference = bitmap?.asImageBitmap(),
                referenceOutline = outline?.asImageBitmap(),
                referenceLabel = LocalDate.ofEpochDay(entry.dateEpochDay).toString()
            )
        }
    }

    // ---------------------------------------------------------------- capture

    /**
     * The shutter has been pressed. Returns false if a shot is already on its way, so that
     * a double tap - or a tap during the moment the camera takes to hand the photo over -
     * doesn't take two.
     */
    fun beginCapture(): Boolean {
        val current = _state.value
        if (current.saving || current.pending != null || current.project == null) return false
        _state.update { it.copy(saving = true, error = null) }
        return true
    }

    /** The camera gave up. Called from a background thread. */
    fun captureFailed(rawFile: File, cause: Throwable?) {
        rawFile.delete()
        val detail = cause?.message?.takeIf { it.isNotBlank() }
        _state.update {
            it.copy(saving = false, error = "The camera couldn't take that photo" + (detail?.let { d -> " ($d)" } ?: ""))
        }
    }

    /**
     * Raw capture landed at [rawFile]; face-detect, crop, and either hold it for review
     * or commit it straight away depending on the user's preference.
     *
     * @param viewWidth size of the viewfinder the outlined square was drawn on
     */
    fun processCapture(rawFile: File, reviewFirst: Boolean, viewWidth: Int, viewHeight: Int) {
        val project = _state.value.project
        if (project == null) {
            captureFailed(rawFile, null)
            return
        }
        val takenAt = LocalDateTime.now()
        val exactFrame = settingsRepo.savesExactFrame(project.id)
        viewModelScope.launch {
            // Processed into the cache first: a discarded retake must not clobber a
            // photo that is already saved for today.
            val staged = File(getApplication<Application>().cacheDir, "staged_${System.currentTimeMillis()}.jpg")
            try {
                val result = withContext(Dispatchers.Default) {
                    FaceCropper.processAndSave(
                        srcFile = rawFile,
                        outFile = staged,
                        headFraction = project.headFraction,
                        autoCrop = project.autoCropFace,
                        squareWithoutFace = { width, height ->
                            if (exactFrame) FrameGeometry.frameInImage(width, height, viewWidth, viewHeight)
                            else FrameGeometry.legacySquare(width, height)
                        }
                    ).also { PhotoDates.stamp(staged, takenAt) }
                }
                val preview = withContext(Dispatchers.Default) {
                    PhotoDecoder.decodeUpright(staged, minSide = REFERENCE_SIZE)
                } ?: throw IllegalStateException("The photo could not be read back")

                val shot = PendingShot(staged, preview.asImageBitmap(), result.face, takenAt)
                if (reviewFirst) _state.update { it.copy(saving = false, pending = shot) }
                else commit(shot)
            } catch (cancelled: CancellationException) {
                staged.delete()
                throw cancelled
            } catch (t: Throwable) {
                staged.delete()
                _state.update { it.copy(saving = false, error = t.message ?: "Failed to save photo") }
            } finally {
                rawFile.delete()
            }
        }
    }

    fun confirmPending() {
        val pending = _state.value.pending ?: return
        _state.update { it.copy(pending = null, saving = true, error = null) }
        viewModelScope.launch { commit(pending) }
    }

    fun discardPending() {
        val pending = _state.value.pending ?: return
        pending.processedFile.delete()
        _state.update { it.copy(pending = null, saving = false, error = null) }
    }

    /** Runs to the end even if the screen is closed: by now the photo has been accepted. */
    private suspend fun commit(shot: PendingShot) = withContext(NonCancellable + Dispatchers.IO) {
        val project = _state.value.project ?: return@withContext
        val app = getApplication<DayOneApp>()
        try {
            val day = shot.takenAt.toLocalDate()
            val destination = repo.fileForDay(project, day)
            repo.writePhoto(destination) { out -> shot.processedFile.inputStream().use { it.copyTo(out) } }
            val entry = repo.saveEntry(
                project, day, destination, shot.face,
                capturedAtMillis = shot.takenAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            )
            shot.processedFile.delete()
            settingsRepo.setSkipped(project.id, day.toEpochDay(), false)

            // Everything past this point is a bonus; the photo itself is safe.
            if (settingsRepo.current.saveCopyToGallery) {
                runCatching { GalleryMigrator.copyToGallery(app, project, entry) }
            }
            if (day == LocalDate.now()) runCatching { ReminderScheduler.markDoneToday(app, project.id) }

            _state.update { it.copy(saving = false, alreadyCapturedToday = true, lastSavedEntry = entry) }
        } catch (t: Throwable) {
            // Put the shot back on screen: a full disk shouldn't cost the photo as well.
            _state.update {
                it.copy(saving = false, pending = shot, error = "Not saved: ${t.message ?: "unknown error"}")
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    override fun onCleared() {
        _state.value.pending?.processedFile?.delete()
    }

    // ---------------------------------------------------------------- overlay controls

    fun setGhostAlpha(value: Float) = settingsRepo.update { it.copy(ghostAlpha = value) }

    fun setGhostMode(mode: com.dayone.app.data.GhostMode) {
        settingsRepo.update { it.copy(ghostMode = mode) }
    }

    fun setGhostReference(reference: GhostReference) {
        settingsRepo.update { it.copy(ghostReference = reference) }
        reloadReference()
    }

    fun setGridMode(mode: com.dayone.app.data.GridMode) = settingsRepo.update { it.copy(gridMode = mode) }

    fun setFaceGuide(show: Boolean) = settingsRepo.update { it.copy(showFaceGuide = show) }

    fun setFaceGuideScale(scale: Float) = settingsRepo.update { it.copy(faceGuideScale = scale) }

    fun setGhostScale(scale: Float) = settingsRepo.update {
        if (it.ghostLocked) it else it.copy(ghostScale = scale)
    }

    fun setFaceLight(on: Boolean) = settingsRepo.update { it.copy(faceLight = on) }

    fun setFaceLightIntensity(level: Float) = settingsRepo.update { it.copy(faceLightIntensity = level) }

    fun setGhostFlip(flip: Boolean) = settingsRepo.update { it.copy(ghostFlip = flip) }

    // A locked overlay ignores every gesture. The checks live here as well as in the UI
    // so no future caller can move it behind the lock's back.
    fun nudgeGhost(dx: Float, dy: Float) = settingsRepo.update {
        if (it.ghostLocked) it else it.copy(
            ghostOffsetX = (it.ghostOffsetX + dx).coerceIn(-0.5f, 0.5f),
            ghostOffsetY = (it.ghostOffsetY + dy).coerceIn(-0.5f, 0.5f)
        )
    }

    fun scaleGhost(factor: Float) = settingsRepo.update {
        if (it.ghostLocked) it else it.copy(ghostScale = (it.ghostScale * factor).coerceIn(0.4f, 3f))
    }

    fun resetGhostTransform() = settingsRepo.update {
        it.copy(ghostScale = 1f, ghostOffsetX = 0f, ghostOffsetY = 0f)
    }

    /**
     * Locking also records where the overlay is, so "locked" always has a position to go
     * back to - the whole point is that the alignment you were happy with is recoverable.
     */
    fun setGhostLocked(locked: Boolean) = settingsRepo.update {
        if (locked) {
            it.copy(
                ghostLocked = true,
                ghostSavedScale = it.ghostScale,
                ghostSavedOffsetX = it.ghostOffsetX,
                ghostSavedOffsetY = it.ghostOffsetY,
                hasSavedGhostPosition = true
            )
        } else {
            it.copy(ghostLocked = false)
        }
    }

    fun saveGhostPosition() = settingsRepo.update {
        it.copy(
            ghostSavedScale = it.ghostScale,
            ghostSavedOffsetX = it.ghostOffsetX,
            ghostSavedOffsetY = it.ghostOffsetY,
            hasSavedGhostPosition = true
        )
    }

    fun restoreGhostPosition() = settingsRepo.update {
        if (!it.hasSavedGhostPosition) it else it.copy(
            ghostScale = it.ghostSavedScale,
            ghostOffsetX = it.ghostSavedOffsetX,
            ghostOffsetY = it.ghostSavedOffsetY
        )
    }

    /** Puts a specific transform back - used by Undo after an accidental drag. */
    fun applyGhostTransform(scale: Float, offsetX: Float, offsetY: Float) = settingsRepo.update {
        it.copy(
            ghostScale = scale.coerceIn(0.4f, 3f),
            ghostOffsetX = offsetX.coerceIn(-0.5f, 0.5f),
            ghostOffsetY = offsetY.coerceIn(-0.5f, 0.5f)
        )
    }

    fun setCountdown(seconds: Int) = settingsRepo.update { it.copy(countdownSeconds = seconds) }

    fun rememberLens(front: Boolean) = settingsRepo.update { it.copy(useFrontCamera = front) }

    private companion object {
        /** Shorter side, in pixels, of the photos held in memory for the overlay and review. */
        const val REFERENCE_SIZE = 720
    }
}
