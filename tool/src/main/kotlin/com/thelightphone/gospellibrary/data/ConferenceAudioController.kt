package com.thelightphone.gospellibrary.data

import com.thelightphone.gospellibrary.model.ConferenceTalk
import com.thelightphone.gospellibrary.model.GospelLanguage
import com.thelightphone.sdk.audio.LightAudio
import com.thelightphone.sdk.audio.LightAudioError
import com.thelightphone.sdk.audio.LightAudioErrorKind
import com.thelightphone.sdk.audio.LightAudioItem
import com.thelightphone.sdk.audio.LightAudioPlayback
import com.thelightphone.sdk.audio.LightAudioPlayer
import com.thelightphone.sdk.audio.LightAudioPlayerAvailability
import com.thelightphone.sdk.audio.LightAudioSource
import com.thelightphone.sdk.audio.LightAudioUsage
import com.thelightphone.sdk.audio.LightMediaCache
import com.thelightphone.sdk.audio.LightMediaMetadata
import com.thelightphone.sdk.audio.LightPlaybackState
import com.thelightphone.sdk.audio.LightPlayerSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

data class ConferenceAudioUiState(
    val isVisible: Boolean = false,
    val activeTalkId: String? = null,
    val activeTitle: String = "",
    val activeSpeaker: String = "",
    val activePeriod: String = "",
    val activeLangCode: String = GospelLanguage.ENG.code,
    val queueIndex: Int = -1,
    val queueSize: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isPreparing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val errorMessage: String? = null,
    val savedTalkIds: Set<String> = emptySet(),
    val downloadingTalkId: String? = null,
) {
    val hasPrevious: Boolean get() = queueIndex > 0 || positionMs > 4_000L
    val hasNext: Boolean get() = queueIndex in 0 until (queueSize - 1)
    val isCurrentSavedOffline: Boolean get() = activeTalkId != null && activeTalkId in savedTalkIds
    val isCurrentDownloadingOffline: Boolean get() = activeTalkId != null && activeTalkId == downloadingTalkId
}

/**
 * Shared process-level audio controller for General Conference talks.
 *
 * Uses a single detached [LightAudioPlayer] configured with [LightAudioUsage.Speech]
 * and an on-disk [LightMediaCache] so playback continues smoothly across screens
 * and when the Light Phone III screen turns off, with native ±15s lock-screen controls.
 */
object ConferenceAudioController {

    private const val CACHE_NAME = "conference-audio"
    private const val CACHE_SIZE_BYTES = 96L * 1024L * 1024L
    private const val OFFLINE_DIR_NAME = "conference_audio"
    private const val MIN_VALID_AUDIO_BYTES = 4_096L
    const val SKIP_INTERVAL_MS = 15_000L

    val PLAYBACK_SPEEDS = listOf(0.8f, 1.0f, 1.25f, 1.5f, 2.0f)

    private val playerSpec = LightPlayerSpec(
        usage = LightAudioUsage.Speech,
        playback = LightAudioPlayback.Detached,
        cache = LightMediaCache(name = CACHE_NAME, sizeBytes = CACHE_SIZE_BYTES),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(ConferenceAudioUiState())
    val state: StateFlow<ConferenceAudioUiState> = _state.asStateFlow()

    @Volatile
    private var player: LightAudioPlayer? = null
    private var observerJob: Job? = null
    private var playRequestJob: Job? = null
    private var downloadJob: Job? = null

    private var currentQueueTalks: List<ConferenceTalk> = emptyList()
    private val resolvedUrlCache = ConcurrentHashMap<String, String>()
    private val activeResolvedUrlByItemId = ConcurrentHashMap<String, String>()

    fun refreshSavedOfflineTalks(filesDir: File?, langCode: String = _state.value.activeLangCode) {
        if (filesDir == null) return
        scope.launch(Dispatchers.IO) {
            val saved = scanSavedTalkIds(filesDir, langCode)
            _state.update { it.copy(savedTalkIds = saved) }
        }
    }

    /**
     * Plays [startTalkId] from [queue], or toggles play/pause if [startTalkId] is already active
     * in the same language without an error.
     */
    fun playOrToggleTalk(
        queue: List<ConferenceTalk>,
        startTalkId: String,
        langCode: String,
        audio: LightAudio,
        filesDir: File?,
    ) {
        val current = _state.value
        val activePlayer = player
        if (activePlayer != null &&
            activePlayer.availability.value == LightAudioPlayerAvailability.Ready &&
            current.activeTalkId == startTalkId &&
            current.activeLangCode == langCode &&
            current.errorMessage == null &&
            !current.isPreparing
        ) {
            _state.update { it.copy(isVisible = true) }
            togglePlayPause()
            return
        }

        val targetTalk = queue.firstOrNull { it.id == startTalkId } ?: return
        playRequestJob?.cancel()
        playRequestJob = scope.launch {
            _state.update {
                it.copy(
                    isVisible = true,
                    activeTalkId = targetTalk.id,
                    activeTitle = targetTalk.title,
                    activeSpeaker = targetTalk.speaker,
                    activePeriod = targetTalk.period,
                    activeLangCode = langCode,
                    isPreparing = true,
                    isBuffering = true,
                    errorMessage = null,
                )
            }

            try {
                val activePlayerInstance = ensurePlayer(audio)
                val ready = activePlayerInstance.awaitReady()
                if (!ready) {
                    _state.update {
                        it.copy(
                            isPreparing = false,
                            isBuffering = false,
                            errorMessage = "Audio service unavailable. Try again.",
                        )
                    }
                    return@launch
                }

                val savedSet = if (filesDir != null) {
                    withContext(Dispatchers.IO) { scanSavedTalkIds(filesDir, langCode) }
                } else {
                    emptySet()
                }
                _state.update { it.copy(savedTalkIds = savedSet) }

                val built = withContext(Dispatchers.IO) {
                    buildQueueItems(
                        talks = queue,
                        startTalkId = startTalkId,
                        langCode = langCode,
                        filesDir = filesDir,
                    )
                }

                if (built == null) {
                    _state.update {
                        it.copy(
                            isPreparing = false,
                            isBuffering = false,
                            errorMessage = "Audio is not available for this talk yet.",
                        )
                    }
                    return@launch
                }

                currentQueueTalks = built.talks
                activeResolvedUrlByItemId.clear()
                activeResolvedUrlByItemId.putAll(built.resolvedUrlsByItemId)

                activePlayerInstance.speed = _state.value.speed
                activePlayerInstance.setMediaQueue(
                    items = built.items,
                    startIndex = built.startIndex,
                    startPositionMs = 0L,
                )
                activePlayerInstance.play()

                _state.update {
                    it.copy(
                        isVisible = true,
                        isPreparing = false,
                        queueIndex = built.startIndex,
                        queueSize = built.items.size,
                        errorMessage = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                _state.update {
                    it.copy(
                        isPreparing = false,
                        isBuffering = false,
                        errorMessage = "Unable to start audio playback.",
                    )
                }
            }
        }
    }

    fun togglePlayPause() {
        val activePlayer = player ?: return
        if (activePlayer.availability.value != LightAudioPlayerAvailability.Ready) return
        if (activePlayer.isPlaying.value || activePlayer.playWhenReady.value) {
            activePlayer.pause()
        } else {
            _state.update { it.copy(errorMessage = null) }
            activePlayer.play()
        }
    }

    fun seekBy(deltaMs: Long) {
        val activePlayer = player ?: return
        if (activePlayer.availability.value != LightAudioPlayerAvailability.Ready) return
        val duration = activePlayer.durationMs.value
        val target = if (duration > 0L) {
            (activePlayer.positionMs.value + deltaMs).coerceIn(0L, duration)
        } else {
            (activePlayer.positionMs.value + deltaMs).coerceAtLeast(0L)
        }
        activePlayer.seekTo(target)
    }

    fun seekToFraction(fraction: Float) {
        val activePlayer = player ?: return
        if (activePlayer.availability.value != LightAudioPlayerAvailability.Ready) return
        val duration = activePlayer.durationMs.value
        if (duration <= 0L) return
        val target = (duration * fraction.coerceIn(0f, 1f)).toLong().coerceIn(0L, duration)
        activePlayer.seekTo(target)
    }

    fun skipToNext() {
        val activePlayer = player ?: return
        if (activePlayer.availability.value != LightAudioPlayerAvailability.Ready) return
        if (_state.value.hasNext) {
            _state.update { it.copy(errorMessage = null) }
            activePlayer.skipToNext()
        }
    }

    fun skipToPrevious() {
        val activePlayer = player ?: return
        if (activePlayer.availability.value != LightAudioPlayerAvailability.Ready) return
        _state.update { it.copy(errorMessage = null) }
        if (activePlayer.positionMs.value > 4_000L || _state.value.queueIndex <= 0) {
            activePlayer.seekTo(0L)
        } else {
            activePlayer.skipToPrevious()
        }
    }

    fun cycleSpeed() {
        val next = nextPlaybackSpeed(_state.value.speed)
        _state.update { it.copy(speed = next) }
        val activePlayer = player
        if (activePlayer != null && activePlayer.availability.value == LightAudioPlayerAvailability.Ready) {
            activePlayer.speed = next
        }
    }

    fun toggleSaveCurrentOffline(filesDir: File?) {
        if (filesDir == null) return
        val current = _state.value
        val talkId = current.activeTalkId ?: return
        val langCode = current.activeLangCode
        if (current.downloadingTalkId == talkId) return

        val file = offlineAudioFile(filesDir, talkId, langCode)
        if (file.exists() && file.length() >= MIN_VALID_AUDIO_BYTES) {
            downloadJob?.cancel()
            scope.launch(Dispatchers.IO) {
                runCatching { file.delete() }
                val updated = scanSavedTalkIds(filesDir, langCode)
                _state.update { it.copy(savedTalkIds = updated) }
            }
            return
        }

        val itemId = encodeAudioItemId(langCode, talkId)
        val url = activeResolvedUrlByItemId[itemId]
            ?: currentQueueTalks.firstOrNull { it.id == talkId }?.audioUrl

        downloadJob?.cancel()
        downloadJob = scope.launch {
            _state.update { it.copy(downloadingTalkId = talkId, errorMessage = null) }
            val ok = withContext(Dispatchers.IO) {
                val resolvedUrl = url?.takeIf { it.isNotBlank() }
                    ?: ConferenceSyncService.fetchTalkAudioUrl(talkId, langCode)
                    ?: if (langCode != GospelLanguage.ENG.code) {
                        ConferenceSyncService.fetchTalkAudioUrl(talkId, GospelLanguage.ENG.code)
                    } else null
                if (resolvedUrl.isNullOrBlank()) {
                    false
                } else {
                    downloadAudioToFile(resolvedUrl, file)
                }
            }
            val updated = withContext(Dispatchers.IO) { scanSavedTalkIds(filesDir, langCode) }
            _state.update {
                it.copy(
                    downloadingTalkId = if (it.downloadingTalkId == talkId) null else it.downloadingTalkId,
                    savedTalkIds = updated,
                    errorMessage = if (ok) it.errorMessage else "Couldn't save offline. Check connection.",
                )
            }
        }
    }

    fun dismissAndStop() {
        playRequestJob?.cancel()
        val activePlayer = player
        if (activePlayer != null && activePlayer.availability.value == LightAudioPlayerAvailability.Ready) {
            activePlayer.stop()
        }
        _state.update {
            it.copy(
                isVisible = false,
                isPlaying = false,
                isBuffering = false,
                isPreparing = false,
                errorMessage = null,
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private fun ensurePlayer(audio: LightAudio): LightAudioPlayer {
        val existing = player
        if (existing != null &&
            existing.availability.value != LightAudioPlayerAvailability.Refused &&
            existing.availability.value != LightAudioPlayerAvailability.Released
        ) {
            return existing
        }
        observerJob?.cancel()
        runCatching { existing?.release() }
        val created = audio.newPlayer(playerSpec)
        player = created
        observePlayer(created)
        return created
    }

    private fun observePlayer(target: LightAudioPlayer) {
        observerJob?.cancel()
        observerJob = scope.launch {
            val coreFlow = combine(
                target.isPlaying,
                target.playbackState,
                target.positionMs,
                target.durationMs,
                target.error,
            ) { playing, playbackState, pos, dur, err ->
                PlayerPlaybackSnapshot(playing, playbackState, pos, dur, err)
            }
            combine(
                coreFlow,
                target.queue,
                target.currentMediaItemIndex,
            ) { snap, queue, idx ->
                Triple(snap, queue, idx)
            }.collectLatest { (snap, queue, idx) ->
                val currentItem = queue.getOrNull(idx)
                val decodedTalkId = decodeTalkIdFromItemId(currentItem?.id)
                val decodedLang = decodeLangFromItemId(currentItem?.id)
                val matchedTalk = decodedTalkId?.let { id ->
                    currentQueueTalks.firstOrNull { it.id == id }
                }
                _state.update { prev ->
                    val resolvedTalkId = decodedTalkId ?: prev.activeTalkId
                    val resolvedTitle = matchedTalk?.title
                        ?: currentItem?.metadata?.title?.takeIf { it.isNotBlank() }
                        ?: prev.activeTitle
                    val resolvedSpeaker = matchedTalk?.speaker
                        ?: currentItem?.metadata?.artist?.takeIf { it.isNotBlank() }
                        ?: prev.activeSpeaker
                    val resolvedPeriod = matchedTalk?.period
                        ?: currentItem?.metadata?.album?.takeIf { it.isNotBlank() }
                        ?: prev.activePeriod
                    prev.copy(
                        activeTalkId = resolvedTalkId,
                        activeTitle = resolvedTitle,
                        activeSpeaker = resolvedSpeaker,
                        activePeriod = resolvedPeriod,
                        activeLangCode = decodedLang ?: prev.activeLangCode,
                        queueIndex = if (queue.isNotEmpty()) idx else prev.queueIndex,
                        queueSize = if (queue.isNotEmpty()) queue.size else prev.queueSize,
                        isPlaying = snap.isPlaying,
                        isBuffering = prev.isPreparing || snap.playbackState == LightPlaybackState.Buffering,
                        positionMs = snap.positionMs,
                        durationMs = snap.durationMs,
                        errorMessage = snap.error?.let(::friendlyAudioError) ?: prev.errorMessage,
                    )
                }
            }
        }
    }

    private data class PlayerPlaybackSnapshot(
        val isPlaying: Boolean,
        val playbackState: LightPlaybackState,
        val positionMs: Long,
        val durationMs: Long,
        val error: LightAudioError?,
    )

    private data class BuiltAudioQueue(
        val talks: List<ConferenceTalk>,
        val items: List<LightAudioItem>,
        val startIndex: Int,
        val resolvedUrlsByItemId: Map<String, String>,
    )

    private suspend fun buildQueueItems(
        talks: List<ConferenceTalk>,
        startTalkId: String,
        langCode: String,
        filesDir: File?,
    ): BuiltAudioQueue? {
        val builtTalks = mutableListOf<ConferenceTalk>()
        val builtItems = mutableListOf<LightAudioItem>()
        val urlsById = mutableMapOf<String, String>()
        var startIndex = -1

        for (talk in talks) {
            val isStart = talk.id == startTalkId
            val itemId = encodeAudioItemId(langCode, talk.id)
            val localFile = filesDir?.let { offlineAudioFile(it, talk.id, langCode) }
            val hasOffline = localFile != null && localFile.exists() && localFile.length() >= MIN_VALID_AUDIO_BYTES

            var resolvedUrl = resolvedUrlCache[itemId]
            if (resolvedUrl.isNullOrBlank()) {
                if (langCode == GospelLanguage.ENG.code) {
                    resolvedUrl = talk.audioUrl?.takeIf { it.isNotBlank() }
                    if (resolvedUrl.isNullOrBlank() && isStart && !hasOffline) {
                        resolvedUrl = ConferenceSyncService.fetchTalkAudioUrl(talk.id, langCode)
                    }
                } else {
                    // For non-English talks, resolve the localized audio stream for the selected talk
                    // (falling back to English if localized audio isn't published).
                    if (isStart && !hasOffline) {
                        resolvedUrl = ConferenceSyncService.fetchTalkAudioUrl(talk.id, langCode)
                            ?: talk.audioUrl?.takeIf { it.isNotBlank() }
                    } else {
                        resolvedUrl = talk.audioUrl?.takeIf { it.isNotBlank() }
                    }
                }
                if (!resolvedUrl.isNullOrBlank()) {
                    resolvedUrlCache[itemId] = resolvedUrl
                }
            }

            val source: LightAudioSource = when {
                localFile != null && hasOffline -> LightAudioSource.FileSource(localFile)
                !resolvedUrl.isNullOrBlank() -> LightAudioSource.UrlSource(resolvedUrl)
                else -> continue
            }

            if (!resolvedUrl.isNullOrBlank()) {
                urlsById[itemId] = resolvedUrl
            }

            if (isStart) {
                startIndex = builtItems.size
            }
            builtTalks.add(talk)
            builtItems.add(
                LightAudioItem(
                    source = source,
                    metadata = LightMediaMetadata(
                        title = talk.title,
                        artist = talk.speaker.ifBlank { "General Conference" },
                        album = talk.period.ifBlank { "General Conference" },
                    ),
                    id = itemId,
                    usage = LightAudioUsage.Speech,
                )
            )
        }

        if (builtItems.isEmpty() || startIndex !in builtItems.indices) {
            return null
        }

        return BuiltAudioQueue(
            talks = builtTalks,
            items = builtItems,
            startIndex = startIndex,
            resolvedUrlsByItemId = urlsById,
        )
    }

    private fun downloadAudioToFile(url: String, destination: File): Boolean {
        val dir = destination.parentFile ?: return false
        if (!dir.exists() && !dir.mkdirs()) return false
        val tempFile = File(dir, "${destination.name}.part")
        var conn: HttpURLConnection? = null
        return try {
            conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "GospelLibrary-LightPhone/2.5.0")
            }
            if (conn.responseCode !in 200..299) {
                tempFile.delete()
                return false
            }
            conn.inputStream.use { input ->
                tempFile.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            if (tempFile.length() < MIN_VALID_AUDIO_BYTES) {
                tempFile.delete()
                return false
            }
            if (destination.exists()) {
                destination.delete()
            }
            if (!tempFile.renameTo(destination)) {
                tempFile.copyTo(destination, overwrite = true)
                tempFile.delete()
            }
            true
        } catch (_: Exception) {
            runCatching { tempFile.delete() }
            false
        } finally {
            conn?.disconnect()
        }
    }

    private fun scanSavedTalkIds(filesDir: File, langCode: String): Set<String> {
        val dir = File(filesDir, OFFLINE_DIR_NAME)
        val files = dir.listFiles() ?: return emptySet()
        val prefix = "${sanitizePathToken(langCode)}__"
        val result = mutableSetOf<String>()
        for (file in files) {
            if (!file.isFile || !file.name.endsWith(".mp3") || file.length() < MIN_VALID_AUDIO_BYTES) {
                continue
            }
            if (!file.name.startsWith(prefix)) continue
            val encodedTalk = file.name.removePrefix(prefix).removeSuffix(".mp3")
            val talkId = encodedTalk.replace("__", "/")
            if (talkId.isNotBlank()) {
                result.add(talkId)
            }
        }
        return result
    }

    internal fun offlineAudioFile(filesDir: File, talkId: String, langCode: String): File =
        File(File(filesDir, OFFLINE_DIR_NAME), offlineAudioFileName(talkId, langCode))

    internal fun offlineAudioFileName(talkId: String, langCode: String): String {
        val cleanLang = sanitizePathToken(langCode)
        val cleanTalk = talkId.split("/").joinToString("__") { sanitizePathToken(it) }
        return "${cleanLang}__${cleanTalk}.mp3"
    }

    private fun sanitizePathToken(raw: String): String =
        raw.trim().replace(Regex("[^A-Za-z0-9._-]"), "_")

    internal fun encodeAudioItemId(langCode: String, talkId: String): String = "$langCode|$talkId"

    internal fun decodeTalkIdFromItemId(itemId: String?): String? {
        if (itemId.isNullOrBlank()) return null
        val sep = itemId.indexOf('|')
        return if (sep in 1 until itemId.lastIndex) itemId.substring(sep + 1) else itemId
    }

    internal fun decodeLangFromItemId(itemId: String?): String? {
        if (itemId.isNullOrBlank()) return null
        val sep = itemId.indexOf('|')
        return if (sep > 0) itemId.substring(0, sep) else null
    }

    fun nextPlaybackSpeed(current: Float): Float {
        val idx = PLAYBACK_SPEEDS.indexOfFirst { kotlin.math.abs(it - current) < 0.05f }
        return if (idx < 0) 1.0f else PLAYBACK_SPEEDS[(idx + 1) % PLAYBACK_SPEEDS.size]
    }

    fun formatPlaybackSpeed(speed: Float): String = when {
        kotlin.math.abs(speed - 1.0f) < 0.01f -> "1×"
        kotlin.math.abs(speed - 2.0f) < 0.01f -> "2×"
        kotlin.math.abs(speed - 1.5f) < 0.01f -> "1.5×"
        kotlin.math.abs(speed - 0.8f) < 0.01f -> "0.8×"
        kotlin.math.abs(speed - 1.25f) < 0.01f -> "1.25×"
        else -> "${speed}×"
    }

    fun formatAudioTime(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1_000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%d:%02d".format(minutes, seconds)
        }
    }

    internal fun friendlyAudioError(error: LightAudioError): String = when (error.kind) {
        LightAudioErrorKind.Source -> "Unable to load audio. Check connection or try again."
        LightAudioErrorKind.Unsupported -> "Audio format unsupported on this device."
        LightAudioErrorKind.Output -> "Audio output unavailable."
        LightAudioErrorKind.Unknown -> "Playback interrupted. Tap play to retry."
    }
}
