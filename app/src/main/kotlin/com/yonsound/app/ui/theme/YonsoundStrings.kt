package com.yonsound.app.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

internal enum class AppLanguage(val storageKey: String) {
    SYSTEM("system"),
    INDONESIAN("id"),
    ENGLISH("en");

    companion object {
        fun fromStorageKey(key: String?): AppLanguage = when (key?.lowercase(Locale.ROOT)) {
            "id", "in", "indonesian" -> INDONESIAN
            "en", "english" -> ENGLISH
            else -> SYSTEM
        }
    }
}

internal fun resolveIsIndonesian(
    language: AppLanguage,
    locale: Locale = Locale.getDefault()
): Boolean = when (language) {
    AppLanguage.INDONESIAN -> true
    AppLanguage.ENGLISH -> false
    AppLanguage.SYSTEM -> {
        val lang = locale.language.lowercase(Locale.ROOT)
        lang == "id" || lang == "in"
    }
}

internal data class YonsoundStrings(
    val isIndonesian: Boolean,
    // Navigation
    val home: String,
    val library: String,
    val search: String,
    val settings: String,
    // Core Library / Shortcuts
    val liked: String,
    val recap: String,
    val recent: String,
    val playlists: String,
    val artists: String,
    val albums: String,
    val songs: String,
    val local: String,
    val streaming: String,
    // Actions
    val play: String,
    val pause: String,
    val shuffle: String,
    val playAll: String,
    val playNext: String,
    val addToQueue: String,
    val addToPlaylist: String,
    val startRadio: String,
    val share: String,
    val copy: String,
    val edit: String,
    val rename: String,
    val delete: String,
    val remove: String,
    val cancel: String,
    val save: String,
    val done: String,
    val close: String,
    val retry: String,
    val refresh: String,
    val sync: String,
    val syncing: String,
    val create: String,
    val importAction: String,
    val exportAction: String,
    val back: String,
    val more: String,
    // Pin & Sort & Reorder
    val pin: String,
    val unpin: String,
    val pinned: String,
    val sort: String,
    val sortRecent: String,
    val sortTitle: String,
    val sortArtist: String,
    val sortDuration: String,
    val reorder: String,
    // Home
    val quickPlay: String,
    val mixForYou: String,
    val newReleases: String,
    val pinnedPlaylists: String,
    val featuredAlbums: String,
    val openMix: String,
    // Search & Global Charts
    val searchHint: String,
    val recentSearches: String,
    val clear: String,
    val topResult: String,
    val globalCharts: String,
    val trending: String,
    val forYou: String,
    val moodsAndGenres: String,
    val noResults: String,
    // Player & Queue
    val queue: String,
    val lyrics: String,
    val autoplay: String,
    val autoplayOn: String,
    val autoplayOff: String,
    val sleepTimer: String,
    val endOfTrack: String,
    val off: String,
    val on: String,
    val nowPlaying: String,
    val upNext: String,
    val emptyQueue: String,
    // Lyrics Romanization & Translation
    val romanize: String,
    val translate: String,
    val translating: String,
    val originalLyrics: String,
    val noLyrics: String,
    val shareLyrics: String,
    // Audio Controls & Output
    val audioControls: String,
    val audioOutput: String,
    val equalizer: String,
    val volumeNormalization: String,
    val audioQuality: String,
    val streamingQuality: String,
    val localFile: String,
    val qualityHigh: String,
    val qualityMedium: String,
    val qualityLow: String,
    val qualityBest: String,
    val deviceSpeaker: String,
    val autoOutput: String,
    val activeDevice: String,
    // Track Info
    val trackInfo: String,
    val titleLabel: String,
    val artistLabel: String,
    val albumLabel: String,
    val durationLabel: String,
    val sourceLabel: String,
    val formatLabel: String,
    val bitrateLabel: String,
    val sampleRateLabel: String,
    // Settings & Language
    val language: String,
    val followSystem: String,
    val indonesian: String,
    val english: String,
    val appearance: String,
    val audioSection: String,
    val account: String,
    val localMusic: String,
    val playbackSpeed: String,
    val crossfade: String,
    val skipSilence: String,
    val alwaysOnDisplay: String,
    val signIn: String,
    val signOut: String,
    val connected: String,
    val notConnected: String,
    // Radio Editorial
    val radioMorning: String,
    val radioMidday: String,
    val radioSunset: String,
    val radioEvening: String,
    val radioLateNight: String,
    val radioMoodChill: String,
    val radioMoodUpbeat: String,
    val radioMoodTaste: String,
    val radioMoodDiscovery: String
) {
    fun t(id: String, en: String): String = if (isIndonesian) id else en

    fun songCount(n: Int): String = if (isIndonesian) {
        "$n lagu"
    } else if (n == 1) {
        "1 song"
    } else {
        "$n songs"
    }

    fun artistCount(n: Int): String = if (isIndonesian) {
        "$n artis"
    } else if (n == 1) {
        "1 artist"
    } else {
        "$n artists"
    }

    fun albumCount(n: Int): String = if (isIndonesian) {
        "$n album"
    } else if (n == 1) {
        "1 album"
    } else {
        "$n albums"
    }

    fun playlistCount(n: Int): String = if (isIndonesian) {
        "$n playlist"
    } else if (n == 1) {
        "1 playlist"
    } else {
        "$n playlists"
    }

    fun radioForTrack(trackTitle: String): String {
        val clean = trackTitle.trim()
        if (clean.isEmpty()) return radioMoodTaste
        return if (clean.endsWith("Radio", ignoreCase = true)) {
            clean
        } else if (isIndonesian) {
            "Radio $clean"
        } else {
            "$clean's Radio"
        }
    }

    fun radioForArtist(artistName: String): String {
        val clean = artistName.trim()
        if (clean.isEmpty()) return radioMoodTaste
        return if (clean.endsWith("Radio", ignoreCase = true)) {
            clean
        } else if (isIndonesian) {
            "Radio $clean"
        } else {
            "$clean Radio"
        }
    }

    fun radioForCollection(collectionName: String): String {
        val clean = collectionName.trim()
        if (clean.isEmpty()) return radioMoodTaste
        return if (clean.endsWith("Radio", ignoreCase = true)) clean else "$clean Radio"
    }

    fun radioForHour(hourOfDay: Int): String = when (hourOfDay) {
        in 5..10 -> radioMorning
        in 11..14 -> radioMidday
        in 15..18 -> radioSunset
        in 19..22 -> radioEvening
        else -> radioLateNight
    }
}

private val IndonesianYonsoundStrings = YonsoundStrings(
    isIndonesian = true,
    // Navigation
    home = "Beranda",
    library = "Pustaka",
    search = "Cari",
    settings = "Pengaturan",
    // Core Library / Shortcuts
    liked = "Suka",
    recap = "Rekap",
    recent = "Riwayat",
    playlists = "Playlist",
    artists = "Artis",
    albums = "Album",
    songs = "Lagu",
    local = "Lokal",
    streaming = "Streaming",
    // Actions
    play = "Putar",
    pause = "Jeda",
    shuffle = "Acak",
    playAll = "Putar semua",
    playNext = "Putar berikut",
    addToQueue = "Tambah antrean",
    addToPlaylist = "Tambah ke playlist",
    startRadio = "Radio",
    share = "Bagikan",
    copy = "Salin",
    edit = "Ubah",
    rename = "Ganti nama",
    delete = "Hapus",
    remove = "Hapus",
    cancel = "Batal",
    save = "Simpan",
    done = "Selesai",
    close = "Tutup",
    retry = "Coba lagi",
    refresh = "Muat ulang",
    sync = "Sinkron",
    syncing = "Menyinkronkan…",
    create = "Buat",
    importAction = "Impor",
    exportAction = "Ekspor",
    back = "Kembali",
    more = "Lainnya",
    // Pin & Sort & Reorder
    pin = "Sematkan",
    unpin = "Lepas pin",
    pinned = "Disematkan",
    sort = "Urutkan",
    sortRecent = "Terbaru",
    sortTitle = "A–Z",
    sortArtist = "Artis",
    sortDuration = "Durasi",
    reorder = "Atur urutan",
    // Home
    quickPlay = "Putar Cepat",
    mixForYou = "Mix Untukmu",
    newReleases = "Rilis Baru",
    pinnedPlaylists = "Disematkan",
    featuredAlbums = "Album Pilihan",
    openMix = "Buka Mix",
    // Search & Global Charts
    searchHint = "Cari lagu, artis, album…",
    recentSearches = "Pencarian terakhir",
    clear = "Hapus",
    topResult = "Hasil utama",
    globalCharts = "Chart Dunia",
    trending = "Sedang naik",
    forYou = "Untukmu",
    moodsAndGenres = "Suasana & Genre",
    noResults = "Tidak ditemukan",
    // Player & Queue
    queue = "Antrean",
    lyrics = "Lirik",
    autoplay = "Autoplay",
    autoplayOn = "Autoplay aktif",
    autoplayOff = "Autoplay mati",
    sleepTimer = "Timer Tidur",
    endOfTrack = "Akhir lagu",
    off = "Mati",
    on = "Aktif",
    nowPlaying = "Sedang diputar",
    upNext = "Berikutnya",
    emptyQueue = "Antrean kosong",
    // Lyrics Romanization & Translation
    romanize = "Romanisasi",
    translate = "Terjemahkan",
    translating = "Menerjemahkan…",
    originalLyrics = "Asli",
    noLyrics = "Lirik tidak tersedia",
    shareLyrics = "Bagikan lirik",
    // Audio Controls & Output
    audioControls = "Kontrol Audio",
    audioOutput = "Output Audio",
    equalizer = "Equalizer",
    volumeNormalization = "Normalisasi Volume",
    audioQuality = "Kualitas Audio",
    streamingQuality = "Kualitas Streaming",
    localFile = "File lokal",
    qualityHigh = "Tinggi",
    qualityMedium = "Sedang",
    qualityLow = "Hemat",
    qualityBest = "Terbaik",
    deviceSpeaker = "Speaker",
    autoOutput = "Otomatis",
    activeDevice = "Aktif",
    // Track Info
    trackInfo = "Info lagu",
    titleLabel = "Judul",
    artistLabel = "Artis",
    albumLabel = "Album",
    durationLabel = "Durasi",
    sourceLabel = "Sumber",
    formatLabel = "Format",
    bitrateLabel = "Bitrate",
    sampleRateLabel = "Sample rate",
    // Settings & Language
    language = "Bahasa",
    followSystem = "Ikuti sistem",
    indonesian = "Bahasa Indonesia",
    english = "English",
    appearance = "Tampilan",
    audioSection = "Audio",
    account = "Akun",
    localMusic = "Musik Lokal",
    playbackSpeed = "Kecepatan Putar",
    crossfade = "Transisi",
    skipSilence = "Lewati Hening",
    alwaysOnDisplay = "Layar Tetap Aktif",
    signIn = "Masuk",
    signOut = "Keluar",
    connected = "Terhubung",
    notConnected = "Belum terhubung",
    // Radio Editorial
    radioMorning = "Radio Pagi",
    radioMidday = "Radio Siang",
    radioSunset = "Radio Senja",
    radioEvening = "Radio Malam",
    radioLateNight = "Larut Malam",
    radioMoodChill = "Santai Radio",
    radioMoodUpbeat = "Energi Radio",
    radioMoodTaste = "Frekuensimu",
    radioMoodDiscovery = "Jelajah Radio"
)

private val EnglishYonsoundStrings = YonsoundStrings(
    isIndonesian = false,
    // Navigation
    home = "Home",
    library = "Library",
    search = "Search",
    settings = "Settings",
    // Core Library / Shortcuts
    liked = "Liked",
    recap = "Recap",
    recent = "Recent",
    playlists = "Playlists",
    artists = "Artists",
    albums = "Albums",
    songs = "Songs",
    local = "Local",
    streaming = "Streaming",
    // Actions
    play = "Play",
    pause = "Pause",
    shuffle = "Shuffle",
    playAll = "Play all",
    playNext = "Play next",
    addToQueue = "Add to queue",
    addToPlaylist = "Add to playlist",
    startRadio = "Radio",
    share = "Share",
    copy = "Copy",
    edit = "Edit",
    rename = "Rename",
    delete = "Delete",
    remove = "Remove",
    cancel = "Cancel",
    save = "Save",
    done = "Done",
    close = "Close",
    retry = "Retry",
    refresh = "Refresh",
    sync = "Sync",
    syncing = "Syncing…",
    create = "Create",
    importAction = "Import",
    exportAction = "Export",
    back = "Back",
    more = "More",
    // Pin & Sort & Reorder
    pin = "Pin",
    unpin = "Unpin",
    pinned = "Pinned",
    sort = "Sort",
    sortRecent = "Recent",
    sortTitle = "A–Z",
    sortArtist = "Artist",
    sortDuration = "Duration",
    reorder = "Reorder",
    // Home
    quickPlay = "Quick Play",
    mixForYou = "Your Mix",
    newReleases = "New Releases",
    pinnedPlaylists = "Pinned",
    featuredAlbums = "Featured Albums",
    openMix = "Open Mix",
    // Search & Global Charts
    searchHint = "Search songs, artists, albums…",
    recentSearches = "Recent searches",
    clear = "Clear",
    topResult = "Top result",
    globalCharts = "Global Charts",
    trending = "Trending",
    forYou = "For you",
    moodsAndGenres = "Moods & Genres",
    noResults = "No results",
    // Player & Queue
    queue = "Queue",
    lyrics = "Lyrics",
    autoplay = "Autoplay",
    autoplayOn = "Autoplay on",
    autoplayOff = "Autoplay off",
    sleepTimer = "Sleep Timer",
    endOfTrack = "End of track",
    off = "Off",
    on = "On",
    nowPlaying = "Now playing",
    upNext = "Up next",
    emptyQueue = "Queue is empty",
    // Lyrics Romanization & Translation
    romanize = "Romanize",
    translate = "Translate",
    translating = "Translating…",
    originalLyrics = "Original",
    noLyrics = "Lyrics unavailable",
    shareLyrics = "Share lyrics",
    // Audio Controls & Output
    audioControls = "Audio Controls",
    audioOutput = "Audio Output",
    equalizer = "Equalizer",
    volumeNormalization = "Volume Normalization",
    audioQuality = "Audio Quality",
    streamingQuality = "Streaming Quality",
    localFile = "Local file",
    qualityHigh = "High",
    qualityMedium = "Medium",
    qualityLow = "Low",
    qualityBest = "Best",
    deviceSpeaker = "Speaker",
    autoOutput = "Automatic",
    activeDevice = "Active",
    // Track Info
    trackInfo = "Song info",
    titleLabel = "Title",
    artistLabel = "Artist",
    albumLabel = "Album",
    durationLabel = "Duration",
    sourceLabel = "Source",
    formatLabel = "Format",
    bitrateLabel = "Bitrate",
    sampleRateLabel = "Sample rate",
    // Settings & Language
    language = "Language",
    followSystem = "Follow system",
    indonesian = "Bahasa Indonesia",
    english = "English",
    appearance = "Appearance",
    audioSection = "Audio",
    account = "Account",
    localMusic = "Local Music",
    playbackSpeed = "Playback Speed",
    crossfade = "Crossfade",
    skipSilence = "Skip Silence",
    alwaysOnDisplay = "Always-On Display",
    signIn = "Sign in",
    signOut = "Sign out",
    connected = "Connected",
    notConnected = "Not connected",
    // Radio Editorial
    radioMorning = "Morning Waves",
    radioMidday = "Midday Flow",
    radioSunset = "Sunset Drift",
    radioEvening = "Nights Radio",
    radioLateNight = "Midnight Drift",
    radioMoodChill = "Quiet Hours",
    radioMoodUpbeat = "Pulse Radio",
    radioMoodTaste = "Your Frequency",
    radioMoodDiscovery = "Fresh Finds Radio"
)

internal fun yonsoundStringsFor(isIndonesian: Boolean): YonsoundStrings =
    if (isIndonesian) IndonesianYonsoundStrings else EnglishYonsoundStrings

internal fun yonsoundStringsFor(
    language: AppLanguage,
    locale: Locale = Locale.getDefault()
): YonsoundStrings = yonsoundStringsFor(resolveIsIndonesian(language, locale))

internal val LocalYonsoundStrings = staticCompositionLocalOf {
    yonsoundStringsFor(AppLanguage.SYSTEM)
}
