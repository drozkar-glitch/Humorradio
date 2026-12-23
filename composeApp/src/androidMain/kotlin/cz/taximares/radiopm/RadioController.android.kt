package cz.taximares.radiopm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.AlarmClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.roundToInt

actual fun decodeByteArrayToImageBitmap(bytes: ByteArray): ImageBitmap? {
    return try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}

private class AndroidParsedStreamEntry(
    val streamUrl: String,
    val bitrate: Int,
    val favicon: String,
    val tags: String
)

private class AndroidStationBucket(
    val name: String,
    val countryCode: String,
    val entries: MutableList<AndroidParsedStreamEntry> = mutableListOf()
)

actual object RadioController {
    private const val PREFS_NAME = "radiopm_prefs"
    private const val KEY_PRESETS_V4 = "saved_presets_v4_empty"
    private const val KEY_LAST_STATION = "last_station_id"
    private const val KEY_LAST_STATION_JSON = "last_station_json_v1"
    private const val KEY_CACHED_STATIONS = "cached_stations_json_v10_czsk"
    private const val KEY_PRE_ALARM_ENABLED = "pre_alarm_enabled"
    private const val KEY_PRE_ALARM_TIME = "pre_alarm_target_ms"
    private const val KEY_AUDIOBOOKS_V1 = "saved_audiobooks_json_v1"
    private const val KEY_AUDIOBOOK_HISTORY_V1 = "saved_audiobook_history_json_v1"
    private const val KEY_LAST_AUDIOBOOK_ID = "last_audiobook_id_v1"
    private const val KEY_LAST_PLAYBACK_MODE = "last_playback_mode_v1"
    private const val MAX_HISTORY_ENTRIES = 3000

    private var appContext: Context? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pickFilesCallback: (() -> Unit)? = null
    private var pickFolderCallback: (() -> Unit)? = null
    private var lastAudiobookPersistRealtimeMs: Long = 0L

    private val audiobookHistoryMap = LinkedHashMap<String, AudiobookHistoryEntry>()

    private val _isPlaying = MutableStateFlow(false)
    actual val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _statusMessage = MutableStateFlow("Připraveno k poslechu")
    actual val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _rdsText = MutableStateFlow("")
    actual val rdsText: StateFlow<String> = _rdsText.asStateFlow()

    private val _allStations = MutableStateFlow(defaultCzechStations)
    actual val allStations: StateFlow<List<RadioStation>> = _allStations.asStateFlow()

    private val _currentStation = MutableStateFlow(defaultCzechStations.first())
    actual val currentStation: StateFlow<RadioStation> = _currentStation.asStateFlow()

    private val initialPresets: List<RadioStation?> = List(4) { null }
    private val _presets = MutableStateFlow(initialPresets)
    actual val presets: StateFlow<List<RadioStation?>> = _presets.asStateFlow()

    private val initialIconsMap: kotlin.collections.Map<String, ByteArray> = emptyMap()
    private val _stationIcons = MutableStateFlow(initialIconsMap)
    actual val stationIcons: StateFlow<kotlin.collections.Map<String, ByteArray>> = _stationIcons.asStateFlow()

    private val loadingIcons = mutableSetOf<String>()
    private val loadingCovers = mutableSetOf<String>()

    private val _isUpdatingStations = MutableStateFlow(false)
    actual val isUpdatingStations: StateFlow<Boolean> = _isUpdatingStations.asStateFlow()

    private val _sleepTimerRemainingMinutes = MutableStateFlow(0)
    actual val sleepTimerRemainingMinutes: StateFlow<Int> = _sleepTimerRemainingMinutes.asStateFlow()

    actual val isPreAlarmSupported: Boolean = true

    private val _isPreAlarmEnabled = MutableStateFlow(false)
    actual val isPreAlarmEnabled: StateFlow<Boolean> = _isPreAlarmEnabled.asStateFlow()

    private val _preAlarmLabel = MutableStateFlow("Předbuzení vypnuto")
    actual val preAlarmLabel: StateFlow<String> = _preAlarmLabel.asStateFlow()

    private val _volumePercent = MutableStateFlow(70)
    actual val volumePercent: StateFlow<Int> = _volumePercent.asStateFlow()

    private val _isWatchStationListOpen = MutableStateFlow(false)
    actual val isWatchStationListOpen: StateFlow<Boolean> = _isWatchStationListOpen.asStateFlow()

    private val _watchListScrollEvent = MutableStateFlow(0L to 0f)
    actual val watchListScrollEvent: StateFlow<Pair<Long, Float>> = _watchListScrollEvent.asStateFlow()

    private val _playbackMode = MutableStateFlow(PlaybackMode.RADIO)
    actual val playbackMode: StateFlow<PlaybackMode> = _playbackMode.asStateFlow()

    private val _audiobooks = MutableStateFlow<List<AudiobookItem>>(emptyList())
    actual val audiobooks: StateFlow<List<AudiobookItem>> = _audiobooks.asStateFlow()

    private val _currentAudiobook = MutableStateFlow<AudiobookItem?>(null)
    actual val currentAudiobook: StateFlow<AudiobookItem?> = _currentAudiobook.asStateFlow()

    private val initialCoversMap: kotlin.collections.Map<String, ByteArray> = emptyMap()
    private val _audiobookCovers = MutableStateFlow(initialCoversMap)
    actual val audiobookCovers: StateFlow<kotlin.collections.Map<String, ByteArray>> = _audiobookCovers.asStateFlow()

    private val _audiobookPositionMs = MutableStateFlow(0L)
    actual val audiobookPositionMs: StateFlow<Long> = _audiobookPositionMs.asStateFlow()

    private val _audiobookDurationMs = MutableStateFlow(0L)
    actual val audiobookDurationMs: StateFlow<Long> = _audiobookDurationMs.asStateFlow()

    private val _isImportingAudiobooks = MutableStateFlow(false)
    actual val isImportingAudiobooks: StateFlow<Boolean> = _isImportingAudiobooks.asStateFlow()

    private var sleepTimerRunnable: Runnable? = null

    fun init(context: Context) {
        if (appContext != null) {
            syncVolumePercent()
            return
        }
        appContext = context.applicationContext
        loadCachedStations()
        loadPresetsAndLastStation()
        loadAudiobooksFromPrefs()
        restorePreAlarmState()
        syncVolumePercent()
        refreshOnlineStations()
    }

    fun onAppBackgrounded() {
        saveAudiobooksToPrefs()
    }

    private fun startServiceSafely(ctx: Context, intent: Intent, foreground: Boolean) {
        try {
            if (foreground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }
        } catch (_: Exception) {
            try {
                if (!foreground) {
                    ctx.stopService(Intent(ctx, RadioService::class.java))
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun recordHistoryItem(item: AudiobookItem) {
        val sig = item.historySignature()
        if (sig.isBlank()) return
        val existing = audiobookHistoryMap[sig]
        val shouldKeep = item.isPlayed || item.positionMs > 0L || item.lastPlayedAtMs > 0L || existing != null
        if (!shouldKeep) return
        val effectiveDur = if (item.durationMs > 0L) item.durationMs else (existing?.durationMs ?: 0L)
        val effectiveTime = if (item.lastPlayedAtMs > 0L) item.lastPlayedAtMs else (existing?.lastPlayedAtMs ?: 0L)
        audiobookHistoryMap[sig] = AudiobookHistoryEntry(
            signature = sig,
            positionMs = if (item.isPlayed) 0L else item.positionMs.coerceAtLeast(0L),
            durationMs = effectiveDur,
            isPlayed = item.isPlayed,
            lastPlayedAtMs = effectiveTime
        )
        if (audiobookHistoryMap.size > MAX_HISTORY_ENTRIES) {
            val sortedKeep = audiobookHistoryMap.values
                .sortedByDescending { it.lastPlayedAtMs }
                .take(MAX_HISTORY_ENTRIES)
            audiobookHistoryMap.clear()
            for (e in sortedKeep) audiobookHistoryMap[e.signature] = e
        }
    }

    private fun applySavedHistoryToItem(item: AudiobookItem): AudiobookItem {
        val hist = audiobookHistoryMap[item.historySignature()] ?: return item
        return item.copy(
            positionMs = if (hist.isPlayed) 0L else hist.positionMs,
            durationMs = if (hist.durationMs > 0L) hist.durationMs else item.durationMs,
            isPlayed = hist.isPlayed,
            lastPlayedAtMs = hist.lastPlayedAtMs
        )
    }

    fun bindFilePickers(launchFiles: () -> Unit, launchFolder: () -> Unit) {
        pickFilesCallback = launchFiles
        pickFolderCallback = launchFolder
    }

    fun unbindFilePickers() {
        pickFilesCallback = null
        pickFolderCallback = null
    }

    fun onPickedAudiobookFiles(uris: List<Uri>) {
        val ctx = appContext ?: return
        if (uris.isEmpty()) return
        _isImportingAudiobooks.value = true
        thread {
            val imported = AudiobookStorageAndroid.importDocumentUris(ctx, uris)
            mainHandler.post {
                mergeImportedAudiobooks(imported)
                _isImportingAudiobooks.value = false
            }
        }
    }

    fun onPickedAudiobookFolder(treeUri: Uri?) {
        val ctx = appContext ?: return
        if (treeUri == null) return
        _isImportingAudiobooks.value = true
        thread {
            val imported = AudiobookStorageAndroid.importFolderTreeUri(ctx, treeUri)
            mainHandler.post {
                mergeImportedAudiobooks(imported)
                _isImportingAudiobooks.value = false
            }
        }
    }

    private fun mergeImportedAudiobooks(imported: List<AudiobookItem>) {
        if (imported.isEmpty()) return
        val existingById = _audiobooks.value.associateBy { it.id }
        val existingBySig = _audiobooks.value.associateBy { it.historySignature() }
        val merged = _audiobooks.value.toMutableList()
        for (rawItem in imported) {
            val sig = rawItem.historySignature()
            if (existingById.containsKey(rawItem.id) || existingBySig.containsKey(sig)) continue
            merged.add(applySavedHistoryToItem(rawItem))
        }
        _audiobooks.value = merged
        if (_currentAudiobook.value == null) {
            val best = findBestResumeAudiobook(merged, null)
            _currentAudiobook.value = best
            _audiobookPositionMs.value = best?.positionMs ?: 0L
            _audiobookDurationMs.value = best?.durationMs ?: 0L
        }
        saveAudiobooksToPrefs()
        groupAudiobooksIntoBooks(merged, _currentAudiobook.value?.id).forEach { requestAudiobookCover(it.representativeItem) }
    }

    actual fun requestAudiobookCover(item: AudiobookItem) {
        val ctx = appContext ?: return
        val key = item.effectiveCoverKey()
        if (key.isBlank() || _audiobookCovers.value.containsKey(key)) return
        synchronized(loadingCovers) {
            if (!loadingCovers.add(key)) return
        }
        thread {
            try {
                val bytes = AudiobookStorageAndroid.loadOrExtractCoverBytes(ctx, item)
                if (bytes != null && bytes.isNotEmpty()) {
                    mainHandler.post {
                        _audiobookCovers.value = _audiobookCovers.value + (key to bytes)
                    }
                }
            } finally {
                synchronized(loadingCovers) { loadingCovers.remove(key) }
            }
        }
    }

    actual fun pickAudiobookFiles() {
        pickFilesCallback?.invoke()
    }

    actual fun pickAudiobookFolder() {
        pickFolderCallback?.invoke()
    }

    private fun finalizeOutgoingChapterIfNearEnd(outgoingId: String?, nextId: String) {
        if (outgoingId.isNullOrBlank() || outgoingId == nextId) return
        val cur = _audiobooks.value.find { it.id == outgoingId } ?: return
        val livePos = if (_currentAudiobook.value?.id == outgoingId) {
            maxOf(_audiobookPositionMs.value, cur.positionMs)
        } else {
            cur.positionMs
        }
        val liveDur = if (_currentAudiobook.value?.id == outgoingId && _audiobookDurationMs.value > 0L) {
            _audiobookDurationMs.value
        } else {
            cur.durationMs
        }
        if (!cur.isPlayed && isChapterEffectivelyFinished(livePos, liveDur)) {
            val done = cur.copy(isPlayed = true, positionMs = 0L, durationMs = liveDur, lastPlayedAtMs = System.currentTimeMillis())
            recordHistoryItem(done)
            _audiobooks.value = _audiobooks.value.map { if (it.id == done.id) done else it }
        }
    }

    actual fun selectAndPlayAudiobook(item: AudiobookItem) {
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        if (_playbackMode.value == PlaybackMode.AUDIOBOOK) {
            finalizeOutgoingChapterIfNearEnd(_currentAudiobook.value?.id, item.id)
        }

        val currentList = _audiobooks.value
        val latest = currentList.find { it.id == item.id } ?: applySavedHistoryToItem(item)
        val sameBookChapters = orderedChaptersOfSameBook(latest.effectiveBookKey(), currentList)
        val latestIdx = sameBookChapters.indexOfFirst { it.id == latest.id }
        val allFollowingWerePlayed = latest.isPlayed && latestIdx >= 0 &&
            sameBookChapters.drop(latestIdx).all { it.isPlayed }

        val idsToResetForReplay: Set<String> = if (allFollowingWerePlayed && sameBookChapters.size > 1) {
            sameBookChapters.drop(latestIdx).map { it.id }.toSet()
        } else {
            emptySet()
        }

        val shouldRestartThis = latest.isPlayed && latest.positionMs <= 0L
        val prepared = latest.copy(
            isPlayed = false,
            positionMs = if (shouldRestartThis || idsToResetForReplay.contains(latest.id)) 0L else latest.positionMs,
            lastPlayedAtMs = now
        )
        val smartStartPos = computeSmartResumePositionMs(prepared.positionMs, prepared.durationMs)

        val updatedList = currentList.map { existing ->
            when {
                existing.id == prepared.id -> {
                    recordHistoryItem(prepared)
                    prepared
                }
                idsToResetForReplay.contains(existing.id) -> {
                    val reset = existing.copy(isPlayed = false, positionMs = 0L)
                    recordHistoryItem(reset)
                    reset
                }
                else -> existing
            }
        }

        _playbackMode.value = PlaybackMode.AUDIOBOOK
        _currentAudiobook.value = prepared
        _audiobookPositionMs.value = prepared.positionMs
        _audiobookDurationMs.value = prepared.durationMs
        _audiobooks.value = updatedList
        _rdsText.value = ""
        requestAudiobookCover(prepared)
        saveAudiobooksToPrefs()

        val intent = Intent(ctx, RadioService::class.java).apply {
            action = RadioService.ACTION_PLAY_AUDIOBOOK
            putExtra(RadioService.EXTRA_AUDIOBOOK_ID, prepared.id)
            putExtra(RadioService.EXTRA_AUDIOBOOK_TITLE, prepared.title)
            putExtra(RadioService.EXTRA_AUDIOBOOK_GROUP, prepared.groupTitle)
            putExtra(RadioService.EXTRA_AUDIOBOOK_URI, prepared.sourceUri)
            putExtra(RadioService.EXTRA_AUDIOBOOK_ZIP_ENTRY, prepared.zipEntryPath)
            putExtra(RadioService.EXTRA_AUDIOBOOK_EXT, prepared.extension)
            putExtra(RadioService.EXTRA_AUDIOBOOK_START_POS, smartStartPos)
            putExtra(RadioService.EXTRA_AUDIOBOOK_COVER_KEY, prepared.effectiveCoverKey())
        }
        startServiceSafely(ctx, intent, foreground = true)
    }

    actual fun restartAudiobookGroup(groupKey: String) {
        val chapters = orderedChaptersOfSameBook(groupKey, _audiobooks.value)
        val first = chapters.firstOrNull() ?: return
        val resetIds = chapters.map { it.id }.toSet()
        val updated = _audiobooks.value.map { item ->
            if (resetIds.contains(item.id)) {
                val reset = item.copy(isPlayed = false, positionMs = 0L)
                recordHistoryItem(reset)
                reset
            } else {
                item
            }
        }
        _audiobooks.value = updated
        saveAudiobooksToPrefs()
        val freshFirst = updated.find { it.id == first.id } ?: first.copy(isPlayed = false, positionMs = 0L)
        selectAndPlayAudiobook(freshFirst)
    }

    actual fun markPreviousChaptersPlayed(upToItemId: String) {
        val target = _audiobooks.value.find { it.id == upToItemId } ?: return
        val chapters = orderedChaptersOfSameBook(target.effectiveBookKey(), _audiobooks.value)
        val idx = chapters.indexOfFirst { it.id == upToItemId }
        if (idx <= 0) return
        val prevIds = chapters.subList(0, idx).map { it.id }.toSet()
        val now = System.currentTimeMillis()
        val updated = _audiobooks.value.map { item ->
            if (prevIds.contains(item.id) && !item.isPlayed) {
                val marked = item.copy(
                    isPlayed = true,
                    positionMs = 0L,
                    lastPlayedAtMs = if (item.lastPlayedAtMs > 0L) item.lastPlayedAtMs else (now - 1000L)
                )
                recordHistoryItem(marked)
                marked
            } else {
                item
            }
        }
        _audiobooks.value = updated
        _currentAudiobook.value = updated.find { it.id == _currentAudiobook.value?.id }
        saveAudiobooksToPrefs()
    }

    actual fun switchToRadioMode(autoPlayIfWasPlaying: Boolean) {
        val ctx = appContext
        val wasPlaying = _isPlaying.value
        _playbackMode.value = PlaybackMode.RADIO
        if (wasPlaying && autoPlayIfWasPlaying) {
            startStationService(_currentStation.value, fadeIn = false)
        } else {
            if (wasPlaying && ctx != null) {
                startServiceSafely(
                    ctx,
                    Intent(ctx, RadioService::class.java).apply { action = RadioService.ACTION_PAUSE_AUDIOBOOK },
                    foreground = false
                )
            }
            _statusMessage.value = "Připraveno k poslechu"
        }
        saveLastStation(_currentStation.value)
    }

    actual fun switchToAudiobookMode(autoPlayIfWasPlaying: Boolean) {
        val ctx = appContext
        val target = findBestResumeAudiobook(_audiobooks.value, _currentAudiobook.value) ?: return
        val wasPlaying = _isPlaying.value
        _playbackMode.value = PlaybackMode.AUDIOBOOK
        _currentAudiobook.value = target
        _audiobookPositionMs.value = target.positionMs
        _audiobookDurationMs.value = target.durationMs
        requestAudiobookCover(target)
        if (wasPlaying && autoPlayIfWasPlaying) {
            selectAndPlayAudiobook(target)
        } else {
            if (wasPlaying && ctx != null) {
                startServiceSafely(
                    ctx,
                    Intent(ctx, RadioService::class.java).apply { action = RadioService.ACTION_STOP },
                    foreground = false
                )
            }
            _statusMessage.value = if (target.positionMs > 0L) {
                "Připraveno od ${formatAudioDuration(target.positionMs)}"
            } else {
                "Připraveno k poslechu"
            }
            saveAudiobooksToPrefs()
        }
    }

    actual fun seekAudiobookTo(positionMs: Long) {
        val ctx = appContext ?: return
        val target = positionMs.coerceAtLeast(0L)
        val now = System.currentTimeMillis()
        _audiobookPositionMs.value = target
        val cur = _currentAudiobook.value
        if (cur != null) {
            val updated = cur.copy(positionMs = target, isPlayed = false, lastPlayedAtMs = now)
            recordHistoryItem(updated)
            _currentAudiobook.value = updated
            _audiobooks.value = _audiobooks.value.map { if (it.id == updated.id) updated else it }
            saveAudiobooksToPrefs()
        }
        if (_playbackMode.value == PlaybackMode.AUDIOBOOK && _isPlaying.value) {
            startServiceSafely(
                ctx,
                Intent(ctx, RadioService::class.java).apply {
                    action = RadioService.ACTION_SEEK_AUDIOBOOK
                    putExtra(RadioService.EXTRA_SEEK_POSITION_MS, target)
                },
                foreground = false
            )
        }
    }

    actual fun seekAudiobookRelative(deltaMs: Long) {
        val dur = _audiobookDurationMs.value
        val raw = (_audiobookPositionMs.value + deltaMs).coerceAtLeast(0L)
        seekAudiobookTo(if (dur > 0L) raw.coerceAtMost(dur) else raw)
    }

    actual fun toggleAudiobookPlayed(itemId: String) {
        val now = System.currentTimeMillis()
        val updated = _audiobooks.value.map { item ->
            if (item.id == itemId) {
                val nextPlayed = !item.isPlayed
                val changed = item.copy(
                    isPlayed = nextPlayed,
                    positionMs = if (nextPlayed) 0L else item.positionMs,
                    lastPlayedAtMs = now
                )
                recordHistoryItem(changed)
                changed
            } else item
        }
        _audiobooks.value = updated
        _currentAudiobook.value = updated.find { it.id == _currentAudiobook.value?.id }
        if (_currentAudiobook.value?.id == itemId && _currentAudiobook.value?.isPlayed == true) {
            _audiobookPositionMs.value = 0L
        }
        saveAudiobooksToPrefs()
    }

    actual fun toggleAudiobookGroupPlayed(groupKey: String) {
        val groupItems = _audiobooks.value.filter { it.effectiveBookKey() == groupKey }
        if (groupItems.isEmpty()) return
        val markPlayed = !groupItems.all { it.isPlayed }
        val now = System.currentTimeMillis()
        val updated = _audiobooks.value.map { item ->
            if (item.effectiveBookKey() == groupKey) {
                val changed = item.copy(
                    isPlayed = markPlayed,
                    positionMs = if (markPlayed) 0L else item.positionMs,
                    lastPlayedAtMs = if (markPlayed) now else item.lastPlayedAtMs
                )
                recordHistoryItem(changed)
                changed
            } else item
        }
        _audiobooks.value = updated
        _currentAudiobook.value = updated.find { it.id == _currentAudiobook.value?.id }
        if (markPlayed && _currentAudiobook.value?.effectiveBookKey() == groupKey) {
            _audiobookPositionMs.value = 0L
        }
        saveAudiobooksToPrefs()
    }

    actual fun removeAudiobook(itemId: String) {
        val ctx = appContext
        val wasCurrent = _currentAudiobook.value?.id == itemId
        if (wasCurrent && _playbackMode.value == PlaybackMode.AUDIOBOOK && _isPlaying.value && ctx != null) {
            startServiceSafely(ctx, Intent(ctx, RadioService::class.java).apply { action = RadioService.ACTION_STOP }, foreground = false)
        }
        val remaining = _audiobooks.value.filterNot { it.id == itemId }
        _audiobooks.value = remaining
        if (wasCurrent) {
            val next = findBestResumeAudiobook(remaining, null)
            _currentAudiobook.value = next
            _audiobookPositionMs.value = next?.positionMs ?: 0L
            _audiobookDurationMs.value = next?.durationMs ?: 0L
            if (next == null) {
                _playbackMode.value = PlaybackMode.RADIO
                if (ctx != null) AudiobookStorageAndroid.clearZipCache(ctx)
            }
        }
        saveAudiobooksToPrefs()
    }

    actual fun removeAudiobookGroup(groupKey: String) {
        val ctx = appContext
        val wasCurrentInGroup = _currentAudiobook.value?.effectiveBookKey() == groupKey
        if (wasCurrentInGroup && _playbackMode.value == PlaybackMode.AUDIOBOOK && _isPlaying.value && ctx != null) {
            startServiceSafely(ctx, Intent(ctx, RadioService::class.java).apply { action = RadioService.ACTION_STOP }, foreground = false)
        }
        val remaining = _audiobooks.value.filterNot { it.effectiveBookKey() == groupKey }
        _audiobooks.value = remaining
        if (wasCurrentInGroup) {
            val next = findBestResumeAudiobook(remaining, null)
            _currentAudiobook.value = next
            _audiobookPositionMs.value = next?.positionMs ?: 0L
            _audiobookDurationMs.value = next?.durationMs ?: 0L
            if (next == null) {
                _playbackMode.value = PlaybackMode.RADIO
                if (ctx != null) AudiobookStorageAndroid.clearZipCache(ctx)
            }
        }
        saveAudiobooksToPrefs()
    }

    actual fun removePlayedAudiobooks() {
        val ctx = appContext
        val curId = _currentAudiobook.value?.id
        for (played in _audiobooks.value) {
            if (played.isPlayed) recordHistoryItem(played)
        }
        val remaining = _audiobooks.value.filterNot { item ->
            item.isPlayed && !(item.id == curId && _isPlaying.value && _playbackMode.value == PlaybackMode.AUDIOBOOK)
        }
        _audiobooks.value = remaining
        if (curId != null && remaining.none { it.id == curId }) {
            val next = findBestResumeAudiobook(remaining, null)
            _currentAudiobook.value = next
            _audiobookPositionMs.value = next?.positionMs ?: 0L
            _audiobookDurationMs.value = next?.durationMs ?: 0L
            if (next == null) {
                _playbackMode.value = PlaybackMode.RADIO
                if (ctx != null) AudiobookStorageAndroid.clearZipCache(ctx)
            }
        }
        saveAudiobooksToPrefs()
    }

    private fun orderedChaptersOfSameBook(bookKey: String, sourceList: List<AudiobookItem>): List<AudiobookItem> {
        return groupAudiobooksIntoBooks(sourceList).find { it.key == bookKey }?.chapters
            ?: sourceList.filter { it.effectiveBookKey() == bookKey }
    }

    fun onAudiobookProgressFromService(itemId: String, positionMs: Long, durationMs: Long, forcePersist: Boolean) {
        if (itemId.isBlank()) return
        val safePos = positionMs.coerceAtLeast(0L)
        val now = System.currentTimeMillis()
        if (_currentAudiobook.value?.id == itemId) {
            _audiobookPositionMs.value = safePos
            if (durationMs > 0L) _audiobookDurationMs.value = durationMs
        }
        var changedItem: AudiobookItem? = null
        val updatedList = _audiobooks.value.map { item ->
            if (item.id == itemId) {
                val newDur = if (durationMs > 0L) durationMs else item.durationMs
                val copy = item.copy(
                    positionMs = safePos,
                    durationMs = newDur,
                    lastPlayedAtMs = now
                )
                changedItem = copy
                if (_currentAudiobook.value?.id == itemId) _currentAudiobook.value = copy
                copy
            } else item
        }
        if (changedItem != null) {
            _audiobooks.value = updatedList
            recordHistoryItem(changedItem!!)
            if (forcePersist || now - lastAudiobookPersistRealtimeMs >= 3000L) {
                lastAudiobookPersistRealtimeMs = now
                saveAudiobooksToPrefs()
            }
        }
    }

    fun onAudiobookFinishedFromService(itemId: String) {
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        var finishedItem: AudiobookItem? = null
        val updatedList = _audiobooks.value.map { item ->
            if (item.id == itemId) {
                val done = item.copy(positionMs = 0L, isPlayed = true, lastPlayedAtMs = now)
                finishedItem = done
                recordHistoryItem(done)
                done
            } else item
        }
        _audiobooks.value = updatedList
        if (finishedItem != null) _currentAudiobook.value = finishedItem
        _audiobookPositionMs.value = 0L
        saveAudiobooksToPrefs()

        val nextUnplayed = if (finishedItem != null) {
            val chapters = orderedChaptersOfSameBook(finishedItem!!.effectiveBookKey(), updatedList)
            val idx = chapters.indexOfFirst { it.id == itemId }
            if (idx >= 0 && idx + 1 < chapters.size) {
                chapters.subList(idx + 1, chapters.size).firstOrNull { !it.isPlayed }
            } else null
        } else null

        if (nextUnplayed != null) {
            selectAndPlayAudiobook(nextUnplayed)
        } else {
            startServiceSafely(ctx, Intent(ctx, RadioService::class.java).apply { action = RadioService.ACTION_STOP }, foreground = false)
            _isPlaying.value = false
            _statusMessage.value = "Audiokniha dohrána"
        }
    }

    private fun saveAudiobooksToPrefs() {
        val ctx = appContext ?: return
        try {
            val arr = JSONArray()
            for (b in _audiobooks.value) {
                recordHistoryItem(b)
                val obj = JSONObject()
                obj.put("id", b.id)
                obj.put("title", b.title)
                obj.put("groupTitle", b.groupTitle)
                obj.put("sourceUri", b.sourceUri)
                obj.put("zipEntryPath", b.zipEntryPath)
                obj.put("extension", b.extension)
                obj.put("positionMs", b.positionMs)
                obj.put("durationMs", b.durationMs)
                obj.put("isPlayed", b.isPlayed)
                obj.put("coverKey", b.coverKey)
                obj.put("lastPlayedAtMs", b.lastPlayedAtMs)
                arr.put(obj)
            }
            val histArr = JSONArray()
            for (h in audiobookHistoryMap.values) {
                val hObj = JSONObject()
                hObj.put("sig", h.signature)
                hObj.put("pos", h.positionMs)
                hObj.put("dur", h.durationMs)
                hObj.put("played", h.isPlayed)
                hObj.put("ts", h.lastPlayedAtMs)
                histArr.put(hObj)
            }
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_AUDIOBOOKS_V1, arr.toString())
                .putString(KEY_AUDIOBOOK_HISTORY_V1, histArr.toString())
                .putString(KEY_LAST_AUDIOBOOK_ID, _currentAudiobook.value?.id.orEmpty())
                .putString(KEY_LAST_PLAYBACK_MODE, _playbackMode.value.name)
                .apply()
        } catch (_: Exception) {
        }
    }

    private fun loadAudiobooksFromPrefs() {
        val ctx = appContext ?: return
        try {
            val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            audiobookHistoryMap.clear()
            val rawHist = prefs.getString(KEY_AUDIOBOOK_HISTORY_V1, null)
            if (!rawHist.isNullOrBlank()) {
                val hArr = JSONArray(rawHist)
                for (i in 0 until hArr.length()) {
                    val ho = hArr.optJSONObject(i) ?: continue
                    val sig = ho.optString("sig", "")
                    if (sig.isNotEmpty()) {
                        audiobookHistoryMap[sig] = AudiobookHistoryEntry(
                            signature = sig,
                            positionMs = ho.optLong("pos", 0L),
                            durationMs = ho.optLong("dur", 0L),
                            isPlayed = ho.optBoolean("played", false),
                            lastPlayedAtMs = ho.optLong("ts", 0L)
                        )
                    }
                }
            }

            val raw = prefs.getString(KEY_AUDIOBOOKS_V1, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                val loaded = mutableListOf<AudiobookItem>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id", "")
                    val title = o.optString("title", "")
                    val uri = o.optString("sourceUri", "")
                    if (id.isNotEmpty() && title.isNotEmpty() && uri.isNotEmpty()) {
                        val baseItem = AudiobookItem(
                            id = id,
                            title = title,
                            groupTitle = o.optString("groupTitle", ""),
                            sourceUri = uri,
                            zipEntryPath = o.optString("zipEntryPath", ""),
                            extension = o.optString("extension", "mp3"),
                            positionMs = o.optLong("positionMs", 0L),
                            durationMs = o.optLong("durationMs", 0L),
                            isPlayed = o.optBoolean("isPlayed", false),
                            coverKey = o.optString("coverKey", ""),
                            lastPlayedAtMs = o.optLong("lastPlayedAtMs", 0L)
                        )
                        val restored = if (baseItem.lastPlayedAtMs == 0L && !baseItem.isPlayed && baseItem.positionMs == 0L) {
                            applySavedHistoryToItem(baseItem)
                        } else {
                            recordHistoryItem(baseItem)
                            baseItem
                        }
                        loaded.add(restored)
                    }
                }
                _audiobooks.value = loaded
                val lastId = prefs.getString(KEY_LAST_AUDIOBOOK_ID, null)
                val savedCur = loaded.find { it.id == lastId }
                val cur = findBestResumeAudiobook(loaded, savedCur)
                _currentAudiobook.value = cur
                if (cur != null) {
                    _audiobookPositionMs.value = cur.positionMs
                    _audiobookDurationMs.value = cur.durationMs
                    requestAudiobookCover(cur)
                }
            }
            val savedMode = prefs.getString(KEY_LAST_PLAYBACK_MODE, PlaybackMode.RADIO.name)
            if (savedMode == PlaybackMode.AUDIOBOOK.name && _currentAudiobook.value != null) {
                _playbackMode.value = PlaybackMode.AUDIOBOOK
                val cur = _currentAudiobook.value
                if (cur != null && cur.positionMs > 0L) {
                    _statusMessage.value = "Připraveno od ${formatAudioDuration(cur.positionMs)}"
                }
            }
        } catch (_: Exception) {
        }
    }

    fun syncVolumePercent() {
        val ctx = appContext ?: return
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            _volumePercent.value = ((cur.toFloat() / max.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
        } catch (_: Exception) {
        }
    }

    actual fun setWatchStationListOpen(open: Boolean) {
        _isWatchStationListOpen.value = open
    }

    actual fun onRotaryScroll(delta: Float) {
        if (_isWatchStationListOpen.value) {
            triggerHapticTick()
            _watchListScrollEvent.value = System.currentTimeMillis() to delta
        } else {
            val dir = if (delta > 0f) 1 else if (delta < 0f) -1 else 0
            if (dir != 0) adjustVolume(dir)
        }
    }

    actual fun adjustVolume(direction: Int) {
        val ctx = appContext ?: return
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val next = (cur + direction).coerceIn(0, max)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
            _volumePercent.value = ((next.toFloat() / max.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
            triggerHapticTick()
        } catch (_: Exception) {
        }
    }

    private fun triggerHapticTick() {
        val ctx = appContext ?: return
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(12L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(12L)
            }
        } catch (_: Exception) {
        }
    }

    fun updateState(playing: Boolean, message: String) {
        _isPlaying.value = playing
        _statusMessage.value = message
    }

    fun updateRds(rds: String) {
        _rdsText.value = rds
    }

    actual fun togglePlayback() {
        val ctx = appContext ?: return
        if (_playbackMode.value == PlaybackMode.AUDIOBOOK) {
            if (_isPlaying.value) {
                startServiceSafely(
                    ctx,
                    Intent(ctx, RadioService::class.java).apply { action = RadioService.ACTION_PAUSE_AUDIOBOOK },
                    foreground = false
                )
            } else {
                val cur = findBestResumeAudiobook(_audiobooks.value, _currentAudiobook.value)
                if (cur != null) selectAndPlayAudiobook(cur)
            }
            return
        }
        if (_isPlaying.value) {
            startServiceSafely(
                ctx,
                Intent(ctx, RadioService::class.java).apply { action = RadioService.ACTION_STOP },
                foreground = false
            )
        } else {
            val st = _currentStation.value
            saveLastStation(st)
            startStationService(st, fadeIn = false)
        }
    }

    actual fun playNextStation() {
        if (_playbackMode.value == PlaybackMode.AUDIOBOOK) {
            val cur = _currentAudiobook.value ?: return
            val chapters = orderedChaptersOfSameBook(cur.effectiveBookKey(), _audiobooks.value)
            if (chapters.isEmpty()) return
            val idx = chapters.indexOfFirst { it.id == cur.id }
            val next = if (idx in chapters.indices) chapters[(idx + 1) % chapters.size] else chapters.first()
            finalizeOutgoingChapterIfNearEnd(cur.id, next.id)
            selectAndPlayAudiobook(next)
            return
        }
        val favoriteStations = _presets.value.filterNotNull()
        val listToCycle = if (favoriteStations.isNotEmpty()) favoriteStations else _allStations.value
        if (listToCycle.isEmpty()) return
        val cur = _currentStation.value
        val idx = listToCycle.indexOfFirst { it.id == cur.id || it.name.equals(cur.name, ignoreCase = true) }
        val nextStation = if (idx in listToCycle.indices) listToCycle[(idx + 1) % listToCycle.size] else listToCycle.first()
        selectAndPlayStation(nextStation)
    }

    actual fun playPreviousStation() {
        if (_playbackMode.value == PlaybackMode.AUDIOBOOK) {
            val cur = _currentAudiobook.value ?: return
            val chapters = orderedChaptersOfSameBook(cur.effectiveBookKey(), _audiobooks.value)
            if (chapters.isEmpty()) return
            val idx = chapters.indexOfFirst { it.id == cur.id }
            val prev = if (idx in chapters.indices) chapters[(idx - 1 + chapters.size) % chapters.size] else chapters.last()
            selectAndPlayAudiobook(prev)
            return
        }
        val favoriteStations = _presets.value.filterNotNull()
        val listToCycle = if (favoriteStations.isNotEmpty()) favoriteStations else _allStations.value
        if (listToCycle.isEmpty()) return
        val cur = _currentStation.value
        val idx = listToCycle.indexOfFirst { it.id == cur.id || it.name.equals(cur.name, ignoreCase = true) }
        val prevStation = if (idx in listToCycle.indices) listToCycle[(idx - 1 + listToCycle.size) % listToCycle.size] else listToCycle.last()
        selectAndPlayStation(prevStation)
    }

    actual fun selectAndPlayStation(station: RadioStation) {
        _playbackMode.value = PlaybackMode.RADIO
        _currentStation.value = station
        saveLastStation(station)
        saveAudiobooksToPrefs()
        if (station.faviconUrl.isNotBlank()) requestStationIcon(station.faviconUrl)
        startStationService(station, fadeIn = false)
    }

    actual fun selectStationVariant(station: RadioStation, variant: StreamVariant) {
        val updated = station.copy(streamUrl = variant.url, qualityLabel = variant.label)
        _allStations.value = _allStations.value.map {
            if (it.id == station.id || (it.countryCode == station.countryCode && it.name.equals(station.name, ignoreCase = true))) updated else it
        }
        _presets.value = _presets.value.map {
            if (it != null && (it.id == station.id || it.name.equals(station.name, ignoreCase = true))) updated else it
        }
        savePresetsToPrefs()
        selectAndPlayStation(updated)
    }

    private fun startStationService(station: RadioStation, fadeIn: Boolean) {
        val ctx = appContext ?: return
        val playIntent = Intent(ctx, RadioService::class.java).apply {
            action = if (fadeIn) RadioService.ACTION_PLAY_FADE_IN else RadioService.ACTION_PLAY
            putExtra(RadioService.EXTRA_STATION_NAME, station.name)
            putExtra(RadioService.EXTRA_STREAM_URL, station.streamUrl)
            putExtra(RadioService.EXTRA_BACKUP_URL, station.backupUrl)
        }
        startServiceSafely(ctx, playIntent, foreground = true)
    }

    actual fun saveCurrentToPreset(index: Int) {
        saveStationToPreset(index, _currentStation.value)
    }

    actual fun saveStationToPreset(index: Int, station: RadioStation?) {
        if (index !in 0..3) return
        val updated = _presets.value.toMutableList()
        updated[index] = station
        _presets.value = updated
        savePresetsToPrefs()
    }

    private fun putIconInBoundedCache(url: String, bytes: ByteArray) {
        val cur = _stationIcons.value
        val next = LinkedHashMap<String, ByteArray>(cur.size + 1)
        next.putAll(cur)
        next[url] = bytes
        while (next.size > MAX_STATION_ICON_CACHE_ENTRIES) {
            val eldestKey = next.keys.firstOrNull() ?: break
            next.remove(eldestKey)
        }
        _stationIcons.value = next
    }

    actual fun requestStationIcon(url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty() || _stationIcons.value.containsKey(cleanUrl)) return
        synchronized(loadingIcons) { if (!loadingIcons.add(cleanUrl)) return }
        thread {
            try {
                val conn = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "RadioPM/1.0")
                }
                if (conn.responseCode in 200..299) {
                    val out = ByteArrayOutputStream()
                    conn.inputStream.use { input ->
                        val buf = ByteArray(4096)
                        var n: Int
                        while (input.read(buf).also { n = it } != -1) {
                            out.write(buf, 0, n)
                            if (out.size() > 512 * 1024) break
                        }
                    }
                    val bytes = out.toByteArray()
                    if (bytes.isNotEmpty()) {
                        mainHandler.post { putIconInBoundedCache(cleanUrl, bytes) }
                    }
                }
            } catch (_: Exception) {
            } finally {
                synchronized(loadingIcons) { loadingIcons.remove(cleanUrl) }
            }
        }
    }

    private fun fetchCountryStationsFromHosts(hosts: List<String>, countryCode: String, limit: Int): List<RadioStation> {
        for (host in hosts) {
            try {
                val apiUrl = "https://$host/json/stations/bycountrycodeexact/$countryCode?hidebroken=true&order=clickcount&reverse=true&limit=$limit"
                val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("User-Agent", "RadioPM/1.0")
                }
                if (conn.responseCode == 200) {
                    val sb = StringBuilder()
                    BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { r ->
                        var line: String?
                        while (r.readLine().also { line = it } != null) sb.append(line)
                    }
                    val parsed = parseRadioBrowserJson(sb.toString(), countryCode)
                    if (parsed.isNotEmpty()) return parsed
                }
            } catch (_: Exception) {
            }
        }
        return emptyList()
    }

    actual fun refreshOnlineStations() {
        if (_isUpdatingStations.value) return
        _isUpdatingStations.value = true
        thread {
            val hosts = listOf("de1.api.radio-browser.info", "at1.api.radio-browser.info", "nl1.api.radio-browser.info", "fi1.api.radio-browser.info")
            val czStations = fetchCountryStationsFromHosts(hosts, "CZ", 1500)
            val skStations = fetchCountryStationsFromHosts(hosts, "SK", 1000)
            val fetched = czStations + skStations

            mainHandler.post {
                if (fetched.isNotEmpty()) {
                    val merged = mergeStationsWithDefaults(fetched)
                    _allStations.value = merged
                    saveStationsToCache(merged)
                    val cur = _currentStation.value
                    val matched = merged.find { it.id == cur.id || (it.countryCode == cur.countryCode && it.name.equals(cur.name, ignoreCase = true)) }
                    if (matched != null) {
                        val updatedCur = cur.copy(
                            backupUrl = cur.backupUrl.ifBlank { matched.backupUrl },
                            faviconUrl = cur.faviconUrl.ifBlank { matched.faviconUrl },
                            variants = if (matched.variants.size > cur.variants.size) matched.variants else cur.variants,
                            countryCode = matched.countryCode,
                            genre = matched.genre,
                            tags = matched.tags.ifBlank { cur.tags }
                        )
                        _currentStation.value = updatedCur
                        if (updatedCur.faviconUrl.isNotBlank()) requestStationIcon(updatedCur.faviconUrl)
                    }
                }
                _isUpdatingStations.value = false
            }
        }
    }

    private fun parseRadioBrowserJson(rawJson: String, fallbackCountry: String): List<RadioStation> {
        val arr = JSONArray(rawJson)
        val grouped = LinkedHashMap<String, AndroidStationBucket>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val name = obj.optString("name", "").trim()
            val streamUrl = obj.optString("url_resolved", "").trim().ifEmpty { obj.optString("url", "").trim() }
            val codec = obj.optString("codec", "").uppercase(Locale.ROOT)
            val bitrate = obj.optInt("bitrate", 128).let { if (it <= 0) 128 else it }
            val favicon = obj.optString("favicon", "").trim()
            val tags = obj.optString("tags", "").trim()
            val country = obj.optString("countrycode", fallbackCountry).trim().uppercase(Locale.ROOT).ifEmpty { fallbackCountry }

            if (name.isEmpty() || streamUrl.isEmpty()) continue
            if (codec.contains("UNKNOWN") || streamUrl.endsWith(".asx", ignoreCase = true) || streamUrl.endsWith(".wma", ignoreCase = true)) continue
            val cleanName = name
                .replace(Regex("\\s*\\(\\d+\\s*kbps\\)", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*-\\s*\\d+\\s*kbps$", RegexOption.IGNORE_CASE), "")
                .trim()
            val bucketKey = "${country}_${cleanName.lowercase(Locale.ROOT)}"
            val bucket = grouped.getOrPut(bucketKey) { AndroidStationBucket(cleanName, country) }
            bucket.entries.add(AndroidParsedStreamEntry(streamUrl, bitrate, favicon, tags))
        }

        val result = mutableListOf<RadioStation>()
        var stationCounter = 0
        for ((_, bucket) in grouped) {
            stationCounter++
            val sorted = bucket.entries.distinctBy { it.streamUrl }.sortedByDescending { it.bitrate }
            val primary = sorted.first()
            val backup = sorted.getOrNull(1)?.streamUrl ?: ""
            val icon = sorted.firstOrNull { it.favicon.isNotEmpty() }?.favicon ?: ""
            val combinedTags = sorted.map { it.tags }.filter { it.isNotBlank() }.distinct().joinToString(",")
            val variants = sorted.mapIndexed { idx, entry ->
                val br = entry.bitrate
                val label = if (sorted.count { it.bitrate == br } > 1) "${br} kbps (#${idx + 1})" else "${br} kbps"
                StreamVariant(label = label, url = entry.streamUrl, bitrate = br)
            }
            val slug = bucket.name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_')
            val cSlug = bucket.countryCode.lowercase(Locale.ROOT)
            val id = if (slug.isNotEmpty()) "online_${cSlug}_$slug" else "online_${cSlug}_st_$stationCounter"
            val genre = classifyStationGenre(bucket.name, combinedTags)
            result.add(
                RadioStation(
                    id = id,
                    name = bucket.name,
                    streamUrl = primary.streamUrl,
                    backupUrl = backup,
                    faviconUrl = icon,
                    qualityLabel = "${primary.bitrate} kbps",
                    variants = variants,
                    countryCode = bucket.countryCode,
                    genre = genre,
                    tags = combinedTags
                )
            )
        }
        return result
    }

    private fun stripSroPrefix(name: String): String {
        return name
            .replace(Regex("^SRo\\d+\\s+", RegexOption.IGNORE_CASE), "")
            .removeSuffix(" SK")
            .trim()
    }

    private fun mergeStationsWithDefaults(online: List<RadioStation>): List<RadioStation> {
        val result = mutableListOf<RadioStation>()
        val usedOnlineIndices = mutableSetOf<Int>()
        for (def in defaultCzechStations) {
            val altDefName = stripSroPrefix(def.name)
            val matchIdx = online.indexOfFirst { cand ->
                cand.countryCode.equals(def.countryCode, ignoreCase = true) && (
                    cand.name.equals(def.name, ignoreCase = true) ||
                        cand.name.equals(altDefName, ignoreCase = true) ||
                        (def.id == "radiob_roudnice" && cand.name.equals("Radio B", ignoreCase = true))
                    )
            }
            if (matchIdx >= 0) {
                usedOnlineIndices.add(matchIdx)
                val on = online[matchIdx]
                val mergedTags = listOf(def.tags, on.tags).filter { it.isNotBlank() }.joinToString(",")
                result.add(
                    def.copy(
                        streamUrl = def.streamUrl,
                        backupUrl = on.streamUrl.ifBlank { def.backupUrl },
                        faviconUrl = def.faviconUrl.ifBlank { on.faviconUrl },
                        variants = (def.variants + on.variants).distinctBy { it.url },
                        tags = mergedTags
                    )
                )
            } else {
                result.add(def)
            }
        }
        for (i in online.indices) {
            if (i !in usedOnlineIndices) result.add(online[i])
        }
        return result
    }

    private fun stationToJson(st: RadioStation): JSONObject {
        val obj = JSONObject()
        obj.put("id", st.id)
        obj.put("name", st.name)
        obj.put("streamUrl", st.streamUrl)
        obj.put("backupUrl", st.backupUrl)
        obj.put("faviconUrl", st.faviconUrl)
        obj.put("qualityLabel", st.qualityLabel)
        obj.put("countryCode", st.countryCode)
        obj.put("genre", st.genre.name)
        obj.put("tags", st.tags)
        val vArr = JSONArray()
        for (v in st.variants) {
            vArr.put(JSONObject().apply {
                put("label", v.label)
                put("url", v.url)
                put("bitrate", v.bitrate)
            })
        }
        obj.put("variants", vArr)
        return obj
    }

    private fun stationFromJson(obj: JSONObject, fallbackId: String): RadioStation {
        val vArr = obj.optJSONArray("variants")
        val variants = mutableListOf<StreamVariant>()
        if (vArr != null) {
            for (j in 0 until vArr.length()) {
                val vObj = vArr.optJSONObject(j) ?: continue
                val url = vObj.optString("url", "")
                if (url.isNotEmpty()) variants.add(StreamVariant(vObj.optString("label", "128 kbps"), url, vObj.optInt("bitrate", 128)))
            }
        }
        val name = obj.optString("name", "")
        val streamUrl = obj.optString("streamUrl", "")
        val qualityLabel = obj.optString("qualityLabel", "128 kbps")
        val countryCode = obj.optString("countryCode", "CZ").ifBlank { "CZ" }
        val tags = obj.optString("tags", "")
        val genreStr = obj.optString("genre", "")
        val parsedGenre = RadioGenre.entries.firstOrNull { it.name == genreStr && it != RadioGenre.ALL }
            ?: classifyStationGenre(name, tags)

        return RadioStation(
            id = obj.optString("id").ifBlank { fallbackId },
            name = name,
            streamUrl = streamUrl,
            backupUrl = obj.optString("backupUrl"),
            faviconUrl = obj.optString("faviconUrl"),
            qualityLabel = qualityLabel,
            variants = variants.ifEmpty { listOf(StreamVariant(qualityLabel, streamUrl)) },
            countryCode = countryCode,
            genre = parsedGenre,
            tags = tags
        )
    }

    private fun saveStationsToCache(stations: List<RadioStation>) {
        val ctx = appContext ?: return
        try {
            val arr = JSONArray()
            for (st in stations) arr.put(stationToJson(st))
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putString(KEY_CACHED_STATIONS, arr.toString()).apply()
        } catch (_: Exception) {
        }
    }

    private fun loadCachedStations() {
        val ctx = appContext ?: return
        try {
            val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_CACHED_STATIONS, null) ?: return
            val arr = JSONArray(raw)
            val loaded = mutableListOf<RadioStation>()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { loaded.add(stationFromJson(it, "cached_$i")) }
            if (loaded.isNotEmpty()) _allStations.value = mergeStationsWithDefaults(loaded)
        } catch (_: Exception) {
        }
    }

    private fun savePresetsToPrefs() {
        val ctx = appContext ?: return
        try {
            val arr = JSONArray()
            for (st in _presets.value.take(4)) arr.put(if (st == null) JSONObject.NULL else stationToJson(st))
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putString(KEY_PRESETS_V4, arr.toString()).apply()
        } catch (_: Exception) {
        }
    }

    private fun saveLastStation(station: RadioStation) {
        val ctx = appContext ?: return
        try {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_LAST_STATION, station.id)
                .putString(KEY_LAST_STATION_JSON, stationToJson(station).toString())
                .putString(KEY_LAST_PLAYBACK_MODE, PlaybackMode.RADIO.name)
                .apply()
        } catch (_: Exception) {
        }
    }

    private fun loadPresetsAndLastStation() {
        val ctx = appContext ?: return
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawPresets = prefs.getString(KEY_PRESETS_V4, null)
        if (rawPresets != null) {
            try {
                val arr = JSONArray(rawPresets)
                val list = MutableList<RadioStation?>(4) { null }
                for (i in 0 until minOf(4, arr.length())) {
                    if (!arr.isNull(i)) {
                        val parsed = stationFromJson(arr.getJSONObject(i), "preset_$i")
                        val fromAll = _allStations.value.find { it.id == parsed.id || it.name.equals(parsed.name, ignoreCase = true) }
                        list[i] = fromAll?.copy(
                            streamUrl = parsed.streamUrl.ifBlank { fromAll.streamUrl },
                            qualityLabel = parsed.qualityLabel.ifBlank { fromAll.qualityLabel }
                        ) ?: parsed
                    }
                }
                _presets.value = list
            } catch (_: Exception) {
                _presets.value = List(4) { null }
            }
        } else {
            _presets.value = List(4) { null }
        }

        var restoredStation: RadioStation? = null
        val rawLastJson = prefs.getString(KEY_LAST_STATION_JSON, null)
        if (!rawLastJson.isNullOrBlank()) {
            try {
                val parsed = stationFromJson(JSONObject(rawLastJson), "last_station")
                if (parsed.name.isNotBlank() && parsed.streamUrl.isNotBlank()) {
                    val fromAll = _allStations.value.find { it.id == parsed.id || it.name.equals(parsed.name, ignoreCase = true) }
                    restoredStation = fromAll?.copy(
                        streamUrl = parsed.streamUrl.ifBlank { fromAll.streamUrl },
                        qualityLabel = parsed.qualityLabel.ifBlank { fromAll.qualityLabel }
                    ) ?: parsed
                }
            } catch (_: Exception) {
            }
        }
        if (restoredStation == null) {
            val lastId = prefs.getString(KEY_LAST_STATION, null)
            if (!lastId.isNullOrBlank()) {
                val cleanLastId = lastId.replace(Regex("_\\d+$"), "")
                restoredStation = _allStations.value.find { it.id == lastId || it.id == cleanLastId || it.name.equals(lastId, ignoreCase = true) }
            }
        }
        if (restoredStation != null) {
            _currentStation.value = restoredStation
            if (restoredStation.faviconUrl.isNotBlank()) requestStationIcon(restoredStation.faviconUrl)
        }
    }

    actual fun cycleSleepTimer() {
        val options = listOf(0, 15, 30, 45, 60, 90)
        val cur = _sleepTimerRemainingMinutes.value
        setSleepTimerMinutes(options.firstOrNull { it > cur } ?: 0)
    }

    private fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerRunnable?.let { mainHandler.removeCallbacks(it) }
        _sleepTimerRemainingMinutes.value = minutes
        if (minutes <= 0) return
        val tick = object : Runnable {
            override fun run() {
                val rem = _sleepTimerRemainingMinutes.value - 1
                if (rem <= 0) {
                    _sleepTimerRemainingMinutes.value = 0
                    if (_isPlaying.value) togglePlayback()
                } else {
                    _sleepTimerRemainingMinutes.value = rem
                    mainHandler.postDelayed(this, 60_000L)
                }
            }
        }
        sleepTimerRunnable = tick
        mainHandler.postDelayed(tick, 60_000L)
    }

    actual fun toggleOneShotPreAlarm() {
        val ctx = appContext ?: return
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (_isPreAlarmEnabled.value) {
            cancelPreAlarm(ctx, am)
            return
        }
        val nextAlarmClock = am.nextAlarmClock
        if (nextAlarmClock == null) {
            _isPreAlarmEnabled.value = false
            _preAlarmLabel.value = "V systému není zapnutý budík"
            try {
                ctx.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK })
            } catch (_: Exception) {
            }
            return
        }
        val alarmTimeMs = nextAlarmClock.triggerTime
        val preAlarmTriggerMs = (alarmTimeMs - 30 * 60 * 1000L).coerceAtLeast(System.currentTimeMillis() + 5000L)
        val pi = buildPreAlarmPendingIntent(ctx)
        try {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, preAlarmTriggerMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, preAlarmTriggerMs, pi)
            }
        } catch (_: Exception) {
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, preAlarmTriggerMs, pi)
            } catch (_: Exception) {
            }
        }
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        _isPreAlarmEnabled.value = true
        _preAlarmLabel.value = "Rádio v ${sdf.format(Date(preAlarmTriggerMs))} (budík ${sdf.format(Date(alarmTimeMs))})"
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_PRE_ALARM_ENABLED, true)
            .putLong(KEY_PRE_ALARM_TIME, preAlarmTriggerMs)
            .apply()
    }

    private fun cancelPreAlarm(ctx: Context, am: AlarmManager) {
        try {
            am.cancel(buildPreAlarmPendingIntent(ctx))
        } catch (_: Exception) {
        }
        _isPreAlarmEnabled.value = false
        _preAlarmLabel.value = "Předbuzení vypnuto"
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_PRE_ALARM_ENABLED, false)
            .remove(KEY_PRE_ALARM_TIME)
            .apply()
    }

    private fun restorePreAlarmState() {
        val ctx = appContext ?: return
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean(KEY_PRE_ALARM_ENABLED, false)
        val targetMs = prefs.getLong(KEY_PRE_ALARM_TIME, 0L)
        if (enabled && targetMs > System.currentTimeMillis()) {
            val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
            _isPreAlarmEnabled.value = true
            _preAlarmLabel.value = "Rádio zapne v ${sdf.format(Date(targetMs))}"
        } else {
            _isPreAlarmEnabled.value = false
            _preAlarmLabel.value = "Předbuzení vypnuto"
        }
    }

    fun onPreAlarmTriggered(ctx: Context) {
        _isPreAlarmEnabled.value = false
        _preAlarmLabel.value = "Předbuzení proběhlo"
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_PRE_ALARM_ENABLED, false)
            .remove(KEY_PRE_ALARM_TIME)
            .apply()
        _playbackMode.value = PlaybackMode.RADIO
        startStationService(_currentStation.value, fadeIn = true)
    }

    private fun buildPreAlarmPendingIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, WakeAlarmReceiver::class.java)
        return PendingIntent.getBroadcast(ctx, 7701, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
