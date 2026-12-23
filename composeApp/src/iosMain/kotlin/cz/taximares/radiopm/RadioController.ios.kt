package cz.taximares.radiopm

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jetbrains.skia.Image
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionRouteChangeNotification
import platform.AVFAudio.AVAudioSessionRouteChangeReasonKey
import platform.AVFAudio.setActive
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeNotification
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSData
import platform.Foundation.NSJSONSerialization
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.Foundation.dataWithContentsOfURL
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSEC_PER_MSEC
import platform.darwin.NSEC_PER_SEC
import platform.darwin.dispatch_after
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time
import platform.posix.memcpy
import platform.posix.time

actual fun decodeByteArrayToImageBitmap(bytes: ByteArray): ImageBitmap? {
    return try {
        Image.makeFromEncoded(bytes).toComposeImageBitmap()
    } catch (_: Exception) {
        null
    }
}

private class IosParsedStreamItem(
    val streamUrl: String,
    val bitrate: Int,
    val favicon: String,
    val tags: String
)

private class IosStationGroupBucket(
    val name: String,
    val countryCode: String,
    val items: MutableList<IosParsedStreamItem> = mutableListOf()
)

@OptIn(ExperimentalForeignApi::class)
actual object RadioController {
    private const val KEY_LAST_STATION_ID = "last_station_id"
    private const val KEY_LAST_STATION_DATA = "last_station_data_v1"
    private const val KEY_PRESET_PREFIX = "saved_preset_v1_"
    private const val KEY_CACHED_STATIONS_IOS = "cached_stations_ios_v2_czsk"
    private const val KEY_AUDIOBOOKS_IOS = "saved_audiobooks_ios_v1"
    private const val KEY_AUDIOBOOK_HISTORY_IOS = "saved_audiobook_history_ios_v1"
    private const val KEY_LAST_AUDIOBOOK_ID = "last_audiobook_id_v1"
    private const val KEY_LAST_MODE = "last_playback_mode_v1"
    private const val MAX_HISTORY_ENTRIES = 3000

    const val NOTIF_NOW_PLAYING_CHANGED = "RadioPMNowPlayingChanged"
    const val NOTIF_REMOTE_SEEK = "RadioPMRemoteSeek"
    const val NOTIF_APP_WILL_BACKGROUND = "RadioPMAppWillBackground"

    private val DECIMAL_ENTITY_REGEX = Regex("&#(\\d+);")
    private val HEX_ENTITY_REGEX = Regex("&#[xX]([0-9a-fA-F]+);")

    private var player: AVPlayer? = null
    private var audioObserversRegistered = false
    private var wasPlayingBeforeInterruption = false
    private var rdsPollingActive = false
    private var audiobookPollingActive = false
    private var pendingAudiobookSeekMs: Long = -1L
    private var currentAudiobookItemFailed = false
    private var audiobookLoadToken: Int = 0
    private var radioLoadToken: Int = 0
    private var triedBackupForCurrentStation = false
    private var sleepTimerGeneration: Int = 0
    private var watchScrollCounter: Long = 0L
    private var monotonicTickCounter: Long = 0L

    private val loadingCoverKeys = mutableSetOf<String>()
    private val loadingIconUrls = mutableSetOf<String>()
    private val audiobookHistoryMap = LinkedHashMap<String, AudiobookHistoryEntry>()

    private val WINDOWS_1250_TABLE = charArrayOf(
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

    private val initialPresetsList: List<RadioStation?> = List(4) { null }
    private val _presets = MutableStateFlow(initialPresetsList)
    actual val presets: StateFlow<List<RadioStation?>> = _presets.asStateFlow()

    private val initialIconsMap: kotlin.collections.Map<String, ByteArray> = emptyMap()
    private val _stationIcons = MutableStateFlow(initialIconsMap)
    actual val stationIcons: StateFlow<kotlin.collections.Map<String, ByteArray>> = _stationIcons.asStateFlow()

    private val _isUpdatingStations = MutableStateFlow(false)
    actual val isUpdatingStations: StateFlow<Boolean> = _isUpdatingStations.asStateFlow()

    private val _sleepTimerRemainingMinutes = MutableStateFlow(0)
    actual val sleepTimerRemainingMinutes: StateFlow<Int> = _sleepTimerRemainingMinutes.asStateFlow()

    actual val isPreAlarmSupported: Boolean = false

    private val _isPreAlarmEnabled = MutableStateFlow(false)
    actual val isPreAlarmEnabled: StateFlow<Boolean> = _isPreAlarmEnabled.asStateFlow()

    private val _preAlarmLabel = MutableStateFlow("Předbuzení vypnuto")
    actual val preAlarmLabel: StateFlow<String> = _preAlarmLabel.asStateFlow()

    private val _volumePercent = MutableStateFlow(75)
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

    init {
        ensureAudioObservers()
        loadCachedStationsFromDefaults()
        loadSavedStateFromDefaults()
        loadAudiobooksFromDefaults()
        refreshOnlineStations()
    }

    private fun currentEpochMs(): Long {
        monotonicTickCounter = (monotonicTickCounter + 1L) % 1000L
        return (time(null).toLong() * 1000L) + monotonicTickCounter
    }

    private fun notifyIosNowPlayingBridge() {
        NSNotificationCenter.defaultCenter.postNotificationName(NOTIF_NOW_PLAYING_CHANGED, `object` = null)
    }

    internal fun getNowPlayingTitleForIos(): String {
        return if (_playbackMode.value == PlaybackMode.AUDIOBOOK) {
            _currentAudiobook.value?.title ?: "Audiokniha"
        } else {
            _currentStation.value.name
        }
    }

    internal fun getNowPlayingSubtitleForIos(): String {
        return if (_playbackMode.value == PlaybackMode.AUDIOBOOK) {
            _currentAudiobook.value?.effectiveBookTitle() ?: "Rádio PM"
        } else {
            _rdsText.value.ifBlank { "Rádio PM • živé vysílání" }
        }
    }

    internal fun handleIosRemotePlay() {
        if (!_isPlaying.value) togglePlayback()
    }

    internal fun handleIosRemotePause() {
        if (_isPlaying.value) togglePlayback()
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
            val keep = audiobookHistoryMap.values
                .sortedByDescending { it.lastPlayedAtMs }
                .take(MAX_HISTORY_ENTRIES)
            audiobookHistoryMap.clear()
            for (e in keep) audiobookHistoryMap[e.signature] = e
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

    private fun serializeAudiobook(item: AudiobookItem): String {
        return listOf(
            item.id.replace("\t", " ").replace("\n", " "),
            item.title.replace("\t", " ").replace("\n", " "),
            item.groupTitle.replace("\t", " ").replace("\n", " "),
            item.sourceUri.replace("\t", "").replace("\n", ""),
            item.zipEntryPath.replace("\t", "").replace("\n", ""),
            item.extension.replace("\t", "").replace("\n", ""),
            item.positionMs.toString(),
            item.durationMs.toString(),
            if (item.isPlayed) "1" else "0",
            item.coverKey.replace("\t", "").replace("\n", ""),
            item.lastPlayedAtMs.toString()
        ).joinToString("\t")
    }

    private fun deserializeAudiobook(line: String): AudiobookItem? {
        val p = line.split("\t")
        if (p.size < 9) return null
        val id = p[0].trim()
        val title = p[1].trim()
        val src = p[3].trim()
        if (id.isEmpty() || title.isEmpty() || src.isEmpty()) return null
        return AudiobookItem(
            id = id,
            title = title,
            groupTitle = p[2].trim(),
            sourceUri = src,
            zipEntryPath = p[4].trim(),
            extension = p[5].trim().ifEmpty { "mp3" },
            positionMs = p[6].toLongOrNull() ?: 0L,
            durationMs = p[7].toLongOrNull() ?: 0L,
            isPlayed = p[8] == "1",
            coverKey = p.getOrNull(9)?.trim().orEmpty(),
            lastPlayedAtMs = p.getOrNull(10)?.trim()?.toLongOrNull() ?: 0L
        )
    }

    private fun serializeHistoryEntry(h: AudiobookHistoryEntry): String {
        return listOf(
            h.signature.replace("\t", " ").replace("\n", " "),
            h.positionMs.toString(),
            h.durationMs.toString(),
            if (h.isPlayed) "1" else "0",
            h.lastPlayedAtMs.toString()
        ).joinToString("\t")
    }

    private fun deserializeHistoryEntry(line: String): AudiobookHistoryEntry? {
        val p = line.split("\t")
        if (p.size < 5) return null
        val sig = p[0].trim()
        if (sig.isEmpty()) return null
        return AudiobookHistoryEntry(
            signature = sig,
            positionMs = p[1].toLongOrNull() ?: 0L,
            durationMs = p[2].toLongOrNull() ?: 0L,
            isPlayed = p[3] == "1",
            lastPlayedAtMs = p[4].toLongOrNull() ?: 0L
        )
    }

    private fun saveAudiobooksToDefaults() {
        val defs = NSUserDefaults.standardUserDefaults
        for (item in _audiobooks.value) {
            recordHistoryItem(item)
        }
        val raw = _audiobooks.value.joinToString("\n") { serializeAudiobook(it) }
        val rawHist = audiobookHistoryMap.values.joinToString("\n") { serializeHistoryEntry(it) }
        defs.setObject(raw, forKey = KEY_AUDIOBOOKS_IOS)
        defs.setObject(rawHist, forKey = KEY_AUDIOBOOK_HISTORY_IOS)
        _currentAudiobook.value?.let { defs.setObject(it.id, forKey = KEY_LAST_AUDIOBOOK_ID) }
        defs.setObject(_playbackMode.value.name, forKey = KEY_LAST_MODE)
    }

    private fun loadAudiobooksFromDefaults() {
        val defs = NSUserDefaults.standardUserDefaults
        audiobookHistoryMap.clear()
        val rawHist = defs.stringForKey(KEY_AUDIOBOOK_HISTORY_IOS).orEmpty()
        if (rawHist.isNotBlank()) {
            for (line in rawHist.split("\n")) {
                val t = line.trim()
                if (t.isNotEmpty()) {
                    val parsed = deserializeHistoryEntry(t)
                    if (parsed != null) audiobookHistoryMap[parsed.signature] = parsed
                }
            }
        }

        val raw = defs.stringForKey(KEY_AUDIOBOOKS_IOS).orEmpty()
        if (raw.isNotBlank()) {
            val loaded = raw.split("\n").mapNotNull { line ->
                val t = line.trim()
                if (t.isEmpty()) null else deserializeAudiobook(t)?.let { base ->
                    if (base.lastPlayedAtMs == 0L && !base.isPlayed && base.positionMs == 0L) {
                        applySavedHistoryToItem(base)
                    } else {
                        recordHistoryItem(base)
                        base
                    }
                }
            }
            _audiobooks.value = loaded
            val lastId = defs.stringForKey(KEY_LAST_AUDIOBOOK_ID)
            val savedFound = loaded.find { it.id == lastId }
            val found = findBestResumeAudiobook(loaded, savedFound)
            _currentAudiobook.value = found
            if (found != null) {
                _audiobookPositionMs.value = found.positionMs
                _audiobookDurationMs.value = found.durationMs
                requestAudiobookCover(found)
            }
        }
        if (defs.stringForKey(KEY_LAST_MODE) == PlaybackMode.AUDIOBOOK.name && _currentAudiobook.value != null) {
            _playbackMode.value = PlaybackMode.AUDIOBOOK
            val cur = _currentAudiobook.value
            if (cur != null && cur.positionMs > 0L) {
                _statusMessage.value = "Připraveno od ${formatAudioDuration(cur.positionMs)}"
            }
        }
    }

    actual fun requestAudiobookCover(item: AudiobookItem) {
        val key = item.effectiveCoverKey()
        if (key.isBlank() || _audiobookCovers.value.containsKey(key)) return
        if (!loadingCoverKeys.add(key)) return
        dispatch_async(dispatch_get_global_queue(0, 0u)) {
            val bytes = AudiobookStorageIos.loadOrExtractCoverBytes(item)
            dispatch_async(dispatch_get_main_queue()) {
                loadingCoverKeys.remove(key)
                if (bytes != null && bytes.isNotEmpty()) {
                    _audiobookCovers.value = _audiobookCovers.value + (key to bytes)
                }
            }
        }
    }

    private fun serializeStation(st: RadioStation): String {
        val variantsEncoded = st.variants.joinToString(";;") { v ->
            val safeLabel = v.label.replace("|", " ").replace(";", " ").replace("\t", " ").replace("\n", " ")
            val safeUrl = v.url.replace("|", "").replace(";", "").replace("\t", "").replace("\n", "")
            "$safeLabel|$safeUrl|${v.bitrate}"
        }
        return listOf(
            st.id.replace("\t", " ").replace("\n", " "),
            st.name.replace("\t", " ").replace("\n", " "),
            st.streamUrl.replace("\t", "").replace("\n", ""),
            st.backupUrl.replace("\t", "").replace("\n", ""),
            st.faviconUrl.replace("\t", "").replace("\n", ""),
            st.qualityLabel.replace("\t", " ").replace("\n", " "),
            variantsEncoded,
            st.countryCode.replace("\t", "").replace("\n", ""),
            st.genre.name,
            st.tags.replace("\t", " ").replace("\n", " ")
        ).joinToString("\t")
    }

    private fun deserializeStation(raw: String): RadioStation? {
        val parts = raw.split("\t")
        if (parts.size < 3) return null
        val id = parts[0].trim()
        val name = parts[1].trim()
        val streamUrl = parts[2].trim()
        if (name.isEmpty() || streamUrl.isEmpty()) return null
        val backupUrl = parts.getOrNull(3)?.trim().orEmpty()
        val faviconUrl = parts.getOrNull(4)?.trim().orEmpty()
        val qualityLabel = parts.getOrNull(5)?.trim()?.ifEmpty { "128 kbps" } ?: "128 kbps"
        val variantsRaw = parts.getOrNull(6)?.trim().orEmpty()
        val countryCode = parts.getOrNull(7)?.trim()?.ifEmpty { "CZ" } ?: "CZ"
        val genreRaw = parts.getOrNull(8)?.trim().orEmpty()
        val tags = parts.getOrNull(9)?.trim().orEmpty()

        val parsedVariants = mutableListOf<StreamVariant>()
        if (variantsRaw.isNotEmpty()) {
            for (vToken in variantsRaw.split(";;")) {
                val vParts = vToken.split("|")
                if (vParts.size >= 2) {
                    val vLabel = vParts[0].trim().ifEmpty { qualityLabel }
                    val vUrl = vParts[1].trim()
                    val vBitrate = vParts.getOrNull(2)?.trim()?.toIntOrNull() ?: 128
                    if (vUrl.isNotEmpty()) parsedVariants.add(StreamVariant(label = vLabel, url = vUrl, bitrate = vBitrate))
                }
            }
        }
        val parsedGenre = RadioGenre.entries.firstOrNull { it.name == genreRaw && it != RadioGenre.ALL }
            ?: classifyStationGenre(name, tags)

        val fromAll = _allStations.value.find {
            it.id == id || (it.countryCode == countryCode && it.name.equals(name, ignoreCase = true))
        }
        return if (fromAll != null) {
            fromAll.copy(
                streamUrl = streamUrl.ifBlank { fromAll.streamUrl },
                backupUrl = backupUrl.ifBlank { fromAll.backupUrl },
                faviconUrl = faviconUrl.ifBlank { fromAll.faviconUrl },
                qualityLabel = qualityLabel.ifBlank { fromAll.qualityLabel },
                variants = if (parsedVariants.size > fromAll.variants.size) parsedVariants else fromAll.variants
            )
        } else {
            RadioStation(
                id = id.ifEmpty { "ios_saved" },
                name = name,
                streamUrl = streamUrl,
                backupUrl = backupUrl,
                faviconUrl = faviconUrl,
                qualityLabel = qualityLabel,
                variants = parsedVariants.ifEmpty { listOf(StreamVariant(qualityLabel, streamUrl)) },
                countryCode = countryCode,
                genre = parsedGenre,
                tags = tags
            )
        }
    }

    private fun saveStationsToCache(stations: List<RadioStation>) {
        try {
            val serialized = stations.joinToString("\n") { serializeStation(it) }
            NSUserDefaults.standardUserDefaults.setObject(serialized, forKey = KEY_CACHED_STATIONS_IOS)
        } catch (_: Exception) {
        }
    }

    private fun loadCachedStationsFromDefaults() {
        try {
            val raw = NSUserDefaults.standardUserDefaults.stringForKey(KEY_CACHED_STATIONS_IOS)
            if (raw.isNullOrBlank()) return
            val loaded = raw.split("\n").mapNotNull { line ->
                val t = line.trim()
                if (t.isNotEmpty()) deserializeStation(t) else null
            }
            if (loaded.isNotEmpty()) _allStations.value = mergeStationsWithDefaults(loaded)
        } catch (_: Exception) {
        }
    }

    private fun saveLastStationToDefaults(station: RadioStation) {
        val defs = NSUserDefaults.standardUserDefaults
        defs.setObject(station.id, forKey = KEY_LAST_STATION_ID)
        defs.setObject(serializeStation(station), forKey = KEY_LAST_STATION_DATA)
        defs.setObject(PlaybackMode.RADIO.name, forKey = KEY_LAST_MODE)
    }

    private fun saveAllPresetsToDefaults() {
        val defs = NSUserDefaults.standardUserDefaults
        val list = _presets.value
        for (i in 0..3) {
            val st = list.getOrNull(i)
            if (st != null) defs.setObject(serializeStation(st), forKey = "$KEY_PRESET_PREFIX$i")
            else defs.removeObjectForKey("$KEY_PRESET_PREFIX$i")
        }
    }

    private fun loadSavedStateFromDefaults() {
        val defs = NSUserDefaults.standardUserDefaults
        val loadedPresets = MutableList<RadioStation?>(4) { null }
        for (i in 0..3) {
            val rawPreset = defs.stringForKey("$KEY_PRESET_PREFIX$i")
            if (!rawPreset.isNullOrBlank()) loadedPresets[i] = deserializeStation(rawPreset)
        }
        _presets.value = loadedPresets

        var restored: RadioStation? = null
        val rawLastData = defs.stringForKey(KEY_LAST_STATION_DATA)
        if (!rawLastData.isNullOrBlank()) restored = deserializeStation(rawLastData)
        if (restored == null) {
            val lastId = defs.stringForKey(KEY_LAST_STATION_ID)
            if (!lastId.isNullOrBlank()) {
                restored = _allStations.value.find { it.id == lastId || it.name.equals(lastId, ignoreCase = true) }
            }
        }
        if (restored != null) {
            _currentStation.value = restored
            if (restored.faviconUrl.isNotBlank()) requestStationIcon(restored.faviconUrl)
        }
    }

    private fun parseRadioBrowserData(data: NSData, fallbackCountry: String): List<RadioStation> {
        val jsonArray = try {
            NSJSONSerialization.JSONObjectWithData(data, options = 0u, error = null) as? List<*>
        } catch (_: Exception) {
            null
        } ?: return emptyList()

        val buckets = LinkedHashMap<String, IosStationGroupBucket>()
        for (element in jsonArray) {
            val obj = element as? kotlin.collections.Map<*, *> ?: continue
            val name = (obj["name"] as? String)?.trim().orEmpty()
            val urlResolved = (obj["url_resolved"] as? String)?.trim().orEmpty()
            val urlOrig = (obj["url"] as? String)?.trim().orEmpty()
            val streamUrl = if (urlResolved.isNotEmpty()) urlResolved else urlOrig
            val codec = (obj["codec"] as? String)?.trim()?.uppercase().orEmpty()
            val bitrate = (obj["bitrate"] as? NSNumber)?.intValue?.let { if (it <= 0) 128 else it } ?: 128
            val favicon = (obj["favicon"] as? String)?.trim().orEmpty()
            val tags = (obj["tags"] as? String)?.trim().orEmpty()
            val country = (obj["countrycode"] as? String)?.trim()?.uppercase()?.ifEmpty { fallbackCountry } ?: fallbackCountry

            if (name.isEmpty() || streamUrl.isEmpty()) continue
            if (codec.contains("UNKNOWN") || streamUrl.endsWith(".asx", ignoreCase = true) || streamUrl.endsWith(".wma", ignoreCase = true)) continue
            val cleanName = name
                .replace(Regex("\\s*\\(\\d+\\s*kbps\\)", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*-\\s*\\d+\\s*kbps$", RegexOption.IGNORE_CASE), "")
                .trim()
            val bucketKey = "${country}_${cleanName.lowercase()}"
            val bucket = buckets.getOrPut(bucketKey) { IosStationGroupBucket(cleanName, country) }
            bucket.items.add(IosParsedStreamItem(streamUrl, bitrate, favicon, tags))
        }

        val result = mutableListOf<RadioStation>()
        var stationCounter = 0
        for ((_, bucket) in buckets) {
            stationCounter++
            val sorted = bucket.items.distinctBy { it.streamUrl }.sortedByDescending { it.bitrate }
            val primary = sorted.first()
            val backup = sorted.getOrNull(1)?.streamUrl ?: ""
            val icon = sorted.firstOrNull { it.favicon.isNotEmpty() }?.favicon ?: ""
            val combinedTags = sorted.map { it.tags }.filter { it.isNotBlank() }.distinct().joinToString(",")
            val variants = sorted.mapIndexed { idx, item ->
                val br = item.bitrate
                val label = if (sorted.count { it.bitrate == br } > 1) "${br} kbps (#${idx + 1})" else "${br} kbps"
                StreamVariant(label = label, url = item.streamUrl, bitrate = br)
            }
            val slug = bucket.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
            val cSlug = bucket.countryCode.lowercase()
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
        for (i in online.indices) if (i !in usedOnlineIndices) result.add(online[i])
        return result
    }

    private fun fetchCountryStationsIos(hosts: List<String>, countryCode: String, limit: Int): List<RadioStation> {
        for (host in hosts) {
            try {
                val apiUrl = "https://$host/json/stations/bycountrycodeexact/$countryCode?hidebroken=true&order=clickcount&reverse=true&limit=$limit"
                val data = NSURL.URLWithString(apiUrl)?.let { NSData.dataWithContentsOfURL(it) }
                if (data != null && data.length.toInt() > 10) {
                    val parsed = parseRadioBrowserData(data, countryCode)
                    if (parsed.isNotEmpty()) return parsed
                }
            } catch (_: Exception) {
            }
        }
        return emptyList()
    }

    private fun decodeCzechRdsBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val sb = StringBuilder(bytes.size)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            if (b0 == 0) break
            else if (b0 < 0x80) {
                sb.append(b0.toChar())
                i++
            } else if (b0 in 0xC2..0xDF && i + 1 < bytes.size) {
                val b1 = bytes[i + 1].toInt() and 0xFF
                if ((b1 and 0xC0) == 0x80) {
                    val cp = ((b0 and 0x1F) shl 6) or (b1 and 0x3F)
                    sb.append(if (cp in 0x80..0xFF) WINDOWS_1250_TABLE[cp - 0x80] else cp.toChar())
                    i += 2
                } else {
                    sb.append(WINDOWS_1250_TABLE[b0 - 0x80])
                    i++
                }
            } else if (b0 in 0xE0..0xEF && i + 2 < bytes.size) {
                val b1 = bytes[i + 1].toInt() and 0xFF
                val b2 = bytes[i + 2].toInt() and 0xFF
                if ((b1 and 0xC0) == 0x80 && (b2 and 0xC0) == 0x80) {
                    val cp = ((b0 and 0x0F) shl 12) or ((b1 and 0x3F) shl 6) or (b2 and 0x3F)
                    sb.append(if (cp in 0x80..0xFF) WINDOWS_1250_TABLE[cp - 0x80] else cp.toChar())
                    i += 3
                } else {
                    sb.append(WINDOWS_1250_TABLE[b0 - 0x80])
                    i++
                }
            } else {
                sb.append(WINDOWS_1250_TABLE[b0 - 0x80])
                i++
            }
        }
        var s = sb.toString()
            .replace("&amp;", "&").replace("&quot;", "\"")
            .replace("&#039;", "'").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ")
        if (s.contains("&#")) {
            s = DECIMAL_ENTITY_REGEX.replace(s) { m ->
                m.groupValues[1].toIntOrNull()?.takeIf { it in 32..0x10FFFF }?.toChar()?.toString() ?: m.value
            }
            s = HEX_ENTITY_REGEX.replace(s) { m ->
                m.groupValues[1].toIntOrNull(16)?.takeIf { it in 32..0x10FFFF }?.toChar()?.toString() ?: m.value
            }
        }
        return s.replace(Regex("\\s+"), " ").trim()
    }

    private fun startIosRdsPolling() {
        if (rdsPollingActive) return
        rdsPollingActive = true
        scheduleNextIosRdsPoll()
    }

    private fun scheduleNextIosRdsPoll() {
        if (!_isPlaying.value || _playbackMode.value != PlaybackMode.RADIO) {
            rdsPollingActive = false
            return
        }
        val streamUrl = _currentStation.value.streamUrl
        if (streamUrl.contains("stream.radiojar.com/")) {
            val mount = streamUrl.substringAfter("stream.radiojar.com/").substringBefore("?").substringBefore("/").trim()
            if (mount.isNotEmpty()) {
                val apiUrl = "https://www.radiojar.com/api/stations/$mount/now_playing/"
                dispatch_async(dispatch_get_global_queue(0, 0u)) {
                    val data = NSURL.URLWithString(apiUrl)?.let { NSData.dataWithContentsOfURL(it) }
                    if (data != null && data.length.toInt() in 2..8192) {
                        val bytes = ByteArray(data.length.toInt())
                        bytes.usePinned { pinned -> memcpy(pinned.addressOf(0), data.bytes, data.length) }
                        val jsonStr = decodeCzechRdsBytes(bytes)
                        val title = Regex("\"title\"\\s*:\\s*\"([^\"]*)\"").find(jsonStr)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                        val artist = Regex("\"artist\"\\s*:\\s*\"([^\"]*)\"").find(jsonStr)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                        val combined = if (artist.isNotEmpty() && title.isNotEmpty()) "$artist — $title" else title
                        if (combined.isNotEmpty()) {
                            dispatch_async(dispatch_get_main_queue()) {
                                if (_isPlaying.value && _playbackMode.value == PlaybackMode.RADIO) {
                                    _rdsText.value = combined
                                    notifyIosNowPlayingBridge()
                                }
                            }
                        }
                    }
                }
            }
        }
        val delay = dispatch_time(DISPATCH_TIME_NOW, (10L * NSEC_PER_SEC.toLong()))
        dispatch_after(delay, dispatch_get_main_queue()) { scheduleNextIosRdsPoll() }
    }

    private fun tryFallbackRadioStreamIos() {
        if (_playbackMode.value != PlaybackMode.RADIO || !_isPlaying.value) return
        val st = _currentStation.value
        if (!triedBackupForCurrentStation && st.backupUrl.isNotBlank() && st.backupUrl != st.streamUrl) {
            triedBackupForCurrentStation = true
            _statusMessage.value = "Přepínám na záložní stream..."
            playResolvedStreamUrlIos(st.backupUrl, st.name)
        }
    }

    private fun startAudiobookProgressPolling() {
        if (audiobookPollingActive) return
        audiobookPollingActive = true
        scheduleNextAudiobookTick()
    }

    private fun scheduleNextAudiobookTick() {
        if (!_isPlaying.value || _playbackMode.value != PlaybackMode.AUDIOBOOK) {
            audiobookPollingActive = false
            return
        }
        syncCurrentAudiobookProgress(persist = true)
        notifyIosNowPlayingBridge()
        val delay = dispatch_time(DISPATCH_TIME_NOW, (1000L * NSEC_PER_MSEC.toLong()))
        dispatch_after(delay, dispatch_get_main_queue()) { scheduleNextAudiobookTick() }
    }

    private fun isLocalAvItemReady(avItem: AVPlayerItem): Boolean {
        val durSec = CMTimeGetSeconds(avItem.duration)
        return !durSec.isNaN() && durSec.isFinite() && durSec > 0.0
    }

    private fun syncCurrentAudiobookProgress(persist: Boolean) {
        if (pendingAudiobookSeekMs >= 0L || currentAudiobookItemFailed) return
        val p = player ?: return
        val avItem = p.currentItem ?: return
        if (!isLocalAvItemReady(avItem)) return
        val curItem = _currentAudiobook.value ?: return
        val posSec = CMTimeGetSeconds(p.currentTime())
        if (posSec.isNaN() || !posSec.isFinite() || posSec < 0.0) return
        val durSec = CMTimeGetSeconds(avItem.duration)
        val posMs = (posSec * 1000.0).toLong()
        val durMs = if (!durSec.isNaN() && durSec.isFinite() && durSec > 0.0) (durSec * 1000.0).toLong() else curItem.durationMs
        if (posMs < 500L && curItem.positionMs > 5_000L) {
            return
        }
        val now = currentEpochMs()
        _audiobookPositionMs.value = posMs
        if (durMs > 0L) _audiobookDurationMs.value = durMs
        val updated = curItem.copy(
            positionMs = posMs,
            durationMs = if (durMs > 0L) durMs else curItem.durationMs,
            lastPlayedAtMs = now
        )
        recordHistoryItem(updated)
        _currentAudiobook.value = updated
        _audiobooks.value = _audiobooks.value.map { if (it.id == updated.id) updated else it }
        if (persist) saveAudiobooksToDefaults()
    }

    private fun ensureAudioObservers() {
        if (audioObserversRegistered) return
        audioObserversRegistered = true
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(AVAudioSessionInterruptionNotification, null, NSOperationQueue.mainQueue) { notification ->
            val typeVal = (notification?.userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedLongValue ?: 0uL
            if (typeVal == 1uL && _isPlaying.value) {
                wasPlayingBeforeInterruption = true
                if (_playbackMode.value == PlaybackMode.AUDIOBOOK) syncCurrentAudiobookProgress(persist = true)
                player?.pause()
                _isPlaying.value = false
                _statusMessage.value = "Pozastaveno (hovor)"
                notifyIosNowPlayingBridge()
            } else if (typeVal == 0uL && wasPlayingBeforeInterruption) {
                wasPlayingBeforeInterruption = false
                if (_playbackMode.value == PlaybackMode.AUDIOBOOK) _currentAudiobook.value?.let { selectAndPlayAudiobook(it) }
                else playStation(_currentStation.value)
            }
        }
        center.addObserverForName(AVAudioSessionRouteChangeNotification, null, NSOperationQueue.mainQueue) { notification ->
            val reasonVal = (notification?.userInfo?.get(AVAudioSessionRouteChangeReasonKey) as? NSNumber)?.unsignedLongValue ?: 0uL
            if (reasonVal == 2uL && _isPlaying.value) {
                if (_playbackMode.value == PlaybackMode.AUDIOBOOK) syncCurrentAudiobookProgress(persist = true)
                player?.pause()
                _isPlaying.value = false
                _statusMessage.value = "Pozastaveno (sluchátka odpojena)"
                notifyIosNowPlayingBridge()
            }
        }
        center.addObserverForName(AVPlayerItemDidPlayToEndTimeNotification, null, NSOperationQueue.mainQueue) { _ ->
            if (_playbackMode.value == PlaybackMode.AUDIOBOOK) onAudiobookFinished()
        }
        center.addObserverForName(AVPlayerItemFailedToPlayToEndTimeNotification, null, NSOperationQueue.mainQueue) { _ ->
            if (_playbackMode.value == PlaybackMode.RADIO) {
                tryFallbackRadioStreamIos()
            } else {
                currentAudiobookItemFailed = true
                pendingAudiobookSeekMs = -1L
                _isPlaying.value = false
                _statusMessage.value = "Nelze přehrát soubor"
                notifyIosNowPlayingBridge()
            }
        }
        center.addObserverForName(NOTIF_REMOTE_SEEK, null, NSOperationQueue.mainQueue) { notification ->
            val sec = (notification?.`object` as? NSNumber)?.doubleValue
            if (sec != null && !sec.isNaN() && sec.isFinite() && sec >= 0.0) {
                seekAudiobookTo((sec * 1000.0).toLong())
            }
        }
        center.addObserverForName(NOTIF_APP_WILL_BACKGROUND, null, NSOperationQueue.mainQueue) { _ ->
            if (_playbackMode.value == PlaybackMode.AUDIOBOOK && _isPlaying.value) {
                syncCurrentAudiobookProgress(persist = true)
            } else {
                saveAudiobooksToDefaults()
            }
            NSUserDefaults.standardUserDefaults.synchronize()
        }
    }

    private fun orderedChaptersOfSameBook(bookKey: String, sourceList: List<AudiobookItem>): List<AudiobookItem> {
        return groupAudiobooksIntoBooks(sourceList).find { it.key == bookKey }?.chapters
            ?: sourceList.filter { it.effectiveBookKey() == bookKey }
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
            val done = cur.copy(isPlayed = true, positionMs = 0L, durationMs = liveDur, lastPlayedAtMs = currentEpochMs())
            recordHistoryItem(done)
            _audiobooks.value = _audiobooks.value.map { if (it.id == done.id) done else it }
        }
    }

    private fun onAudiobookFinished() {
        val finished = _currentAudiobook.value ?: return
        pendingAudiobookSeekMs = -1L
        val marked = finished.copy(positionMs = 0L, isPlayed = true, lastPlayedAtMs = currentEpochMs())
        recordHistoryItem(marked)
        val newList = _audiobooks.value.map { if (it.id == marked.id) marked else it }
        _audiobooks.value = newList
        _currentAudiobook.value = marked
        _audiobookPositionMs.value = 0L
        saveAudiobooksToDefaults()

        val sameBookChapters = orderedChaptersOfSameBook(marked.effectiveBookKey(), newList)
        val idx = sameBookChapters.indexOfFirst { it.id == marked.id }
        val nextUnplayed = if (idx >= 0 && idx + 1 < sameBookChapters.size) {
            sameBookChapters.subList(idx + 1, sameBookChapters.size).firstOrNull { !it.isPlayed }
        } else null

        if (nextUnplayed != null) {
            selectAndPlayAudiobook(nextUnplayed)
        } else {
            _isPlaying.value = false
            _statusMessage.value = "Audiokniha dohrána"
            notifyIosNowPlayingBridge()
        }
    }

    actual fun setWatchStationListOpen(open: Boolean) {
        _isWatchStationListOpen.value = open
    }

    actual fun onRotaryScroll(delta: Float) {
        if (_isWatchStationListOpen.value) {
            watchScrollCounter++
            _watchListScrollEvent.value = watchScrollCounter to delta
        }
    }

    actual fun adjustVolume(direction: Int) {
        _volumePercent.value = (_volumePercent.value + direction * 5).coerceIn(0, 100)
    }

    actual fun togglePlayback() {
        if (_playbackMode.value == PlaybackMode.AUDIOBOOK) {
            if (_isPlaying.value) {
                wasPlayingBeforeInterruption = false
                syncCurrentAudiobookProgress(persist = true)
                pendingAudiobookSeekMs = -1L
                player?.pause()
                _isPlaying.value = false
                val pos = _audiobookPositionMs.value
                val posLbl = if (pos > 0L) " (${formatAudioDuration(pos)})" else ""
                _statusMessage.value = "Pozastaveno$posLbl"
                notifyIosNowPlayingBridge()
            } else {
                val cur = findBestResumeAudiobook(_audiobooks.value, _currentAudiobook.value)
                if (cur != null) selectAndPlayAudiobook(cur)
            }
            return
        }
        if (_isPlaying.value) {
            wasPlayingBeforeInterruption = false
            rdsPollingActive = false
            player?.pause()
            _isPlaying.value = false
            _statusMessage.value = "Zastaveno"
            _rdsText.value = ""
            notifyIosNowPlayingBridge()
        } else {
            playStation(_currentStation.value)
        }
    }

    actual fun playNextStation() {
        if (_playbackMode.value == PlaybackMode.AUDIOBOOK) {
            if (_isPlaying.value) syncCurrentAudiobookProgress(persist = false)
            val cur = _currentAudiobook.value ?: return
            val chapters = orderedChaptersOfSameBook(cur.effectiveBookKey(), _audiobooks.value)
            if (chapters.isEmpty()) return
            val idx = chapters.indexOfFirst { it.id == cur.id }
            val next = if (idx in chapters.indices) chapters[(idx + 1) % chapters.size] else chapters.first()
            finalizeOutgoingChapterIfNearEnd(cur.id, next.id)
            selectAndPlayAudiobook(next)
            return
        }
        val favs = _presets.value.filterNotNull()
        val list = if (favs.isNotEmpty()) favs else _allStations.value
        if (list.isEmpty()) return
        val cur = _currentStation.value
        val idx = list.indexOfFirst { it.id == cur.id || it.name.equals(cur.name, ignoreCase = true) }
        val next = if (idx in list.indices) list[(idx + 1) % list.size] else list.first()
        selectAndPlayStation(next)
    }

    actual fun playPreviousStation() {
        if (_playbackMode.value == PlaybackMode.AUDIOBOOK) {
            if (_isPlaying.value) syncCurrentAudiobookProgress(persist = true)
            val cur = _currentAudiobook.value ?: return
            val chapters = orderedChaptersOfSameBook(cur.effectiveBookKey(), _audiobooks.value)
            if (chapters.isEmpty()) return
            val idx = chapters.indexOfFirst { it.id == cur.id }
            val prev = if (idx in chapters.indices) chapters[(idx - 1 + chapters.size) % chapters.size] else chapters.last()
            selectAndPlayAudiobook(prev)
            return
        }
        val favs = _presets.value.filterNotNull()
        val list = if (favs.isNotEmpty()) favs else _allStations.value
        if (list.isEmpty()) return
        val cur = _currentStation.value
        val idx = list.indexOfFirst { it.id == cur.id || it.name.equals(cur.name, ignoreCase = true) }
        val prev = if (idx in list.indices) list[(idx - 1 + list.size) % list.size] else list.last()
        selectAndPlayStation(prev)
    }

    actual fun switchToRadioMode(autoPlayIfWasPlaying: Boolean) {
        val wasPlaying = _isPlaying.value
        if (_playbackMode.value == PlaybackMode.AUDIOBOOK && wasPlaying) {
            syncCurrentAudiobookProgress(persist = true)
        }
        pendingAudiobookSeekMs = -1L
        _playbackMode.value = PlaybackMode.RADIO
        if (wasPlaying && autoPlayIfWasPlaying) {
            playStation(_currentStation.value)
        } else {
            if (wasPlaying) {
                player?.pause()
                _isPlaying.value = false
            }
            _statusMessage.value = "Připraveno k poslechu"
            saveLastStationToDefaults(_currentStation.value)
            notifyIosNowPlayingBridge()
        }
    }

    actual fun switchToAudiobookMode(autoPlayIfWasPlaying: Boolean) {
        val target = findBestResumeAudiobook(_audiobooks.value, _currentAudiobook.value) ?: return
        val wasPlaying = _isPlaying.value
        rdsPollingActive = false
        _playbackMode.value = PlaybackMode.AUDIOBOOK
        _currentAudiobook.value = target
        _audiobookPositionMs.value = target.positionMs
        _audiobookDurationMs.value = target.durationMs
        requestAudiobookCover(target)
        if (wasPlaying && autoPlayIfWasPlaying) {
            selectAndPlayAudiobook(target)
        } else {
            if (wasPlaying) {
                player?.pause()
                _isPlaying.value = false
            }
            _statusMessage.value = if (target.positionMs > 0L) {
                "Připraveno od ${formatAudioDuration(target.positionMs)}"
            } else {
                "Připraveno k poslechu"
            }
            saveAudiobooksToDefaults()
            notifyIosNowPlayingBridge()
        }
    }

    actual fun selectAndPlayStation(station: RadioStation) {
        if (_playbackMode.value == PlaybackMode.AUDIOBOOK && _isPlaying.value) syncCurrentAudiobookProgress(persist = true)
        pendingAudiobookSeekMs = -1L
        _playbackMode.value = PlaybackMode.RADIO
        _currentStation.value = station
        saveLastStationToDefaults(station)
        if (station.faviconUrl.isNotBlank()) requestStationIcon(station.faviconUrl)
        playStation(station)
    }

    actual fun selectStationVariant(station: RadioStation, variant: StreamVariant) {
        val updated = station.copy(streamUrl = variant.url, qualityLabel = variant.label)
        _allStations.value = _allStations.value.map {
            if (it.id == station.id || (it.countryCode == station.countryCode && it.name.equals(station.name, ignoreCase = true))) updated else it
        }
        _presets.value = _presets.value.map {
            if (it != null && (it.id == station.id || it.name.equals(station.name, ignoreCase = true))) updated else it
        }
        saveAllPresetsToDefaults()
        selectAndPlayStation(updated)
    }

    private fun resolvePlaylistStreamUrlIos(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val lower = trimmed.lowercase()
        if (!lower.endsWith(".m3u") && !lower.endsWith(".pls") && !lower.contains(".m3u?") && !lower.contains(".pls?")) {
            return trimmed
        }
        val data = NSURL.URLWithString(trimmed)?.let { NSData.dataWithContentsOfURL(it) } ?: return trimmed
        val len = data.length.toInt()
        if (len !in 4..65536) return trimmed
        val bytes = ByteArray(len)
        bytes.usePinned { pinned -> memcpy(pinned.addressOf(0), data.bytes, data.length) }
        val text = bytes.decodeToString()
        for (rawLine in text.split("\n", "\r")) {
            val l = rawLine.trim()
            if (l.startsWith("http://", ignoreCase = true) || l.startsWith("https://", ignoreCase = true)) return l
            if (l.startsWith("File", ignoreCase = true) && l.contains("=")) {
                val afterEq = l.substringAfter("=").trim()
                if (afterEq.startsWith("http", ignoreCase = true)) return afterEq
            }
        }
        return trimmed
    }

    private fun playStation(station: RadioStation) {
        ensureAudioObservers()
        triedBackupForCurrentStation = false
        _playbackMode.value = PlaybackMode.RADIO
        _isPlaying.value = true
        _statusMessage.value = "Připojuji: ${station.name}..."
        _rdsText.value = ""
        saveLastStationToDefaults(station)
        playResolvedStreamUrlIos(station.streamUrl, station.name)
    }

    private fun playResolvedStreamUrlIos(targetUrl: String, stationName: String) {
        val reqToken = ++radioLoadToken
        val lower = targetUrl.trim().lowercase()
        if (lower.endsWith(".m3u") || lower.endsWith(".pls") || lower.contains(".m3u?") || lower.contains(".pls?")) {
            dispatch_async(dispatch_get_global_queue(0, 0u)) {
                val resolved = resolvePlaylistStreamUrlIos(targetUrl)
                dispatch_async(dispatch_get_main_queue()) {
                    if (reqToken == radioLoadToken && _playbackMode.value == PlaybackMode.RADIO) {
                        startAvPlayerDirectStreamIos(resolved, stationName)
                    }
                }
            }
        } else {
            startAvPlayerDirectStreamIos(targetUrl.trim(), stationName)
        }
    }

    private fun startAvPlayerDirectStreamIos(directUrl: String, stationName: String) {
        try {
            val session = AVAudioSession.sharedInstance()
            session.setCategory(AVAudioSessionCategoryPlayback, error = null)
            session.setActive(true, error = null)
        } catch (_: Exception) {
        }
        val nsUrl = NSURL.URLWithString(directUrl) ?: return
        val item = AVPlayerItem.playerItemWithURL(nsUrl)
        if (player == null) player = AVPlayer.playerWithPlayerItem(item) else player?.replaceCurrentItemWithPlayerItem(item)
        player?.play()
        _isPlaying.value = true
        _statusMessage.value = "Hraje: $stationName"
        notifyIosNowPlayingBridge()
        startIosRdsPolling()
    }

    actual fun pickAudiobookFiles() {
        _isImportingAudiobooks.value = true
        AudiobookStorageIos.pickFilesOrZip { imported ->
            mergeImportedAudiobooks(imported)
            _isImportingAudiobooks.value = false
        }
    }

    actual fun pickAudiobookFolder() {
        _isImportingAudiobooks.value = true
        AudiobookStorageIos.pickFolder { imported ->
            mergeImportedAudiobooks(imported)
            _isImportingAudiobooks.value = false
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
        saveAudiobooksToDefaults()
        groupAudiobooksIntoBooks(merged, _currentAudiobook.value?.id).forEach { requestAudiobookCover(it.representativeItem) }
    }

    actual fun selectAndPlayAudiobook(item: AudiobookItem) {
        if (_playbackMode.value == PlaybackMode.AUDIOBOOK && _isPlaying.value && _currentAudiobook.value?.id != item.id) {
            syncCurrentAudiobookProgress(persist = false)
            finalizeOutgoingChapterIfNearEnd(_currentAudiobook.value?.id, item.id)
        }
        ensureAudioObservers()
        val now = currentEpochMs()
        val currentList = _audiobooks.value
        val latest = currentList.find { it.id == item.id } ?: applySavedHistoryToItem(item)
        val sameBookChapters = orderedChaptersOfSameBook(latest.effectiveBookKey(), currentList)
        val latestIdx = sameBookChapters.indexOfFirst { it.id == latest.id }
        val allFollowingWerePlayed = latest.isPlayed && latestIdx >= 0 &&
            sameBookChapters.drop(latestIdx).all { it.isPlayed }
        val idsToReset: Set<String> = if (allFollowingWerePlayed && sameBookChapters.size > 1) {
            sameBookChapters.drop(latestIdx).map { it.id }.toSet()
        } else {
            emptySet()
        }

        val shouldRestartThis = latest.isPlayed && latest.positionMs <= 0L
        val preparedItem = latest.copy(
            isPlayed = false,
            positionMs = if (shouldRestartThis || idsToReset.contains(latest.id)) 0L else latest.positionMs,
            lastPlayedAtMs = now
        )
        val smartStartPosMs = computeSmartResumePositionMs(preparedItem.positionMs, preparedItem.durationMs)

        val updatedList = currentList.map { existing ->
            when {
                existing.id == preparedItem.id -> {
                    recordHistoryItem(preparedItem)
                    preparedItem
                }
                idsToReset.contains(existing.id) -> {
                    val reset = existing.copy(isPlayed = false, positionMs = 0L)
                    recordHistoryItem(reset)
                    reset
                }
                else -> existing
            }
        }

        val loadToken = ++audiobookLoadToken
        currentAudiobookItemFailed = false
        pendingAudiobookSeekMs = smartStartPosMs
        _playbackMode.value = PlaybackMode.AUDIOBOOK
        _currentAudiobook.value = preparedItem
        _audiobookPositionMs.value = preparedItem.positionMs
        _audiobookDurationMs.value = preparedItem.durationMs
        _audiobooks.value = updatedList
        _statusMessage.value = if (preparedItem.zipEntryPath.isNotEmpty()) {
            "Rozbaluji: ${preparedItem.title}..."
        } else {
            "Načítám: ${preparedItem.title}..."
        }
        rdsPollingActive = false
        _rdsText.value = ""
        requestAudiobookCover(preparedItem)
        saveAudiobooksToDefaults()

        dispatch_async(dispatch_get_global_queue(0, 0u)) {
            val localPath = AudiobookStorageIos.resolvePlayablePath(preparedItem)
            dispatch_async(dispatch_get_main_queue()) {
                if (loadToken != audiobookLoadToken || _playbackMode.value != PlaybackMode.AUDIOBOOK) return@dispatch_async
                if (localPath == null) {
                    pendingAudiobookSeekMs = -1L
                    _isPlaying.value = false
                    _statusMessage.value = "Soubor nelze otevřít"
                    notifyIosNowPlayingBridge()
                    return@dispatch_async
                }
                try {
                    val session = AVAudioSession.sharedInstance()
                    session.setCategory(AVAudioSessionCategoryPlayback, error = null)
                    session.setActive(true, error = null)
                } catch (_: Exception) {
                }
                val fileUrl = NSURL.fileURLWithPath(localPath)
                val avItem = AVPlayerItem.playerItemWithURL(fileUrl)
                player?.pause()
                if (player == null) player = AVPlayer.playerWithPlayerItem(avItem) else player?.replaceCurrentItemWithPlayerItem(avItem)
                _isPlaying.value = true
                _statusMessage.value = "Audiokniha: ${preparedItem.title}"
                waitForItemReadyAndSeekIos(loadToken, avItem, smartStartPosMs, 45)
            }
        }
    }

    private fun waitForItemReadyAndSeekIos(
        token: Int,
        avItem: AVPlayerItem,
        targetStartPosMs: Long,
        attemptsLeft: Int
    ) {
        if (token != audiobookLoadToken || _playbackMode.value != PlaybackMode.AUDIOBOOK || currentAudiobookItemFailed) return
        if (isLocalAvItemReady(avItem) || attemptsLeft <= 0) {
            if (targetStartPosMs > 0L) {
                player?.seekToTime(CMTimeMakeWithSeconds(targetStartPosMs.toDouble() / 1000.0, 1000))
            }
            player?.play()
            val settleDelay = dispatch_time(DISPATCH_TIME_NOW, (320L * NSEC_PER_MSEC.toLong()))
            dispatch_after(settleDelay, dispatch_get_main_queue()) {
                if (token == audiobookLoadToken) {
                    pendingAudiobookSeekMs = -1L
                    startAudiobookProgressPolling()
                    notifyIosNowPlayingBridge()
                }
            }
            return
        }
        val retryDelay = dispatch_time(DISPATCH_TIME_NOW, (60L * NSEC_PER_MSEC.toLong()))
        dispatch_after(retryDelay, dispatch_get_main_queue()) {
            waitForItemReadyAndSeekIos(token, avItem, targetStartPosMs, attemptsLeft - 1)
        }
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
        saveAudiobooksToDefaults()
        val freshFirst = updated.find { it.id == first.id } ?: first.copy(isPlayed = false, positionMs = 0L)
        selectAndPlayAudiobook(freshFirst)
    }

    actual fun markPreviousChaptersPlayed(upToItemId: String) {
        val target = _audiobooks.value.find { it.id == upToItemId } ?: return
        val chapters = orderedChaptersOfSameBook(target.effectiveBookKey(), _audiobooks.value)
        val idx = chapters.indexOfFirst { it.id == upToItemId }
        if (idx <= 0) return
        val prevIds = chapters.subList(0, idx).map { it.id }.toSet()
        val now = currentEpochMs()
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
        saveAudiobooksToDefaults()
    }

    actual fun seekAudiobookTo(positionMs: Long) {
        if (_playbackMode.value != PlaybackMode.AUDIOBOOK) return
        val target = positionMs.coerceAtLeast(0L)
        val now = currentEpochMs()
        pendingAudiobookSeekMs = target
        player?.seekToTime(CMTimeMakeWithSeconds(target.toDouble() / 1000.0, 1000))
        val settleDelay = dispatch_time(DISPATCH_TIME_NOW, (250L * NSEC_PER_MSEC.toLong()))
        dispatch_after(settleDelay, dispatch_get_main_queue()) {
            if (pendingAudiobookSeekMs == target) pendingAudiobookSeekMs = -1L
        }
        _audiobookPositionMs.value = target
        val cur = _currentAudiobook.value ?: return
        val updated = cur.copy(positionMs = target, isPlayed = false, lastPlayedAtMs = now)
        recordHistoryItem(updated)
        _currentAudiobook.value = updated
        _audiobooks.value = _audiobooks.value.map { if (it.id == updated.id) updated else it }
        saveAudiobooksToDefaults()
        notifyIosNowPlayingBridge()
    }

    actual fun seekAudiobookRelative(deltaMs: Long) {
        val dur = _audiobookDurationMs.value
        val raw = (_audiobookPositionMs.value + deltaMs).coerceAtLeast(0L)
        seekAudiobookTo(if (dur > 0L) raw.coerceAtMost(dur) else raw)
    }

    actual fun toggleAudiobookPlayed(itemId: String) {
        val now = currentEpochMs()
        val updatedList = _audiobooks.value.map { item ->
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
        _audiobooks.value = updatedList
        _currentAudiobook.value = updatedList.find { it.id == _currentAudiobook.value?.id }
        if (_currentAudiobook.value?.id == itemId && _currentAudiobook.value?.isPlayed == true) {
            _audiobookPositionMs.value = 0L
        }
        saveAudiobooksToDefaults()
    }

    actual fun toggleAudiobookGroupPlayed(groupKey: String) {
        val currentGroupItems = _audiobooks.value.filter { it.effectiveBookKey() == groupKey }
        if (currentGroupItems.isEmpty()) return
        val markPlayed = !currentGroupItems.all { it.isPlayed }
        val now = currentEpochMs()
        val updatedList = _audiobooks.value.map { item ->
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
        _audiobooks.value = updatedList
        _currentAudiobook.value = updatedList.find { it.id == _currentAudiobook.value?.id }
        if (markPlayed && _currentAudiobook.value?.effectiveBookKey() == groupKey) {
            _audiobookPositionMs.value = 0L
        }
        saveAudiobooksToDefaults()
    }

    private fun scheduleStorageCleanupIos(remaining: List<AudiobookItem>) {
        val snapshot = remaining.toList()
        dispatch_async(dispatch_get_global_queue(0, 0u)) {
            AudiobookStorageIos.cleanupUnreferencedStorageFiles(snapshot)
        }
    }

    actual fun removeAudiobook(itemId: String) {
        val wasCurrent = _currentAudiobook.value?.id == itemId
        if (wasCurrent && _playbackMode.value == PlaybackMode.AUDIOBOOK && _isPlaying.value) {
            pendingAudiobookSeekMs = -1L
            player?.pause()
            _isPlaying.value = false
            _statusMessage.value = "Připraveno k poslechu"
            notifyIosNowPlayingBridge()
        }
        val remaining = _audiobooks.value.filterNot { it.id == itemId }
        _audiobooks.value = remaining
        if (wasCurrent) {
            val next = findBestResumeAudiobook(remaining, null)
            _currentAudiobook.value = next
            _audiobookPositionMs.value = next?.positionMs ?: 0L
            _audiobookDurationMs.value = next?.durationMs ?: 0L
            if (remaining.isEmpty()) _playbackMode.value = PlaybackMode.RADIO
        }
        saveAudiobooksToDefaults()
        scheduleStorageCleanupIos(remaining)
    }

    actual fun removeAudiobookGroup(groupKey: String) {
        val wasCurrentInGroup = _currentAudiobook.value?.effectiveBookKey() == groupKey
        if (wasCurrentInGroup && _playbackMode.value == PlaybackMode.AUDIOBOOK && _isPlaying.value) {
            pendingAudiobookSeekMs = -1L
            player?.pause()
            _isPlaying.value = false
            _statusMessage.value = "Připraveno k poslechu"
            notifyIosNowPlayingBridge()
        }
        val remaining = _audiobooks.value.filterNot { it.effectiveBookKey() == groupKey }
        _audiobooks.value = remaining
        if (wasCurrentInGroup) {
            val next = findBestResumeAudiobook(remaining, null)
            _currentAudiobook.value = next
            _audiobookPositionMs.value = next?.positionMs ?: 0L
            _audiobookDurationMs.value = next?.durationMs ?: 0L
            if (remaining.isEmpty()) _playbackMode.value = PlaybackMode.RADIO
        }
        saveAudiobooksToDefaults()
        scheduleStorageCleanupIos(remaining)
    }

    actual fun removePlayedAudiobooks() {
        val curId = _currentAudiobook.value?.id
        for (played in _audiobooks.value) {
            if (played.isPlayed) recordHistoryItem(played)
        }
        val remaining = _audiobooks.value.filterNot {
            it.isPlayed && !(it.id == curId && _isPlaying.value && _playbackMode.value == PlaybackMode.AUDIOBOOK)
        }
        _audiobooks.value = remaining
        if (_currentAudiobook.value != null && remaining.none { it.id == curId }) {
            val next = findBestResumeAudiobook(remaining, null)
            _currentAudiobook.value = next
            _audiobookPositionMs.value = next?.positionMs ?: 0L
            _audiobookDurationMs.value = next?.durationMs ?: 0L
            if (remaining.isEmpty()) _playbackMode.value = PlaybackMode.RADIO
        }
        saveAudiobooksToDefaults()
        scheduleStorageCleanupIos(remaining)
    }

    actual fun saveCurrentToPreset(index: Int) {
        saveStationToPreset(index, _currentStation.value)
    }

    actual fun saveStationToPreset(index: Int, station: RadioStation?) {
        if (index !in 0..3) return
        val list = _presets.value.toMutableList()
        list[index] = station
        _presets.value = list
        saveAllPresetsToDefaults()
    }

    actual fun refreshOnlineStations() {
        if (_isUpdatingStations.value) return
        _isUpdatingStations.value = true
        dispatch_async(dispatch_get_global_queue(0, 0u)) {
            val hosts = listOf("de1.api.radio-browser.info", "at1.api.radio-browser.info", "nl1.api.radio-browser.info", "fi1.api.radio-browser.info")
            val czStations = fetchCountryStationsIos(hosts, "CZ", 1500)
            val skStations = fetchCountryStationsIos(hosts, "SK", 1000)
            val fetched = czStations + skStations
            dispatch_async(dispatch_get_main_queue()) {
                if (fetched.isNotEmpty()) {
                    val merged = mergeStationsWithDefaults(fetched)
                    _allStations.value = merged
                    saveStationsToCache(merged)
                }
                _isUpdatingStations.value = false
            }
        }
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
        val clean = url.trim()
        if (clean.isEmpty() || _stationIcons.value.containsKey(clean)) return
        if (!loadingIconUrls.add(clean)) return
        dispatch_async(dispatch_get_global_queue(0, 0u)) {
            val data = NSURL.URLWithString(clean)?.let { NSData.dataWithContentsOfURL(it) }
            val bytes = if (data != null && data.length.toInt() in 1..(512 * 1024)) {
                ByteArray(data.length.toInt()).also { arr ->
                    arr.usePinned { pinned -> memcpy(pinned.addressOf(0), data.bytes, data.length) }
                }
            } else {
                null
            }
            dispatch_async(dispatch_get_main_queue()) {
                loadingIconUrls.remove(clean)
                if (bytes != null && bytes.isNotEmpty()) {
                    putIconInBoundedCache(clean, bytes)
                }
            }
        }
    }

    actual fun cycleSleepTimer() {
        val options = listOf(0, 15, 30, 45, 60, 90)
        val cur = _sleepTimerRemainingMinutes.value
        val nextMinutes = options.firstOrNull { it > cur } ?: 0
        setIosSleepTimerMinutes(nextMinutes)
    }

    private fun setIosSleepTimerMinutes(minutes: Int) {
        val gen = ++sleepTimerGeneration
        _sleepTimerRemainingMinutes.value = minutes
        if (minutes <= 0) return
        scheduleNextIosSleepMinuteTick(gen)
    }

    private fun scheduleNextIosSleepMinuteTick(gen: Int) {
        val oneMinuteDelay = dispatch_time(DISPATCH_TIME_NOW, (60L * NSEC_PER_SEC.toLong()))
        dispatch_after(oneMinuteDelay, dispatch_get_main_queue()) {
            if (gen != sleepTimerGeneration) return@dispatch_after
            val rem = _sleepTimerRemainingMinutes.value - 1
            if (rem <= 0) {
                _sleepTimerRemainingMinutes.value = 0
                if (_isPlaying.value) togglePlayback()
            } else {
                _sleepTimerRemainingMinutes.value = rem
                scheduleNextIosSleepMinuteTick(gen)
            }
        }
    }

    actual fun toggleOneShotPreAlarm() {
        _isPreAlarmEnabled.value = false
        _preAlarmLabel.value = "Předbuzení vypnuto"
    }
}
