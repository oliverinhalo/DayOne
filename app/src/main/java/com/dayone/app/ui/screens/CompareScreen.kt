package com.dayone.app.ui.screens

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.dayone.app.DayOneApp
import com.dayone.app.camera.PhotoDecoder
import com.dayone.app.data.db.PhotoEntry
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val dayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")

private val PhotoEntry.date: LocalDate get() = LocalDate.ofEpochDay(dateEpochDay)

/**
 * Two days on top of each other with a divider to drag between them. Starts on the first
 * and latest photos, which is the comparison most people open this for.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompareScreen(
    projectId: Long,
    onBack: () -> Unit,
    viewModel: CompareViewModel = viewModel()
) {
    LaunchedEffect(projectId) { viewModel.load(projectId) }
    val context = LocalContext.current
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var leftDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var rightDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var choosingLeft by rememberSaveable { mutableStateOf(true) }
    var divider by rememberSaveable { mutableFloatStateOf(0.5f) }
    var sharing by remember { mutableStateOf(false) }

    val left = entries.firstOrNull { it.dateEpochDay == leftDay } ?: entries.firstOrNull()
    val right = entries.firstOrNull { it.dateEpochDay == rightDay } ?: entries.lastOrNull()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Compare") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (left != null && right != null) {
                        IconButton(
                            enabled = !sharing,
                            onClick = {
                                sharing = true
                                scope.launch {
                                    val shared = runCatching { shareSideBySide(context, left, right) }
                                    sharing = false
                                    if (shared.isFailure) snackbarHostState.showSnackbar("Couldn't make the picture to share")
                                }
                            }
                        ) {
                            if (sharing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Default.Share, contentDescription = "Share side by side")
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        if (left == null || right == null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text("No photos yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            DividedPhotos(
                left = left,
                right = right,
                divider = divider,
                onDividerChange = { divider = it },
                modifier = Modifier
                    // Kept short enough that the days below stay reachable in landscape.
                    .widthIn(max = 480.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            Spacer(Modifier.height(8.dp))
            Text(
                gapLabel(left.date, right.date),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SideCard("Left", left.date, choosingLeft, Modifier.weight(1f)) { choosingLeft = true }
                IconButton(onClick = {
                    leftDay = right.dateEpochDay
                    rightDay = left.dateEpochDay
                }) {
                    Icon(Icons.Default.SwapHoriz, contentDescription = "Swap sides")
                }
                SideCard("Right", right.date, !choosingLeft, Modifier.weight(1f)) { choosingLeft = false }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                "Pick a day for the ${if (choosingLeft) "left" else "right"} side",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))

            val chosen = if (choosingLeft) left else right
            val listState = rememberLazyListState()
            LaunchedEffect(choosingLeft, entries.size) {
                listState.scrollToItem((entries.indexOfFirst { it.id == chosen.id } - 1).coerceAtLeast(0))
            }
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 24.dp)
            ) {
                itemsIndexed(entries, key = { _, entry -> entry.id }) { _, entry ->
                    val selected = entry.id == chosen.id
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        AsyncImage(
                            model = entry.filePath,
                            contentDescription = entry.date.format(dayFormat),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .then(
                                    if (selected) Modifier.border(
                                        2.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)
                                    ) else Modifier
                                )
                                .clickable {
                                    if (choosingLeft) leftDay = entry.dateEpochDay else rightDay = entry.dateEpochDay
                                }
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            entry.date.format(DateTimeFormatter.ofPattern("d MMM")),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SideCard(
    side: String,
    date: LocalDate,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                else Modifier
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(side, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(date.format(dayFormat), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun DividedPhotos(
    left: PhotoEntry,
    right: PhotoEntry,
    divider: Float,
    onDividerChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        val fullWidth = maxWidth
        val widthPx = constraints.maxWidth.toFloat()
        fun moveTo(value: Float) = onDividerChange(value.coerceIn(0f, 1f))

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(widthPx) { detectTapGestures { moveTo(it.x / widthPx) } }
                // Follows the finger itself, so the line stays under it however fast it moves.
                .pointerInput(widthPx) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        moveTo(change.position.x / widthPx)
                    }
                }
                .semantics {
                    contentDescription = "${left.date.format(dayFormat)} on the left, " +
                        "${right.date.format(dayFormat)} on the right"
                    progressBarRangeInfo = ProgressBarRangeInfo(divider, 0f..1f)
                    setProgress { moveTo(it); true }
                }
        ) {
            AsyncImage(
                model = right.filePath,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            AsyncImage(
                model = left.filePath,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        clipRect(right = size.width * divider) { this@drawWithContent.drawContent() }
                    }
            )

            val x = fullWidth * divider
            Box(
                Modifier
                    .offset(x = x - 1.5.dp)
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(Color.White)
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = x - 20.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.SwapHoriz, contentDescription = null, tint = Color.Black)
            }

            if (divider > 0.3f) DateTag(left.date, Modifier.align(Alignment.BottomStart))
            if (divider < 0.7f) DateTag(right.date, Modifier.align(Alignment.BottomEnd))
        }
    }
}

@Composable
private fun DateTag(date: LocalDate, modifier: Modifier = Modifier) {
    Surface(
        color = Color.Black.copy(alpha = 0.5f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.padding(10.dp)
    ) {
        Text(
            date.format(dayFormat),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/** "Same day", "12 days apart", "1 year, 3 months apart". */
internal fun gapLabel(a: LocalDate, b: LocalDate): String {
    val from = minOf(a, b)
    val to = maxOf(a, b)
    fun count(n: Long, unit: String) = if (n == 1L) "1 $unit" else "$n ${unit}s"
    val years = ChronoUnit.YEARS.between(from, to)
    val months = ChronoUnit.MONTHS.between(from, to) % 12
    return when {
        from == to -> "Same day"
        years > 0 && months > 0 -> "${count(years, "year")}, ${count(months, "month")} apart"
        years > 0 -> "${count(years, "year")} apart"
        months > 2 -> "${count(months, "month")} apart"
        else -> "${count(ChronoUnit.DAYS.between(from, to), "day")} apart"
    }
}

/** Both photos next to each other with their dates, as one picture anyone can open. */
private suspend fun shareSideBySide(context: Context, left: PhotoEntry, right: PhotoEntry) {
    val side = 1080
    val caption = 120
    val file = withContext(Dispatchers.IO) {
        val sheet = Bitmap.createBitmap(side * 2, side + caption, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(android.graphics.Color.BLACK)
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 52f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        listOf(left, right).forEachIndexed { index, entry ->
            val photo = checkNotNull(PhotoDecoder.decodeUpright(File(entry.filePath), minSide = side))
            val square = PhotoDecoder.centreSquare(photo)
            val x = index * side.toFloat()
            canvas.drawBitmap(
                square, Rect(0, 0, square.width, square.height), RectF(x, 0f, x + side, side.toFloat()), smooth
            )
            square.recycle()
            canvas.drawText(entry.date.format(dayFormat), x + side / 2f, side + caption * 0.65f, text)
        }
        val out = File(context.cacheDir, "compare.jpg")
        out.outputStream().use { sheet.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        sheet.recycle()
        out
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    context.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "image/jpeg"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            "Share comparison"
        )
    )
}

class CompareViewModel(app: Application) : AndroidViewModel(app) {

    private val _entries = MutableStateFlow<List<PhotoEntry>>(emptyList())
    val entries: StateFlow<List<PhotoEntry>> = _entries.asStateFlow()

    private var loadedProjectId = -1L

    fun load(projectId: Long) {
        if (loadedProjectId == projectId) return
        loadedProjectId = projectId
        viewModelScope.launch {
            getApplication<DayOneApp>().repository.observeEntries(projectId).collect { _entries.value = it }
        }
    }
}
