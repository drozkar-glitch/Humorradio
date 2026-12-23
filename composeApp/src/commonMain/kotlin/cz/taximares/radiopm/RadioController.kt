package cz.taximares.radiopm

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.StateFlow

enum class PlaybackMode {
    RADIO,
    AUDIOBOOK
}

enum class RadioGenre(val title: String, val chipLabel: String) {
    ALL("Všechny žánry", "Vše"),
    SPOKEN("Mluvené slovo", "🎙️ Mluvené slovo"),
    ROCK("Rock & Metal", "🎸 Rock"),
    COUNTRY("Country & Folk", "🤠 Country & Folk"),
    OLDIES("Oldies & Retro", "🕰️ Oldies & Retro"),
    POP("Pop & Hity", "🎵 Pop & Hity"),
    DANCE("Dance & Hip-Hop", "🎧 Dance & Hip-Hop"),
    JAZZ_CLASSICAL("Jazz & Klasika", "🎷 Jazz & Klasika")
}

private fun stripGenreAccents(input: String): String {
    val map = mapOf(
        'á' to 'a', 'ä' to 'a', 'č' to 'c', 'ď' to 'd', 'é' to 'e', 'ě' to 'e',
        'í' to 'i', 'ĺ' to 'l', 'ľ' to 'l', 'ň' to 'n', 'ó' to 'o', 'ô' to 'o',
        'ř' to 'r', 'ŕ' to 'r', 'š' to 's', 'ť' to 't', 'ú' to 'u', 'ů' to 'u',
        'ý' to 'y', 'ž' to 'z'
    )
    val sb = StringBuilder(input.length)
    for (ch in input.lowercase()) {
        sb.append(map[ch] ?: ch)
    }
    return sb.toString()
}

fun classifyStationGenre(name: String, rawTags: String = ""): RadioGenre {
    val n = stripGenreAccents(name)
    val t = stripGenreAccents(rawTags)
    val combined = "$n | $t"

    fun hasAny(vararg needles: String): Boolean = needles.any { combined.contains(it) }
    fun nameHasAny(vararg needles: String): Boolean = needles.any { n.contains(it) }

    if (nameHasAny(
            "humor", "povidk", "pohadk", "rozpravk", "litera", "pyramid", "comedy",
            "cro plus", "dvojka", "radiozurnal", "radio slovensko", "sro 1", "sro1",
            "proglas", "lumen", "maria", "slobodny vysielac", "radio 7", "radio7",
            "junior", "pigy", "mluven", "audioknih", "podcast", "zurn"
        )
    ) {
        return RadioGenre.SPOKEN
    }

    if (nameHasAny("country", "folk", "samson", "dechovk", "dychovk", "lidovk", "tramp")) {
        return RadioGenre.COUNTRY
    }

    if (nameHasAny("rock", "metal", "beat", "punk", "hey", "klubo", "hardcore")) {
        return RadioGenre.ROCK
    }

    if (nameHasAny("jazz", "classic", "klasik", "d-dur", "ddur", "vltava", "devin", "opera", "blues")) {
        return RadioGenre.JAZZ_CLASSICAL
    }

    if (nameHasAny("oldies", "retro", "cesky impuls", "blanik", "pohoda", "vlna", "melody", "signal", "slagr", "senzi", "jemne")) {
        return RadioGenre.OLDIES
    }

    if (nameHasAny("dance", "spin", "helax", "seejay", "hip hop", "hip-hop", "house", "techno", "club", "chill", "color")) {
        return RadioGenre.DANCE
    }

    if (hasAny(
            "spoken", "comedy", "humour", "literature", "audiobook", "drama",
            "fairy", "children", "kids", "stories", "speech", "public radio",
            "talk", "news", "christian", "religion", "catholic", "podcast"
        )
    ) {
        return RadioGenre.SPOKEN
    }

    if (hasAny("country", "folk", "bluegrass", "americana", "brass", "polka")) {
        return RadioGenre.COUNTRY
    }

    if (hasAny("rock", "metal", "punk", "alternative", "indie", "grunge", "hardcore")) {
        return RadioGenre.ROCK
    }

    if (hasAny("jazz", "classical", "symphony", "opera", "blues", "soul", "ambient", "instrumental")) {
        return RadioGenre.JAZZ_CLASSICAL
    }

    if (hasAny("oldies", "retro", "80s", "90s", "70s", "60s", "nostalgia", "schlager", "evergreen")) {
        return RadioGenre.OLDIES
    }

    if (hasAny("dance", "electronic", "house", "techno", "trance", "edm", "drum and bass", "dnb", "hip hop", "hip-hop", "hiphop", "rap", "rnb", "chillout", "lounge")) {
        return RadioGenre.DANCE
    }

    return RadioGenre.POP
}

fun stationMatchesGenre(station: RadioStation, filter: RadioGenre): Boolean {
    if (filter == RadioGenre.ALL) return true
    if (station.genre == filter) return true
    if (station.tags.isNotBlank()) {
        val t = stripGenreAccents(station.tags)
        return when (filter) {
            RadioGenre.SPOKEN -> listOf("spoken", "talk", "literature", "drama", "comedy", "humor", "children", "news").any { t.contains(it) }
            RadioGenre.ROCK -> listOf("rock", "metal", "punk", "beat").any { t.contains(it) }
            RadioGenre.COUNTRY -> listOf("country", "folk", "bluegrass").any { t.contains(it) }
            RadioGenre.OLDIES -> listOf("oldies", "retro", "80s", "90s", "70s").any { t.contains(it) }
            RadioGenre.DANCE -> listOf("dance", "electronic", "house", "hip hop", "hip-hop", "rap").any { t.contains(it) }
            RadioGenre.JAZZ_CLASSICAL -> listOf("jazz", "classic", "blues", "opera").any { t.contains(it) }
            RadioGenre.POP -> listOf("pop", "hits", "top 40").any { t.contains(it) }
            RadioGenre.ALL -> true
        }
    }
    return false
}

data class AudiobookHistoryEntry(
    val signature: String,
    val positionMs: Long,
    val durationMs: Long,
    val isPlayed: Boolean,
    val lastPlayedAtMs: Long
)

data class AudiobookItem(
    val id: String,
    val title: String,
    val groupTitle: String = "",
    val sourceUri: String,
    val zipEntryPath: String = "",
    val extension: String = "mp3",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlayed: Boolean = false,
    val coverKey: String = "",
    val lastPlayedAtMs: Long = 0L
)

data class AudiobookGroup(
    val key: String,
    val title: String,
    val chapters: List<AudiobookItem>,
    val coverKey: String,
    val representativeItem: AudiobookItem,
    val playedChaptersCount: Int,
    val isAllPlayed: Boolean,
    val hasProgress: Boolean,
    val resumeChapter: AudiobookItem,
    val lastPlayedAtMs: Long = 0L
)

private fun normalizeHistoryToken(raw: String): String {
    return stripGenreAccents(raw)
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
}

fun AudiobookItem.historySignature(): String {
    val grp = normalizeHistoryToken(groupTitle.ifBlank { "_single_" })
    val ch = normalizeHistoryToken(title.ifBlank { zipEntryPath.substringAfterLast('/').substringBeforeLast('.') })
    val ext = extension.trim().lowercase().ifEmpty { "mp3" }
    return "$grp::$ch::$ext"
}

fun AudiobookItem.effectiveBookKey(): String {
    val g = groupTitle.trim()
    return if (g.isNotEmpty()) "book_${g.lowercase()}" else "single_$id"
}

fun AudiobookItem.effectiveBookTitle(): String {
    val g = groupTitle.trim()
    return if (g.isNotEmpty()) g else title.trim().ifEmpty { "Audiokniha" }
}

fun AudiobookItem.effectiveCoverKey(): String {
    return coverKey.ifBlank { effectiveBookKey() }
}

const val SMART_REWIND_ON_RESUME_MS: Long = 2000L
const val MAX_STATION_ICON_CACHE_ENTRIES: Int = 250

fun isChapterEffectivelyFinished(positionMs: Long, durationMs: Long): Boolean {
    if (durationMs <= 0L || positionMs <= 0L) return false
    val remainingMs = durationMs - positionMs
    return (durationMs >= 60_000L && remainingMs <= 15_000L) ||
        (positionMs.toDouble() / durationMs.toDouble() >= 0.97)
}

fun computeSmartResumePositionMs(savedPositionMs: Long, durationMs: Long): Long {
    if (savedPositionMs <= 0L) return 0L
    if (durationMs > 0L && isChapterEffectivelyFinished(savedPositionMs, durationMs)) return 0L
    return if (savedPositionMs > 4_000L) {
        (savedPositionMs - SMART_REWIND_ON_RESUME_MS).coerceAtLeast(0L)
    } else {
        savedPositionMs
    }
}

fun groupAudiobooksIntoBooks(
    items: List<AudiobookItem>,
    currentAudiobookId: String? = null
): List<AudiobookGroup> {
    if (items.isEmpty()) return emptyList()
    val buckets = LinkedHashMap<String, MutableList<AudiobookItem>>()
    for (item in items) {
        buckets.getOrPut(item.effectiveBookKey()) { mutableListOf() }.add(item)
    }
    val groups = mutableListOf<AudiobookGroup>()
    for ((key, rawChapters) in buckets) {
        val chapters = if (rawChapters.size > 1) {
            rawChapters.sortedWith { a, b ->
                val pCmp = naturalCompareStrings(a.zipEntryPath, b.zipEntryPath)
                if (a.zipEntryPath.isNotEmpty() && b.zipEntryPath.isNotEmpty() && pCmp != 0) pCmp
                else naturalCompareStrings(a.title, b.title)
            }
        } else rawChapters

        val first = chapters.first()
        val playedCount = chapters.count { it.isPlayed }
        val allPlayed = playedCount == chapters.size
        val groupLastPlayedAt = chapters.maxOfOrNull { it.lastPlayedAtMs } ?: 0L

        val resume: AudiobookItem = if (allPlayed) {
            first
        } else {
            val activeUnplayed = currentAudiobookId?.let { cid ->
                chapters.find { it.id == cid && !it.isPlayed }
            }
            val latestTouchedUnplayed = chapters
                .filter { !it.isPlayed && (it.lastPlayedAtMs > 0L || it.positionMs > 0L) }
                .maxWithOrNull(
                    compareBy<AudiobookItem> { it.lastPlayedAtMs }
                        .thenBy { if (it.positionMs > 0L) 1 else 0 }
                )
            val afterLastPlayed: AudiobookItem? = run {
                val mostRecentPlayed = chapters
                    .withIndex()
                    .filter { it.value.isPlayed }
                    .maxWithOrNull(
                        compareBy<IndexedValue<AudiobookItem>> { it.value.lastPlayedAtMs }
                            .thenBy { it.index }
                    )
                if (mostRecentPlayed != null) {
                    chapters.drop(mostRecentPlayed.index + 1).firstOrNull { !it.isPlayed }
                } else {
                    null
                }
            }
            val firstUnplayed = chapters.firstOrNull { !it.isPlayed }
            activeUnplayed ?: latestTouchedUnplayed ?: afterLastPlayed ?: firstUnplayed ?: first
        }

        val anyProgress = playedCount > 0 || chapters.any { it.positionMs > 0L }
        val covKey = chapters.firstOrNull { it.coverKey.isNotBlank() }?.coverKey ?: first.effectiveCoverKey()

        groups.add(
            AudiobookGroup(
                key = key,
                title = first.effectiveBookTitle(),
                chapters = chapters,
                coverKey = covKey,
                representativeItem = first,
                playedChaptersCount = playedCount,
                isAllPlayed = allPlayed,
                hasProgress = anyProgress,
                resumeChapter = resume,
                lastPlayedAtMs = groupLastPlayedAt
            )
        )
    }

    return groups.sortedWith { a, b ->
        val aInProgress = !a.isAllPlayed && (a.hasProgress || a.lastPlayedAtMs > 0L)
        val bInProgress = !b.isAllPlayed && (b.hasProgress || b.lastPlayedAtMs > 0L)
        when {
            aInProgress && !bInProgress -> -1
            !aInProgress && bInProgress -> 1
            aInProgress && bInProgress -> {
                val timeCmp = b.lastPlayedAtMs.compareTo(a.lastPlayedAtMs)
                if (timeCmp != 0) timeCmp else naturalCompareStrings(a.title, b.title)
            }
            !a.isAllPlayed && b.isAllPlayed -> -1
            a.isAllPlayed && !b.isAllPlayed -> 1
            else -> naturalCompareStrings(a.title, b.title)
        }
    }
}

fun findBestResumeAudiobook(
    items: List<AudiobookItem>,
    current: AudiobookItem?
): AudiobookItem? {
    if (items.isEmpty()) return null
    if (current != null) {
        val liveCurrent = items.find { it.id == current.id }
        if (liveCurrent != null && !liveCurrent.isPlayed) {
            return liveCurrent
        }
    }
    val grouped = groupAudiobooksIntoBooks(items, current?.id)
    val bestActiveGroup = grouped.firstOrNull { !it.isAllPlayed && (it.hasProgress || it.lastPlayedAtMs > 0L) }
        ?: grouped.firstOrNull { !it.isAllPlayed }
        ?: grouped.firstOrNull()
    return bestActiveGroup?.resumeChapter ?: items.firstOrNull()
}

val SUPPORTED_AUDIO_EXTENSIONS: Set<String> = setOf(
    "mp3", "m4b", "m4a", "aac", "mp4", "ogg", "oga",
    "opus", "flac", "wav", "amr", "3gp", "webm", "mkv"
)

private val SUPPORTED_IMAGE_EXTENSIONS: Set<String> = setOf(
    "jpg", "jpeg", "png", "webp"
)

fun isSupportedAudioFileName(name: String): Boolean {
    val ext = name.substringAfterLast('.', "").lowercase().trim()
    return ext in SUPPORTED_AUDIO_EXTENSIONS
}

fun isSupportedImageFileName(name: String): Boolean {
    val ext = name.substringAfterLast('.', "").lowercase().trim()
    return ext in SUPPORTED_IMAGE_EXTENSIONS
}

fun formatAudioDuration(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L)) / 1000L
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    val mm = minutes.toString().padStart(2, '0')
    val ss = seconds.toString().padStart(2, '0')
    return if (hours > 0L) "$hours:$mm:$ss" else "$mm:$ss"
}

fun naturalCompareStrings(a: String, b: String): Int {
    val s1 = a.lowercase()
    val s2 = b.lowercase()
    var i1 = 0
    var i2 = 0
    while (i1 < s1.length && i2 < s2.length) {
        val c1 = s1[i1]
        val c2 = s2[i2]
        if (c1.isDigit() && c2.isDigit()) {
            var start1 = i1
            while (start1 < s1.length && s1[start1] == '0') start1++
            var end1 = start1
            while (end1 < s1.length && s1[end1].isDigit()) end1++
            var start2 = i2
            while (start2 < s2.length && s2[start2] == '0') start2++
            var end2 = start2
            while (end2 < s2.length && s2[end2].isDigit()) end2++
            val lenDiff = (end1 - start1) - (end2 - start2)
            if (lenDiff != 0) return lenDiff
            var k1 = start1
            var k2 = start2
            while (k1 < end1 && k2 < end2) {
                if (s1[k1] != s2[k2]) return s1[k1].compareTo(s2[k2])
                k1++
                k2++
            }
            val zeroDiff = (start1 - i1) - (start2 - i2)
            if (zeroDiff != 0 && end1 == s1.length && end2 == s2.length) return zeroDiff
            i1 = end1
            i2 = end2
        } else {
            if (c1 != c2) return c1.compareTo(c2)
            i1++
            i2++
        }
    }
    return s1.length.compareTo(s2.length)
}

data class StreamVariant(
    val label: String,
    val url: String,
    val bitrate: Int = 128
)

data class RadioStation(
    val id: String,
    val name: String,
    val streamUrl: String,
    val backupUrl: String = "",
    val faviconUrl: String = "",
    val qualityLabel: String = "128 kbps",
    val variants: List<StreamVariant> = listOf(StreamVariant(qualityLabel, streamUrl)),
    val countryCode: String = "CZ",
    val genre: RadioGenre = classifyStationGenre(name, ""),
    val tags: String = ""
)

val defaultCzechStations: List<RadioStation> = listOf(
    RadioStation(
        id = "radiob_roudnice",
        name = "Rádio B",
        streamUrl = "https://stream.radiojar.com/9nayamd31tzuv",
        backupUrl = "http://stream.radiojar.com/9nayamd31tzuv",
        faviconUrl = "https://www.radiob.cz/assets/favicon/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.POP
    ),
    RadioStation(
        id = "humor",
        name = "Rádio Humor",
        streamUrl = "https://ice4.abradio.cz/humor128.mp3",
        backupUrl = "http://mp3stream4.abradio.cz/humor128.mp3",
        faviconUrl = "https://www.abradio.cz/static/images/logo/humor.png",
        qualityLabel = "128 kbps",
        variants = listOf(
            StreamVariant("64 kbps", "https://ice4.abradio.cz/humor64.mp3", 64),
            StreamVariant("128 kbps", "https://ice4.abradio.cz/humor128.mp3", 128)
        ),
        countryCode = "CZ",
        genre = RadioGenre.SPOKEN,
        tags = "spoken,comedy,humor"
    ),
    RadioStation(
        id = "povidka",
        name = "Rádio Povídka",
        streamUrl = "https://ice3.abradio.cz/povidka128.mp3",
        backupUrl = "http://mp3stream3.abradio.cz/povidka128.mp3",
        faviconUrl = "https://www.abradio.cz/static/images/logo/povidka.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.SPOKEN,
        tags = "spoken,literature,drama"
    ),
    RadioStation(
        id = "pohadka",
        name = "Rádio Pohádka",
        streamUrl = "https://ice3.abradio.cz/pohadka128.mp3",
        backupUrl = "http://mp3stream3.abradio.cz/pohadka128.mp3",
        faviconUrl = "https://www.abradio.cz/static/images/logo/pohadka.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.SPOKEN,
        tags = "spoken,children,fairy"
    ),
    RadioStation(
        id = "sro_litera",
        name = "SRo8 Rádio Litera",
        streamUrl = "https://icecast.stv.livebox.sk/litera_128.mp3",
        backupUrl = "http://live.slovakradio.sk:8000/Litera_128.mp3",
        faviconUrl = "https://www.rtvs.sk/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        variants = listOf(
            StreamVariant("128 kbps MP3", "https://icecast.stv.livebox.sk/litera_128.mp3", 128),
            StreamVariant("256 kbps MP3", "http://live.slovakradio.sk:8000/Litera_256.mp3", 256)
        ),
        countryCode = "SK",
        genre = RadioGenre.SPOKEN,
        tags = "spoken,literature,drama,audiobook"
    ),
    RadioStation(
        id = "sro_pyramida",
        name = "SRo7 Rádio Pyramída",
        streamUrl = "https://icecast.stv.livebox.sk/pyramida_128.mp3",
        backupUrl = "http://live.slovakradio.sk:8000/Pyramida_128.mp3",
        faviconUrl = "https://www.rtvs.sk/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        variants = listOf(
            StreamVariant("128 kbps MP3", "https://icecast.stv.livebox.sk/pyramida_128.mp3", 128),
            StreamVariant("256 kbps MP3", "http://live.slovakradio.sk:8000/Pyramida_256.mp3", 256)
        ),
        countryCode = "SK",
        genre = RadioGenre.SPOKEN,
        tags = "spoken,comedy,humor,drama,oldies"
    ),
    RadioStation(
        id = "sro_junior",
        name = "SRo9 Rádio Junior SK",
        streamUrl = "https://icecast.stv.livebox.sk/junior_128.mp3",
        backupUrl = "http://live.slovakradio.sk:8000/Junior_128.mp3",
        faviconUrl = "https://www.rtvs.sk/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "SK",
        genre = RadioGenre.SPOKEN,
        tags = "spoken,children,fairy"
    ),
    RadioStation(
        id = "plus",
        name = "ČRo Plus",
        streamUrl = "https://rozhlas.stream/plus_mp3_128.mp3",
        backupUrl = "https://rozhlas.stream/plus_high.aac",
        faviconUrl = "https://portal.rozhlas.cz/sites/default/files/favicon_plus.png",
        qualityLabel = "128 kbps",
        variants = listOf(
            StreamVariant("64 kbps AAC", "https://rozhlas.stream/plus_low.aac", 64),
            StreamVariant("128 kbps MP3", "https://rozhlas.stream/plus_mp3_128.mp3", 128)
        ),
        countryCode = "CZ",
        genre = RadioGenre.SPOKEN,
        tags = "spoken,talk,news"
    ),
    RadioStation(
        id = "dvojka",
        name = "ČRo Dvojka",
        streamUrl = "https://rozhlas.stream/dvojka_mp3_128.mp3",
        backupUrl = "https://rozhlas.stream/dvojka_high.aac",
        faviconUrl = "https://portal.rozhlas.cz/sites/default/files/favicon_dvojka.png",
        qualityLabel = "128 kbps",
        variants = listOf(
            StreamVariant("64 kbps AAC", "https://rozhlas.stream/dvojka_low.aac", 64),
            StreamVariant("128 kbps MP3", "https://rozhlas.stream/dvojka_mp3_128.mp3", 128),
            StreamVariant("256 kbps MP3", "https://rozhlas.stream/dvojka_mp3_256.mp3", 256)
        ),
        countryCode = "CZ",
        genre = RadioGenre.SPOKEN,
        tags = "spoken,talk,literature,drama"
    ),
    RadioStation(
        id = "radiozurnal",
        name = "ČRo Radiožurnál",
        streamUrl = "https://rozhlas.stream/radiozurnal_high.aac",
        backupUrl = "https://rozhlas.stream/radiozurnal_mp3_128.mp3",
        faviconUrl = "https://portal.rozhlas.cz/sites/default/files/favicon_radiozurnal.png",
        qualityLabel = "128 kbps",
        variants = listOf(
            StreamVariant("64 kbps AAC", "https://rozhlas.stream/radiozurnal_low.aac", 64),
            StreamVariant("128 kbps MP3", "https://rozhlas.stream/radiozurnal_mp3_128.mp3", 128),
            StreamVariant("256 kbps MP3", "https://rozhlas.stream/radiozurnal_mp3_256.mp3", 256)
        ),
        countryCode = "CZ",
        genre = RadioGenre.SPOKEN,
        tags = "news,talk,spoken,pop"
    ),
    RadioStation(
        id = "cro_pohoda",
        name = "ČRo Pohoda",
        streamUrl = "https://rozhlas.stream/pohoda_mp3_128.mp3",
        backupUrl = "https://rozhlas.stream/pohoda_low.aac",
        faviconUrl = "https://portal.rozhlas.cz/sites/default/files/favicon_dvojka.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.OLDIES,
        tags = "oldies,retro,spoken,humor"
    ),
    RadioStation(
        id = "pigy_pohadky",
        name = "Pigy Rádio Pohádky",
        streamUrl = "https://ice.actve.net/web-pg-pohadky",
        backupUrl = "http://ice.actve.net/web-pg-pohadky",
        faviconUrl = "https://www.pigy.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.SPOKEN,
        tags = "spoken,children,fairy"
    ),
    RadioStation(
        id = "cro_junior",
        name = "ČRo Rádio Junior",
        streamUrl = "https://rozhlas.stream/radiojunior_mp3_128.mp3",
        backupUrl = "https://rozhlas.stream/radiojunior_low.aac",
        faviconUrl = "https://portal.rozhlas.cz/sites/default/files/favicon_dvojka.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.SPOKEN,
        tags = "spoken,children"
    ),
    RadioStation(
        id = "proglas",
        name = "Rádio Proglas",
        streamUrl = "https://icecast2.play.cz/proglas128.mp3",
        backupUrl = "http://icecast1.play.cz/proglas128.mp3",
        faviconUrl = "https://www.proglas.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.SPOKEN,
        tags = "spoken,talk,folk"
    ),
    RadioStation(
        id = "cro_vltava",
        name = "ČRo Vltava",
        streamUrl = "https://rozhlas.stream/vltava_mp3_128.mp3",
        backupUrl = "https://rozhlas.stream/vltava_high.aac",
        faviconUrl = "https://portal.rozhlas.cz/sites/default/files/favicon_plus.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.JAZZ_CLASSICAL,
        tags = "classic,jazz,spoken,literature,drama"
    ),
    RadioStation(
        id = "sro_devin",
        name = "SRo3 Rádio Devín",
        streamUrl = "https://icecast.stv.livebox.sk/devin_128.mp3",
        backupUrl = "http://live.slovakradio.sk:8000/Devin_128.mp3",
        faviconUrl = "https://www.rtvs.sk/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "SK",
        genre = RadioGenre.JAZZ_CLASSICAL,
        tags = "classic,jazz,spoken,literature,drama"
    ),
    RadioStation(
        id = "sro_slovensko",
        name = "SRo1 Rádio Slovensko",
        streamUrl = "https://icecast.stv.livebox.sk/slovensko_128.mp3",
        backupUrl = "http://live.slovakradio.sk:8000/Slovensko_128.mp3",
        faviconUrl = "https://www.rtvs.sk/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "SK",
        genre = RadioGenre.SPOKEN,
        tags = "news,talk,spoken,pop"
    ),
    RadioStation(
        id = "impuls",
        name = "Rádio Impuls",
        streamUrl = "https://icecast1.play.cz/impuls128.mp3",
        backupUrl = "http://icecast5.play.cz/impuls128.mp3",
        faviconUrl = "https://www.impuls.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        variants = listOf(
            StreamVariant("64 kbps", "https://icecast1.play.cz/impuls64.mp3", 64),
            StreamVariant("128 kbps", "https://icecast1.play.cz/impuls128.mp3", 128)
        ),
        countryCode = "CZ",
        genre = RadioGenre.POP
    ),
    RadioStation(
        id = "cesky_impuls",
        name = "Český Impuls",
        streamUrl = "https://icecast6.play.cz/cesky-impuls.mp3",
        backupUrl = "http://icecast1.play.cz/cesky-impuls.mp3",
        faviconUrl = "https://www.impuls.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.OLDIES
    ),
    RadioStation(
        id = "evropa2",
        name = "Evropa 2",
        streamUrl = "https://ice.actve.net/fm-evropa2-128",
        backupUrl = "http://ice.actve.net/fm-evropa2-128",
        faviconUrl = "https://www.evropa2.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.POP
    ),
    RadioStation(
        id = "frekvence1",
        name = "Frekvence 1",
        streamUrl = "https://ice.actve.net/fm-frekvence1-128",
        backupUrl = "http://ice.actve.net/fm-frekvence1-128",
        faviconUrl = "https://www.frekvence1.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.POP
    ),
    RadioStation(
        id = "blanik",
        name = "Rádio Blaník",
        streamUrl = "https://ice.abradio.cz/blanikfm128.mp3",
        backupUrl = "http://ice.abradio.cz/blanikfm128.mp3",
        faviconUrl = "https://radioblanik.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        variants = listOf(
            StreamVariant("64 kbps", "https://ice.abradio.cz/blanikfm64.mp3", 64),
            StreamVariant("128 kbps", "https://ice.abradio.cz/blanikfm128.mp3", 128)
        ),
        countryCode = "CZ",
        genre = RadioGenre.OLDIES
    ),
    RadioStation(
        id = "beat",
        name = "Radio Beat",
        streamUrl = "https://icecast2.play.cz/radiobeat128.mp3",
        backupUrl = "http://icecast5.play.cz/radiobeat128.mp3",
        faviconUrl = "https://www.radiobeat.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.ROCK
    ),
    RadioStation(
        id = "rockzone",
        name = "RockZone 105,9",
        streamUrl = "https://icecast5.play.cz/rockzone128.mp3",
        backupUrl = "http://icecast1.play.cz/rockzone128.mp3",
        faviconUrl = "https://www.rockzone.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.ROCK
    ),
    RadioStation(
        id = "country",
        name = "Country Radio",
        streamUrl = "https://icecast4.play.cz/country128.mp3",
        backupUrl = "http://icecast2.play.cz/country128.mp3",
        faviconUrl = "https://www.countryradio.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.COUNTRY
    ),
    RadioStation(
        id = "kiss",
        name = "Rádio Kiss",
        streamUrl = "https://icecast4.play.cz/kiss128.mp3",
        backupUrl = "http://icecast1.play.cz/kiss128.mp3",
        faviconUrl = "https://www.kiss.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.POP
    ),
    RadioStation(
        id = "signal",
        name = "Signál Rádio",
        streamUrl = "https://icecast1.play.cz/signal128.mp3",
        backupUrl = "http://icecast6.play.cz/signal128.mp3",
        faviconUrl = "https://www.signalradio.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.OLDIES
    ),
    RadioStation(
        id = "bonton",
        name = "Rádio Bonton",
        streamUrl = "https://ice.actve.net/fm-bonton-128",
        backupUrl = "http://ice.actve.net/fm-bonton-128",
        faviconUrl = "https://www.radiobonton.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.POP
    ),
    RadioStation(
        id = "fajn",
        name = "Fajn Radio",
        streamUrl = "https://ice.abradio.cz/fajn128.mp3",
        backupUrl = "http://ice.abradio.cz/fajn128.mp3",
        faviconUrl = "https://fajnradio.cz/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "CZ",
        genre = RadioGenre.POP
    ),
    RadioStation(
        id = "sk_expres",
        name = "Rádio Expres",
        streamUrl = "https://stream.bauermedia.sk/expres-hi.mp3",
        backupUrl = "http://stream.expres.sk:8000/128.mp3",
        faviconUrl = "https://www.expres.sk/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "SK",
        genre = RadioGenre.POP
    ),
    RadioStation(
        id = "sk_vlna",
        name = "Rádio Vlna",
        streamUrl = "https://stream.bauermedia.sk/vlna-hi.mp3",
        backupUrl = "http://stream.radiovlna.sk/vlna-hi.mp3",
        faviconUrl = "https://www.radiovlna.sk/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "SK",
        genre = RadioGenre.OLDIES
    ),
    RadioStation(
        id = "sk_fun",
        name = "Fun Rádio",
        streamUrl = "https://stream.funradio.sk:8000/fun128.mp3",
        backupUrl = "http://stream.funradio.sk:8000/fun128.mp3",
        faviconUrl = "https://www.funradio.sk/apple-touch-icon.png",
        qualityLabel = "128 kbps",
        countryCode = "SK",
        genre = RadioGenre.POP
    )
)

expect fun decodeByteArrayToImageBitmap(bytes: ByteArray): ImageBitmap?

expect object RadioController {
    val isPlaying: StateFlow<Boolean>
    val statusMessage: StateFlow<String>
    val rdsText: StateFlow<String>
    val currentStation: StateFlow<RadioStation>
    val presets: StateFlow<List<RadioStation?>>
    val allStations: StateFlow<List<RadioStation>>
    val stationIcons: StateFlow<kotlin.collections.Map<String, ByteArray>>
    val isUpdatingStations: StateFlow<Boolean>
    val sleepTimerRemainingMinutes: StateFlow<Int>
    val isPreAlarmSupported: Boolean
    val isPreAlarmEnabled: StateFlow<Boolean>
    val preAlarmLabel: StateFlow<String>
    val volumePercent: StateFlow<Int>
    val isWatchStationListOpen: StateFlow<Boolean>
    val watchListScrollEvent: StateFlow<Pair<Long, Float>>

    val playbackMode: StateFlow<PlaybackMode>
    val audiobooks: StateFlow<List<AudiobookItem>>
    val currentAudiobook: StateFlow<AudiobookItem?>
    val audiobookCovers: StateFlow<kotlin.collections.Map<String, ByteArray>>
    val audiobookPositionMs: StateFlow<Long>
    val audiobookDurationMs: StateFlow<Long>
    val isImportingAudiobooks: StateFlow<Boolean>

    fun togglePlayback()
    fun playNextStation()
    fun playPreviousStation()
    fun adjustVolume(direction: Int)
    fun setWatchStationListOpen(open: Boolean)
    fun onRotaryScroll(delta: Float)

    fun switchToRadioMode(autoPlayIfWasPlaying: Boolean)
    fun switchToAudiobookMode(autoPlayIfWasPlaying: Boolean)

    fun selectAndPlayStation(station: RadioStation)
    fun selectStationVariant(station: RadioStation, variant: StreamVariant)
    fun saveCurrentToPreset(index: Int)
    fun saveStationToPreset(index: Int, station: RadioStation?)
    fun refreshOnlineStations()
    fun requestStationIcon(url: String)
    fun cycleSleepTimer()
    fun toggleOneShotPreAlarm()

    fun pickAudiobookFiles()
    fun pickAudiobookFolder()
    fun selectAndPlayAudiobook(item: AudiobookItem)
    fun restartAudiobookGroup(groupKey: String)
    fun markPreviousChaptersPlayed(upToItemId: String)
    fun requestAudiobookCover(item: AudiobookItem)
    fun seekAudiobookTo(positionMs: Long)
    fun seekAudiobookRelative(deltaMs: Long)
    fun toggleAudiobookPlayed(itemId: String)
    fun toggleAudiobookGroupPlayed(groupKey: String)
    fun removeAudiobook(itemId: String)
    fun removeAudiobookGroup(groupKey: String)
    fun removePlayedAudiobooks()
}
