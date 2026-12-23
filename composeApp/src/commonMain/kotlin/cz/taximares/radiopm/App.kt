package cz.taximares.radiopm

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val StopRed = Color(0xFFE53935)
private val PlayGreen = Color(0xFF00C853)

private val UI_WIN_1250_TABLE = charArrayOf(
    '\u20AC', ' ', '\u201A', ' ', '\u201E', '\u2026', '\u2020', '\u2021',
    ' ', '\u2030', '\u0160', '\u2039', '\u015A', '\u0164', '\u017D', '\u0179',
    '\u00C9', '\u2018', '\u2019', '\u201C', '\u201D', '\u2022', '\u2013', '\u2014',
    ' ', '\u2122', '\u0161', '\u203A', '\u015B', '\u0165', '\u017E', '\u017A',
    '\u00A0', '\u02C7', '\u02D8', '\u0141', '\u00A4', '\u0104', '\u00A6', '\u00A7',
    '\u00A8', '\u00A9', '\u015E', '\u00AB', '\u00AC', '\u00AD', '\u00AE', '\u017B',
    '\u00B0', '\u00B1', '\u02DB', '\u0142', '\u00B4', '\u00B5', '\u00B6', '\u00B7',
    '\u00B8', '\u0105', '\u015F', '\u00BB', '\u013D', '\u02DD', '\u013E', '\u017C',
    '\u0154', '\u00C1', '\u00C2', '\u0102', '\u00C4', '\u0139', '\u0106', '\u00C7',
    '\u010C', '\u00C9', '\u0118', '\u00CB', '\u011A', '\u00CD', '\u00CE', '\u010E',
    '\u0110', '\u0143', '\u0147', '\u00D3', '\u00D4', '\u0150', '\u00D6', '\u00D7',
    '\u0158', '\u016E', '\u00DA', '\u0170', '\u00DC', '\u00DD', '\u0162', '\u00DF',
    '\u0155', '\u00E1', '\u00E2', '\u0103', '\u00E4', '\u013A', '\u0107', '\u00E7',
    '\u010D', '\u00E9', '\u0119', '\u00EB', '\u011B', '\u00ED', '\u00EE', '\u010F',
    '\u0111', '\u0144', '\u0148', '\u00F3', '\u00F4', '\u0151', '\u00F6', '\u00F7',
    '\u0159', '\u016F', '\u00FA', '\u0171', '\u00FC', '\u00FD', '\u0163', '\u02D9'
)

private val UI_DEC_ENTITY_REGEX = Regex("&#(\\d+);")
private val UI_HEX_ENTITY_REGEX = Regex("&#[xX]([0-9a-fA-F]+);")

private val DarkAppColors = darkColorScheme(
    primary = Color(0xFFFFD54F),
    secondary = Color(0xFF4DD0E1),
    background = Color(0xFF07131E),
    surface = Color(0xFF0E2233),
    onPrimary = Color(0xFF121212),
    onSecondary = Color(0xFF061621),
    onBackground = Color.White,
    onSurface = Color.White
)

private val LightAppColors = lightColorScheme(
    primary = Color(0xFFB26A00),
    secondary = Color(0xFF007791),
    background = Color(0xFFEAF4FC),
    surface = Color.White,
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color(0xFF0A1E2E),
    onSurface = Color(0xFF0A1E2E)
)

private fun filterSongRds(isPlaying: Boolean, rawRds: String, stationName: String): String {
    if (!isPlaying) return ""
    var clean = rawRds.trim()
    if (clean.isEmpty()) return ""

    if (clean.contains("&#")) {
        clean = UI_DEC_ENTITY_REGEX.replace(clean) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code in 32..0x10FFFF) code.toChar().toString() else m.value
        }
        clean = UI_HEX_ENTITY_REGEX.replace(clean) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null && code in 32..0x10FFFF) code.toChar().toString() else m.value
        }
    }

    if (clean.any { it.code in 0x80..0xFF && UI_WIN_1250_TABLE[it.code - 0x80] != it }) {
        val sb = StringBuilder(clean.length)
        for (ch in clean) {
            if (ch.code in 0x80..0xFF) sb.append(UI_WIN_1250_TABLE[ch.code - 0x80]) else sb.append(ch)
        }
        clean = sb.toString()
    }

    if (clean.equals("Vyber stanici a stiskni Play", ignoreCase = true)) return ""
    if (clean.equals("Živé vysílání", ignoreCase = true)) return ""
    if (clean.endsWith("— živé vysílání", ignoreCase = true)) return ""
    if (clean.endsWith("- živé vysílání", ignoreCase = true)) return ""
    if (clean.equals(stationName.trim(), ignoreCase = true)) return ""
    return clean
}

@Composable
fun App() {
    val isDark = isSystemInDarkTheme()
    val palette = remember(isDark) { getPalette(isDark) }
    val colorScheme = if (isDark) DarkAppColors else LightAppColors

    MaterialTheme(colorScheme = colorScheme) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(colors = palette.bgGradient))
        ) {
            val celkovaSirka = maxWidth
            val celkovaVyska = maxHeight
            val isWatchScreen = celkovaSirka < 300.dp || celkovaVyska < 300.dp
            if (isWatchScreen) {
                WatchRadioScreen()
            } else {
                LaunchedEffect(Unit) {
                    RadioController.setWatchStationListOpen(false)
                }
                PhoneRadioScreen(palette = palette)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WatchRadioScreen() {
    val isPlaying by RadioController.isPlaying.collectAsState()
    val currentStation by RadioController.currentStation.collectAsState()
    val rdsText by RadioController.rdsText.collectAsState()
    val allStations by RadioController.allStations.collectAsState()
    val presets by RadioController.presets.collectAsState()
    val stationIcons by RadioController.stationIcons.collectAsState()
    val volumePercent by RadioController.volumePercent.collectAsState()
    val isListOpen by RadioController.isWatchStationListOpen.collectAsState()
    val scrollEvent by RadioController.watchListScrollEvent.collectAsState()
    val playbackMode by RadioController.playbackMode.collectAsState()
    val currentAudiobook by RadioController.currentAudiobook.collectAsState()
    val audiobookPosMs by RadioController.audiobookPositionMs.collectAsState()

    val goldAccent = Color(0xFFFFD54F)
    val cyanAccent = Color(0xFF4DD0E1)

    val displayRds = remember(isPlaying, rdsText, currentStation.name, playbackMode, audiobookPosMs) {
        if (playbackMode == PlaybackMode.AUDIOBOOK) {
            formatAudioDuration(audiobookPosMs)
        } else {
            filterSongRds(isPlaying, rdsText, currentStation.name)
        }
    }

    LaunchedEffect(currentStation.faviconUrl) {
        if (currentStation.faviconUrl.isNotBlank()) {
            RadioController.requestStationIcon(currentStation.faviconUrl)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF060D14)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
            val strokeWidth = 5.dp.toPx()
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
            drawArc(
                color = Color.White.copy(alpha = 0.10f),
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            val sweep = (volumePercent.coerceIn(0, 100) / 100f) * 270f
            drawArc(
                brush = Brush.sweepGradient(listOf(cyanAccent, goldAccent, cyanAccent)),
                startAngle = 135f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }

        if (!isListOpen) {
            val watchTitle = if (playbackMode == PlaybackMode.AUDIOBOOK) {
                currentAudiobook?.title ?: currentStation.name
            } else {
                currentStation.name
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 10.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "Hlasitost $volumePercent %",
                        color = cyanAccent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = watchTitle,
                        color = goldAccent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = displayRds.ifEmpty { " " },
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (displayRds.isNotEmpty()) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .clickable { RadioController.playPreviousStation() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("⏮", color = Color.White, fontSize = 15.sp)
                    }
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(if (isPlaying) StopRed else PlayGreen)
                            .border(2.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                            .clickable { RadioController.togglePlayback() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isPlaying) "■" else "▶",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .clickable { RadioController.playNextStation() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("⏭", color = Color.White, fontSize = 15.sp)
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.14f))
                        .border(1.dp, goldAccent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .clickable { RadioController.setWatchStationListOpen(true) }
                        .padding(horizontal = 14.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Stanice (${allStations.size})",
                        color = goldAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        } else {
            val listState = rememberLazyListState()
            val favoriteStations = remember(presets) { presets.filterNotNull() }
            val combinedList = remember(favoriteStations, allStations) {
                (favoriteStations + allStations).distinctBy { it.id }
            }
            LaunchedEffect(scrollEvent.first) {
                if (scrollEvent.first != 0L) listState.scrollBy(scrollEvent.second * 95f)
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.15f))
                        .clickable { RadioController.setWatchStationListOpen(false) }
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Zpět na přehrávač",
                        color = cyanAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    items(combinedList.size) { idx ->
                        val station = combinedList[idx]
                        val selected = playbackMode == PlaybackMode.RADIO &&
                            (station.id == currentStation.id || station.name == currentStation.name)
                        val isFav = favoriteStations.any { it.id == station.id || it.name == station.name }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) goldAccent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.08f))
                                .border(1.dp, if (selected) goldAccent else Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
                                .clickable {
                                    RadioController.selectAndPlayStation(station)
                                    RadioController.setWatchStationListOpen(false)
                                }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StationLogo(
                                station = station,
                                size = 24.dp,
                                isSelected = selected,
                                iconBytes = stationIcons[station.faviconUrl]
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isFav) "★ ${station.name}" else station.name,
                                color = if (selected) goldAccent else Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhoneRadioScreen(palette: LiquidThemePalette) {
    val isPlaying by RadioController.isPlaying.collectAsState()
    val statusMessage by RadioController.statusMessage.collectAsState()
    val rdsText by RadioController.rdsText.collectAsState()
    val currentStation by RadioController.currentStation.collectAsState()
    val presets by RadioController.presets.collectAsState()
    val allStations by RadioController.allStations.collectAsState()
    val stationIcons by RadioController.stationIcons.collectAsState()
    val isUpdatingStations by RadioController.isUpdatingStations.collectAsState()
    val sleepMinutes by RadioController.sleepTimerRemainingMinutes.collectAsState()
    val isPreAlarmEnabled by RadioController.isPreAlarmEnabled.collectAsState()
    val preAlarmLabel by RadioController.preAlarmLabel.collectAsState()

    val playbackMode by RadioController.playbackMode.collectAsState()
    val audiobooks by RadioController.audiobooks.collectAsState()
    val audiobookCovers by RadioController.audiobookCovers.collectAsState()
    val currentAudiobook by RadioController.currentAudiobook.collectAsState()
    val audiobookPositionMs by RadioController.audiobookPositionMs.collectAsState()
    val audiobookDurationMs by RadioController.audiobookDurationMs.collectAsState()
    val isImportingAudiobooks by RadioController.isImportingAudiobooks.collectAsState()

    val isBookMode = playbackMode == PlaybackMode.AUDIOBOOK
    val displayRds = remember(isPlaying, rdsText, currentStation.name) {
        filterSongRds(isPlaying, rdsText, currentStation.name)
    }
    val groupedBooks = remember(audiobooks, currentAudiobook?.id) {
        groupAudiobooksIntoBooks(audiobooks, currentAudiobook?.id)
    }
    val booksCount = groupedBooks.size
    val resumeCandidate = remember(audiobooks, currentAudiobook) {
        findBestResumeAudiobook(audiobooks, currentAudiobook)
    }
    val currentBookProgressLabel = remember(groupedBooks, currentAudiobook?.id) {
        val cur = currentAudiobook
        if (cur == null) {
            ""
        } else {
            val grp = groupedBooks.find { it.key == cur.effectiveBookKey() }
            if (grp != null && grp.chapters.size > 1) {
                val idx = grp.chapters.indexOfFirst { it.id == cur.id }
                val partTxt = if (idx >= 0) "Díl ${idx + 1} z ${grp.chapters.size}" else "${grp.chapters.size} dílů"
                if (cur.groupTitle.isNotBlank()) "${cur.groupTitle} • $partTxt" else partTxt
            } else {
                cur.groupTitle
            }
        }
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var showAudiobooksInDrawer by remember { mutableStateOf(false) }
    var radioSearchQuery by remember { mutableStateOf("") }
    var selectedGenreFilter by remember { mutableStateOf(RadioGenre.ALL) }
    var selectedCountryFilter by remember { mutableStateOf("ALL") }
    var bookSearchQuery by remember { mutableStateOf("") }
    var stationForPresetDialog by remember { mutableStateOf<RadioStation?>(null) }
    var stationForQualityDialog by remember { mutableStateOf<RadioStation?>(null) }

    val rightBadgeText = if (isBookMode) {
        val ext = currentAudiobook?.extension?.uppercase() ?: "AUDIO"
        if (currentAudiobook?.zipEntryPath?.isNotEmpty() == true) "$ext • ZIP" else ext
    } else {
        currentStation.qualityLabel
    }

    var headerTitleSizeSp by remember(isBookMode, rightBadgeText) { mutableStateOf(17f) }

    LaunchedEffect(currentStation.faviconUrl) {
        if (currentStation.faviconUrl.isNotBlank()) {
            RadioController.requestStationIcon(currentStation.faviconUrl)
        }
    }

    val filteredStations = remember(allStations, radioSearchQuery, selectedGenreFilter, selectedCountryFilter) {
        val trimmed = radioSearchQuery.trim()
        val normQ = if (trimmed.isNotEmpty()) normalizeSearchText(trimmed) else ""
        allStations.filter { st ->
            val countryOk = selectedCountryFilter == "ALL" || st.countryCode.equals(selectedCountryFilter, ignoreCase = true)
            val genreOk = stationMatchesGenre(st, selectedGenreFilter)
            val queryOk = normQ.isEmpty() || normalizeSearchText(st.name).contains(normQ)
            countryOk && genreOk && queryOk
        }
    }

    val genreEntries = remember { RadioGenre.entries }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = palette.drawerBg,
                drawerContentColor = palette.primaryText,
                modifier = Modifier.width(346.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (showAudiobooksInDrawer) "Knihovna audioknih" else "Katalog CZ a SK rádií",
                                color = palette.goldAccent,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (showAudiobooksInDrawer) {
                                    "$booksCount knih (${audiobooks.size} dílů)"
                                } else if (isUpdatingStations) {
                                    "Aktualizuji CZ + SK seznam..."
                                } else if (selectedGenreFilter == RadioGenre.ALL && selectedCountryFilter == "ALL" && radioSearchQuery.isBlank()) {
                                    "${allStations.size} stanic v databázi"
                                } else {
                                    "Zobrazeno ${filteredStations.size} z ${allStations.size} stanic"
                                },
                                color = palette.secondaryText,
                                fontSize = 12.sp,
                                maxLines = 1
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        if (!showAudiobooksInDrawer) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.cardBg)
                                    .border(1.dp, palette.cardBorder, RoundedCornerShape(10.dp))
                                    .clickable { RadioController.refreshOnlineStations() }
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "↻",
                                    color = palette.cyanAccent,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.goldAccent.copy(alpha = 0.20f))
                                .border(1.dp, palette.goldAccent.copy(alpha = 0.70f), RoundedCornerShape(10.dp))
                                .clickable { showAudiobooksInDrawer = !showAudiobooksInDrawer }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (showAudiobooksInDrawer) "📻 Rádia" else "📚 Audioknihy",
                                color = palette.goldAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    if (showAudiobooksInDrawer) {
                        ColumnAudiobookCatalog(
                            palette = palette,
                            audiobooks = audiobooks,
                            audiobookCovers = audiobookCovers,
                            currentAudiobook = currentAudiobook,
                            playbackMode = playbackMode,
                            isImporting = isImportingAudiobooks,
                            searchQuery = bookSearchQuery,
                            onSearchQueryChange = { bookSearchQuery = it },
                            onSelectAudiobook = { chosen ->
                                RadioController.selectAndPlayAudiobook(chosen)
                                scope.launch { drawerState.close() }
                            },
                            onRestartBook = { grpKey ->
                                RadioController.restartAudiobookGroup(grpKey)
                                scope.launch { drawerState.close() }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedTextField(
                                value = radioSearchQuery,
                                onValueChange = { radioSearchQuery = it },
                                placeholder = { Text("Hledat stanici...", fontSize = 13.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = palette.primaryText,
                                    unfocusedTextColor = palette.primaryText,
                                    focusedBorderColor = palette.goldAccent,
                                    unfocusedBorderColor = palette.cardBorder,
                                    focusedPlaceholderColor = palette.secondaryText,
                                    unfocusedPlaceholderColor = palette.secondaryText
                                )
                            )

                            Box(
                                modifier = Modifier
                                    .height(54.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selectedCountryFilter == "ALL") palette.cardBg
                                        else palette.cyanAccent.copy(alpha = 0.22f)
                                    )
                                    .border(
                                        1.dp,
                                        if (selectedCountryFilter == "ALL") palette.cardBorder else palette.cyanAccent,
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        selectedCountryFilter = when (selectedCountryFilter) {
                                            "ALL" -> "CZ"
                                            "CZ" -> "SK"
                                            else -> "ALL"
                                        }
                                    }
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = when (selectedCountryFilter) {
                                        "CZ" -> "Jen CZ"
                                        "SK" -> "Jen SK"
                                        else -> "CZ + SK"
                                    },
                                    color = if (selectedCountryFilter == "ALL") palette.primaryText else palette.cyanAccent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(horizontal = 2.dp)
                        ) {
                            items(genreEntries.size) { gIdx ->
                                val genre = genreEntries[gIdx]
                                val active = selectedGenreFilter == genre
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(
                                            if (active) palette.goldAccent.copy(alpha = 0.26f)
                                            else palette.cardBg
                                        )
                                        .border(
                                            width = if (active) 1.5.dp else 1.dp,
                                            color = if (active) palette.goldAccent else palette.cardBorder,
                                            shape = RoundedCornerShape(18.dp)
                                        )
                                        .clickable { selectedGenreFilter = genre }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = genre.chipLabel,
                                        color = if (active) palette.goldAccent else palette.primaryText,
                                        fontSize = 12.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        if (filteredStations.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "Žádná stanice neodpovídá zvolenému filtru.",
                                        color = palette.secondaryText,
                                        fontSize = 14.sp,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(palette.cyanAccent.copy(alpha = 0.18f))
                                            .border(1.dp, palette.cyanAccent, RoundedCornerShape(10.dp))
                                            .clickable {
                                                selectedGenreFilter = RadioGenre.ALL
                                                selectedCountryFilter = "ALL"
                                                radioSearchQuery = ""
                                            }
                                            .padding(horizontal = 12.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            text = "Zrušit filtry",
                                            color = palette.cyanAccent,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 20.dp)
                            ) {
                                items(filteredStations.size, key = { filteredStations[it].id }) { index ->
                                    val station = filteredStations[index]
                                    val isSelected = !isBookMode &&
                                        (station.id == currentStation.id ||
                                            (station.countryCode == currentStation.countryCode && station.name == currentStation.name))
                                    GlassCardBox(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                RadioController.selectAndPlayStation(station)
                                                scope.launch { drawerState.close() }
                                            },
                                        borderColor = if (isSelected) palette.goldAccent else palette.cardBorder,
                                        backgroundColor = if (isSelected) palette.activeCardBg else palette.cardBg
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            StationLogo(
                                                station = station,
                                                size = 42.dp,
                                                isSelected = isSelected,
                                                iconBytes = stationIcons[station.faviconUrl]
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = station.name,
                                                    color = if (isSelected) palette.goldAccent else palette.primaryText,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${station.countryCode} • ${station.genre.title} • ${station.qualityLabel}",
                                                    color = palette.secondaryText,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (station.variants.size > 1) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(palette.cyanAccent.copy(alpha = 0.16f))
                                                        .clickable { stationForQualityDialog = station }
                                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                                ) {
                                                    Text(
                                                        text = "Kvalita",
                                                        color = palette.cyanAccent,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(6.dp))
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(palette.goldAccent.copy(alpha = 0.18f))
                                                    .clickable { stationForPresetDialog = station }
                                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                            ) {
                                                Text(
                                                    text = "Předvolba",
                                                    color = palette.goldAccent,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    GlassCardBox(
                        modifier = Modifier.clickable {
                            showAudiobooksInDrawer = isBookMode
                            scope.launch { drawerState.open() }
                        },
                        borderColor = palette.goldAccent.copy(alpha = 0.5f),
                        backgroundColor = palette.cardBg
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "☰",
                                color = palette.goldAccent,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (isBookMode) "Audioknihy" else "Stanice",
                                color = palette.primaryText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    Text(
                        text = "RÁDIO PM",
                        color = palette.goldAccent,
                        fontSize = headerTitleSizeSp.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Visible,
                        textAlign = TextAlign.Center,
                        onTextLayout = { layoutResult ->
                            if (layoutResult.hasVisualOverflow && headerTitleSizeSp > 11f) {
                                headerTitleSizeSp -= 0.5f
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    )

                    GlassCardBox(
                        modifier = Modifier.clickable {
                            if (isBookMode) {
                                showAudiobooksInDrawer = true
                                scope.launch { drawerState.open() }
                            } else if (currentStation.variants.size > 1) {
                                stationForQualityDialog = currentStation
                            } else {
                                RadioController.refreshOnlineStations()
                            }
                        },
                        borderColor = palette.cyanAccent.copy(alpha = 0.45f),
                        backgroundColor = palette.cardBg
                    ) {
                        Text(
                            text = rightBadgeText,
                            color = palette.cyanAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (!isBookMode) palette.activeCardBg else palette.cardBg)
                            .border(
                                width = if (!isBookMode) 1.5.dp else 1.dp,
                                color = if (!isBookMode) palette.goldAccent else palette.cardBorder,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                if (isBookMode) {
                                    RadioController.switchToRadioMode(isPlaying)
                                } else {
                                    showAudiobooksInDrawer = false
                                    scope.launch { drawerState.open() }
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "📻 Živé rádio",
                            color = if (!isBookMode) palette.goldAccent else palette.secondaryText,
                            fontSize = 12.sp,
                            fontWeight = if (!isBookMode) FontWeight.ExtraBold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    val bookTabLabel = remember(audiobooks.size, resumeCandidate) {
                        when {
                            audiobooks.isEmpty() -> "📚 Audioknihy (+)"
                            resumeCandidate != null && resumeCandidate.positionMs > 0L -> {
                                "📚 ${resumeCandidate.effectiveBookTitle()} (${formatAudioDuration(resumeCandidate.positionMs)})"
                            }
                            resumeCandidate != null -> "📚 ${resumeCandidate.effectiveBookTitle()}"
                            else -> "📚 Audioknihy ($booksCount)"
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1.25f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isBookMode) palette.activeCardBg else palette.cardBg)
                            .border(
                                width = if (isBookMode) 1.5.dp else 1.dp,
                                color = if (isBookMode) palette.goldAccent else palette.cardBorder,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable {
                                if (audiobooks.isEmpty()) {
                                    showAudiobooksInDrawer = true
                                    scope.launch { drawerState.open() }
                                } else if (!isBookMode) {
                                    RadioController.switchToAudiobookMode(isPlaying)
                                } else {
                                    showAudiobooksInDrawer = true
                                    scope.launch { drawerState.open() }
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = bookTabLabel,
                            color = if (isBookMode) palette.goldAccent else palette.secondaryText,
                            fontSize = 12.sp,
                            fontWeight = if (isBookMode) FontWeight.ExtraBold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            GlassCardBox(
                modifier = Modifier.fillMaxWidth(),
                borderColor = if (isPlaying) palette.goldAccent.copy(alpha = 0.75f) else palette.cardBorder,
                backgroundColor = palette.cardBg
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isBookMode) {
                            val activeCoverKey = currentAudiobook?.effectiveCoverKey().orEmpty()
                            BookCoverIcon(
                                representativeItem = currentAudiobook,
                                title = currentAudiobook?.effectiveBookTitle() ?: "Audiokniha",
                                coverBytes = audiobookCovers[activeCoverKey],
                                width = 50.dp,
                                height = 64.dp,
                                isActive = isPlaying,
                                isPlayed = currentAudiobook?.isPlayed == true
                            )
                        } else {
                            StationLogo(
                                station = currentStation,
                                size = 56.dp,
                                isSelected = isPlaying,
                                iconBytes = stationIcons[currentStation.faviconUrl]
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = statusMessage,
                                color = if (isPlaying) PlayGreen else palette.secondaryText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isBookMode) (currentAudiobook?.title ?: "Audiokniha") else currentStation.name,
                                color = palette.goldAccent,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .basicMarquee(iterations = Int.MAX_VALUE)
                            )
                            if (isBookMode && currentBookProgressLabel.isNotBlank()) {
                                Text(
                                    text = currentBookProgressLabel,
                                    color = palette.secondaryText,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else if (!isBookMode) {
                                Text(
                                    text = "${currentStation.countryCode} • ${currentStation.genre.title}",
                                    color = palette.secondaryText,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (isBookMode) {
                        AudiobookPlayerBox(
                            palette = palette,
                            positionMs = audiobookPositionMs,
                            durationMs = audiobookDurationMs
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.rdsBoxBg)
                                .border(1.dp, palette.cardBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = displayRds.ifEmpty { " " },
                                color = palette.primaryText,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (displayRds.isNotEmpty()) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier)
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                for (row in 0 until 2) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        for (col in 0 until 2) {
                            val index = row * 2 + col
                            val presetStation = presets.getOrNull(index)
                            val isCurrentPreset = !isBookMode && presetStation != null &&
                                (presetStation.id == currentStation.id || presetStation.name == currentStation.name)
                            GlassCardBox(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(68.dp)
                                    .combinedClickable(
                                        onClick = {
                                            if (presetStation != null) {
                                                RadioController.selectAndPlayStation(presetStation)
                                            } else {
                                                RadioController.saveCurrentToPreset(index)
                                            }
                                        },
                                        onLongClick = {
                                            RadioController.saveCurrentToPreset(index)
                                        }
                                    ),
                                borderColor = if (isCurrentPreset) palette.goldAccent else palette.cardBorder,
                                backgroundColor = if (isCurrentPreset) palette.activeCardBg else palette.cardBg
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (presetStation != null) {
                                        StationLogo(
                                            station = presetStation,
                                            size = 42.dp,
                                            isSelected = isCurrentPreset,
                                            iconBytes = stationIcons[presetStation.faviconUrl]
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = presetStation.name,
                                            color = if (isCurrentPreset) palette.goldAccent else palette.primaryText,
                                            fontSize = 14.sp,
                                            lineHeight = 17.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    } else {
                                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "+ Předvolba ${index + 1}",
                                                color = palette.secondaryText,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val mainBtnColor by animateColorAsState(if (isPlaying) StopRed else PlayGreen)
            val mainBtnText = when {
                isBookMode && isPlaying -> "⏸ POZASTAVIT KNIHU"
                isBookMode && !isPlaying -> {
                    if (audiobookPositionMs > 0L) {
                        "▶ POKRAČOVAT (${formatAudioDuration(audiobookPositionMs)})"
                    } else {
                        "▶ SPUSTIT KNIHU"
                    }
                }
                isPlaying -> "■ VYPNOUT RÁDIO"
                else -> "▶ SPUSTIT RÁDIO"
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(mainBtnColor)
                    .border(1.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                    .clickable { RadioController.togglePlayback() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = mainBtnText,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassCardBox(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { RadioController.cycleSleepTimer() },
                        borderColor = if (sleepMinutes > 0) palette.goldAccent else palette.cardBorder,
                        backgroundColor = palette.cardBg
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "ČASOVAČ VYPNUTÍ",
                                color = palette.secondaryText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = if (sleepMinutes > 0) "Vypne za $sleepMinutes min" else "Vypnuto (klepni)",
                                color = if (sleepMinutes > 0) palette.goldAccent else palette.primaryText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (RadioController.isPreAlarmSupported) {
                        GlassCardBox(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { RadioController.toggleOneShotPreAlarm() },
                            borderColor = if (isPreAlarmEnabled) palette.cyanAccent else palette.cardBorder,
                            backgroundColor = palette.cardBg
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "PŘEDBUZENÍ (-30 MIN)",
                                    color = palette.secondaryText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = preAlarmLabel,
                                    color = if (isPreAlarmEnabled) palette.cyanAccent else palette.primaryText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "© 2026 Created by Pavel Mareš",
                    color = palette.secondaryText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    stationForPresetDialog?.let { st ->
        AlertDialog(
            onDismissRequest = { stationForPresetDialog = null },
            containerColor = palette.dialogBg,
            titleContentColor = palette.goldAccent,
            textContentColor = palette.primaryText,
            title = { Text("Uložit „${st.name}“ do předvolby", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (idx in 0 until 4) {
                        val existing = presets.getOrNull(idx)
                        Surface(
                            color = palette.cardBg,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, palette.cardBorder, RoundedCornerShape(10.dp))
                                .clickable {
                                    RadioController.saveStationToPreset(idx, st)
                                    stationForPresetDialog = null
                                }
                        ) {
                            Text(
                                text = "Předvolba ${idx + 1}: ${existing?.name ?: "(volné místo)"}",
                                color = palette.primaryText,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { stationForPresetDialog = null }) {
                    Text("Zavřít", color = palette.cyanAccent)
                }
            }
        )
    }

    stationForQualityDialog?.let { st ->
        AlertDialog(
            onDismissRequest = { stationForQualityDialog = null },
            containerColor = palette.dialogBg,
            titleContentColor = palette.cyanAccent,
            textContentColor = palette.primaryText,
            title = { Text("Kvalita streamu — ${st.name}", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    st.variants.forEach { variant ->
                        val isCurrent = variant.url == st.streamUrl
                        Surface(
                            color = if (isCurrent) palette.cyanAccent.copy(alpha = 0.22f) else palette.cardBg,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, palette.cardBorder, RoundedCornerShape(10.dp))
                                .clickable {
                                    RadioController.selectStationVariant(st, variant)
                                    stationForQualityDialog = null
                                }
                        ) {
                            Text(
                                text = if (isCurrent) "✓ ${variant.label}" else variant.label,
                                color = if (isCurrent) palette.cyanAccent else palette.primaryText,
                                fontSize = 14.sp,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { stationForQualityDialog = null }) {
                    Text("Zavřít", color = palette.goldAccent)
                }
            }
        )
    }
}

@Composable
fun GlassCardBox(
    modifier: Modifier = Modifier,
    borderColor: Color = Color.White.copy(alpha = 0.18f),
    backgroundColor: Color = Color.White.copy(alpha = 0.07f),
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(backgroundColor)
            .border(1.dp, borderColor, RoundedCornerShape(16.dp)),
        content = content
    )
}

@Composable
fun StationLogo(
    station: RadioStation,
    size: Dp,
    isSelected: Boolean,
    iconBytes: ByteArray? = null
) {
    LaunchedEffect(station.faviconUrl) {
        if (station.faviconUrl.isNotBlank()) {
            RadioController.requestStationIcon(station.faviconUrl)
        }
    }
    val decodedBitmap = remember(iconBytes) {
        if (iconBytes != null && iconBytes.isNotEmpty()) decodeByteArrayToImageBitmap(iconBytes) else null
    }
    val initials = remember(station.name) { stationInitials(station.name) }
    val bgBrush = remember(station.id, isSelected) {
        if (isSelected) {
            Brush.linearGradient(listOf(Color(0xFFFFD54F), Color(0xFFFFA000)))
        } else {
            Brush.linearGradient(listOf(Color(0xFF1A3A54), Color(0xFF0F2537)))
        }
    }
    val cornerShape = RoundedCornerShape(size * 0.26f)
    Box(
        modifier = Modifier
            .size(size)
            .clip(cornerShape)
            .background(bgBrush)
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.24f),
                shape = cornerShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (decodedBitmap != null) {
            Image(
                bitmap = decodedBitmap,
                contentDescription = station.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp)
                    .clip(cornerShape)
            )
        } else {
            Text(
                text = initials,
                color = if (isSelected) Color(0xFF121212) else Color(0xFFFFD54F),
                fontSize = (size.value * 0.36f).sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
        }
    }
}

private fun stationInitials(name: String): String {
    val withoutParens = name.replace(Regex("\\(.*?\\)"), " ").trim()
    val hasRadioPrefix = withoutParens.contains("Rádio", ignoreCase = true) ||
        withoutParens.contains("Radio", ignoreCase = true)
    val stripped = withoutParens
        .replace("Rádio", "", ignoreCase = true)
        .replace("Radio", "", ignoreCase = true)
        .replace("ČRo", "ČR", ignoreCase = true)
    val cleaned = stripped.map { if (it.isLetterOrDigit() || it.isWhitespace()) it else ' ' }
        .joinToString("")
        .trim()
    val parts = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        parts.size >= 2 -> "${parts[0].first()}${parts[1].first()}".uppercase()
        parts.size == 1 && parts[0].length >= 2 -> parts[0].take(2).uppercase()
        parts.size == 1 && parts[0].length == 1 && hasRadioPrefix -> "R${parts[0]}".uppercase()
        cleaned.isNotEmpty() -> cleaned.take(2).uppercase()
        else -> "PM"
    }
}
