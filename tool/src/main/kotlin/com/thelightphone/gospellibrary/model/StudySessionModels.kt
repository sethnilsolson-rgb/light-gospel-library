package com.thelightphone.gospellibrary.model

/**
 * One curated Study Screen (tab) in Gospel Library.
 * Intentionally lightweight (pure metadata + scroll position + active Bible translation) so
 * switching between screens happens instantaneously in-place with zero lag or memory bloat.
 */
data class StudyScreenEntry(
    val id: String,
    val contentId: String,
    val title: String,
    val subtitle: String = "",
    val scrollPermille: Int = 0,
    val bibleTranslationId: String = BibleTranslation.KJV.id,
    val updatedAt: Long = System.currentTimeMillis(),
)

/**
 * One breadcrumb step in the cross-reference reading trail so the user can jump back and
 * forth between passages at the exact scroll/page position.
 */
data class ReadingTrailEntry(
    val contentId: String,
    val title: String,
    val scrollPermille: Int = 0,
    val bibleTranslationId: String = BibleTranslation.KJV.id,
)

data class StudySessionState(
    val screens: List<StudyScreenEntry> = emptyList(),
    val activeScreenId: String? = null,
    val backTrail: List<ReadingTrailEntry> = emptyList(),
    val forwardTrail: List<ReadingTrailEntry> = emptyList(),
) {
    val activeScreen: StudyScreenEntry?
        get() = screens.firstOrNull { it.id == activeScreenId } ?: screens.firstOrNull()

    val canAddScreen: Boolean
        get() = screens.size < StudySessionReducer.MAX_STUDY_SCREENS

    val previousTrailEntry: ReadingTrailEntry?
        get() = backTrail.lastOrNull()

    val nextTrailEntry: ReadingTrailEntry?
        get() = forwardTrail.lastOrNull()
}

/**
 * Pure, deterministic state reducer for Study Screens (strictly capped at [MAX_STUDY_SCREENS])
 * and Cross-Reference Reading Trail ([MAX_TRAIL_DEPTH]).
 *
 * Design guarantees:
 * 1. Never exceeds [MAX_STUDY_SCREENS] (5) so users cannot accumulate dozens of stale screens.
 * 2. Normal reading updates the active screen in-place instead of spawning orphan screens.
 * 3. Opening a passage already open on another screen focuses that screen instead of duplicating.
 * 4. Every jump snapshots the departing scroll position & Bible translation so back/forth
 *    and screen switches are clean, instant, and glitch-free.
 */
object StudySessionReducer {

    const val MAX_STUDY_SCREENS = 5
    const val MAX_TRAIL_DEPTH = 15

    fun openExternalOrSyncActive(
        state: StudySessionState,
        contentId: String,
        title: String,
        subtitle: String,
        scrollPermille: Int,
        bibleTranslationId: String,
        departingScrollPermille: Int? = null,
        departingTranslationId: String? = null,
        recordInTrail: Boolean = true,
        nowMs: Long = System.currentTimeMillis(),
        newIdProvider: () -> String = { "scr_${nowMs}_${state.screens.size}" },
    ): StudySessionState {
        val clampedScroll = scrollPermille.coerceIn(0, 1000)

        // First launch / empty session: create the initial screen
        if (state.screens.isEmpty()) {
            val first = StudyScreenEntry(
                id = newIdProvider(),
                contentId = contentId,
                title = title,
                subtitle = subtitle,
                scrollPermille = clampedScroll,
                bibleTranslationId = bibleTranslationId,
                updatedAt = nowMs,
            )
            return state.copy(screens = listOf(first), activeScreenId = first.id)
        }

        val current = state.activeScreen!!
        val snapshottedCurrent = current.copy(
            scrollPermille = (departingScrollPermille ?: current.scrollPermille).coerceIn(0, 1000),
            bibleTranslationId = departingTranslationId ?: current.bibleTranslationId,
        )

        // Same contentId on active screen -> just refresh metadata & scroll without touching trail
        if (current.contentId == contentId) {
            val updated = snapshottedCurrent.copy(
                title = title,
                subtitle = subtitle,
                scrollPermille = clampedScroll,
                bibleTranslationId = bibleTranslationId,
                updatedAt = nowMs,
            )
            return state.copy(
                screens = state.screens.map { if (it.id == current.id) updated else it },
                activeScreenId = current.id,
            )
        }

        val nextBackTrail = if (recordInTrail) {
            pushTrail(
                trail = state.backTrail,
                entry = ReadingTrailEntry(
                    contentId = snapshottedCurrent.contentId,
                    title = snapshottedCurrent.title,
                    scrollPermille = snapshottedCurrent.scrollPermille,
                    bibleTranslationId = snapshottedCurrent.bibleTranslationId,
                ),
            )
        } else {
            state.backTrail
        }

        // If another screen is already showing this exact contentId, focus it cleanly instead of duplicating
        val existingOther = state.screens.firstOrNull { it.id != current.id && it.contentId == contentId }
        if (existingOther != null) {
            val updatedExisting = existingOther.copy(
                title = title,
                subtitle = subtitle,
                scrollPermille = clampedScroll,
                bibleTranslationId = bibleTranslationId,
                updatedAt = nowMs,
            )
            return state.copy(
                screens = state.screens.map {
                    when (it.id) {
                        current.id -> snapshottedCurrent
                        existingOther.id -> updatedExisting
                        else -> it
                    }
                },
                activeScreenId = existingOther.id,
                backTrail = nextBackTrail,
                forwardTrail = if (recordInTrail) emptyList() else state.forwardTrail,
            )
        }

        // Otherwise update active screen in place (zero orphan screen bloat!)
        val updatedActive = current.copy(
            contentId = contentId,
            title = title,
            subtitle = subtitle,
            scrollPermille = clampedScroll,
            bibleTranslationId = bibleTranslationId,
            updatedAt = nowMs,
        )
        return state.copy(
            screens = state.screens.map { if (it.id == current.id) updatedActive else it },
            activeScreenId = current.id,
            backTrail = nextBackTrail,
            forwardTrail = if (recordInTrail) emptyList() else state.forwardTrail,
        )
    }

    /**
     * Intentionally opens [contentId] in a NEW Study Screen while preserving the departing screen
     * at [departingScrollPermille]. Respects deduplication and the strict [MAX_STUDY_SCREENS] cap.
     */
    fun openInNewScreen(
        state: StudySessionState,
        contentId: String,
        title: String,
        subtitle: String,
        scrollPermille: Int = 0,
        bibleTranslationId: String = BibleTranslation.KJV.id,
        departingScrollPermille: Int? = null,
        departingTranslationId: String? = null,
        nowMs: Long = System.currentTimeMillis(),
        newIdProvider: () -> String = { "scr_${nowMs}_${state.screens.size + 1}" },
    ): StudySessionState {
        val clampedScroll = scrollPermille.coerceIn(0, 1000)

        val current = state.activeScreen
        val screensWithSnapshot = if (current != null) {
            val snap = current.copy(
                scrollPermille = (departingScrollPermille ?: current.scrollPermille).coerceIn(0, 1000),
                bibleTranslationId = departingTranslationId ?: current.bibleTranslationId,
            )
            state.screens.map { if (it.id == current.id) snap else it }
        } else {
            state.screens
        }

        // Deduplicate: if a screen is already open on this exact contentId, activate it cleanly
        val existing = screensWithSnapshot.firstOrNull { it.contentId == contentId }
        if (existing != null) {
            val updated = existing.copy(
                title = title,
                subtitle = subtitle,
                bibleTranslationId = bibleTranslationId,
                updatedAt = nowMs,
            )
            return state.copy(
                screens = screensWithSnapshot.map { if (it.id == existing.id) updated else it },
                activeScreenId = existing.id,
            )
        }

        val nextBackTrail = if (current != null && current.contentId != contentId) {
            val snap = screensWithSnapshot.first { it.id == current.id }
            pushTrail(
                state.backTrail,
                ReadingTrailEntry(
                    contentId = snap.contentId,
                    title = snap.title,
                    scrollPermille = snap.scrollPermille,
                    bibleTranslationId = snap.bibleTranslationId,
                ),
            )
        } else {
            state.backTrail
        }

        // Strict cap: if already at MAX_STUDY_SCREENS, replace the active screen instead of exceeding 5
        if (screensWithSnapshot.size >= MAX_STUDY_SCREENS) {
            val targetId = current?.id ?: screensWithSnapshot.first().id
            val replaced = StudyScreenEntry(
                id = targetId,
                contentId = contentId,
                title = title,
                subtitle = subtitle,
                scrollPermille = clampedScroll,
                bibleTranslationId = bibleTranslationId,
                updatedAt = nowMs,
            )
            return state.copy(
                screens = screensWithSnapshot.map { if (it.id == targetId) replaced else it },
                activeScreenId = targetId,
                backTrail = nextBackTrail,
                forwardTrail = emptyList(),
            )
        }

        val created = StudyScreenEntry(
            id = newIdProvider(),
            contentId = contentId,
            title = title,
            subtitle = subtitle,
            scrollPermille = clampedScroll,
            bibleTranslationId = bibleTranslationId,
            updatedAt = nowMs,
        )
        return state.copy(
            screens = screensWithSnapshot + created,
            activeScreenId = created.id,
            backTrail = nextBackTrail,
            forwardTrail = emptyList(),
        )
    }

    fun switchToScreen(
        state: StudySessionState,
        targetScreenId: String,
        departingScrollPermille: Int? = null,
        departingTranslationId: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): StudySessionState {
        val target = state.screens.firstOrNull { it.id == targetScreenId } ?: return state
        val current = state.activeScreen
        if (current != null && current.id == target.id) return state

        val updatedScreens = state.screens.map { screen ->
            when {
                current != null && screen.id == current.id -> screen.copy(
                    scrollPermille = (departingScrollPermille ?: screen.scrollPermille).coerceIn(0, 1000),
                    bibleTranslationId = departingTranslationId ?: screen.bibleTranslationId,
                )
                screen.id == target.id -> screen.copy(updatedAt = nowMs)
                else -> screen
            }
        }
        return state.copy(
            screens = updatedScreens,
            activeScreenId = target.id,
        )
    }

    fun closeScreen(
        state: StudySessionState,
        screenId: String,
    ): StudySessionState {
        if (state.screens.size <= 1) return state
        val remaining = state.screens.filterNot { it.id == screenId }
        if (remaining.size == state.screens.size) return state
        val nextActiveId = if (state.activeScreenId == screenId) {
            remaining.maxByOrNull { it.updatedAt }?.id ?: remaining.first().id
        } else {
            state.activeScreenId
        }
        return state.copy(
            screens = remaining,
            activeScreenId = nextActiveId,
        )
    }

    fun closeOtherScreens(state: StudySessionState): StudySessionState {
        val active = state.activeScreen ?: return state
        if (state.screens.size <= 1) return state
        return state.copy(
            screens = listOf(active),
            activeScreenId = active.id,
        )
    }

    fun updateActiveScroll(
        state: StudySessionState,
        contentId: String,
        scrollPermille: Int,
        bibleTranslationId: String? = null,
    ): StudySessionState {
        val active = state.activeScreen ?: return state
        if (active.contentId != contentId) return state
        val clamped = scrollPermille.coerceIn(0, 1000)
        val nextTrans = bibleTranslationId ?: active.bibleTranslationId
        if (active.scrollPermille == clamped && active.bibleTranslationId == nextTrans) return state
        return state.copy(
            screens = state.screens.map {
                if (it.id == active.id) it.copy(scrollPermille = clamped, bibleTranslationId = nextTrans)
                else it
            }
        )
    }

    /**
     * Steps backward in the cross-reference trail, returning `(newState, destinationEntry)`.
     */
    fun goBackInTrail(
        state: StudySessionState,
        currentScrollPermille: Int,
        currentTranslationId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<StudySessionState, ReadingTrailEntry?> {
        val prev = state.backTrail.lastOrNull() ?: return state to null
        val current = state.activeScreen
        val nextForward = if (current != null && current.contentId != prev.contentId) {
            pushTrail(
                state.forwardTrail,
                ReadingTrailEntry(
                    contentId = current.contentId,
                    title = current.title,
                    scrollPermille = currentScrollPermille.coerceIn(0, 1000),
                    bibleTranslationId = currentTranslationId,
                ),
            )
        } else {
            state.forwardTrail
        }

        val trimmedBack = state.backTrail.dropLast(1)
        val nextState = state.copy(
            backTrail = trimmedBack,
            forwardTrail = nextForward,
        )
        // If another screen is already on prev.contentId, focus it; otherwise update active screen
        val synced = openExternalOrSyncActive(
            state = nextState,
            contentId = prev.contentId,
            title = prev.title,
            subtitle = state.screens.firstOrNull { it.contentId == prev.contentId }?.subtitle.orEmpty(),
            scrollPermille = prev.scrollPermille,
            bibleTranslationId = prev.bibleTranslationId,
            departingScrollPermille = currentScrollPermille,
            departingTranslationId = currentTranslationId,
            recordInTrail = false,
            nowMs = nowMs,
        )
        return synced to prev
    }

    /**
     * Steps forward in the cross-reference trail, returning `(newState, destinationEntry)`.
     */
    fun goForwardInTrail(
        state: StudySessionState,
        currentScrollPermille: Int,
        currentTranslationId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<StudySessionState, ReadingTrailEntry?> {
        val next = state.forwardTrail.lastOrNull() ?: return state to null
        val current = state.activeScreen
        val nextBack = if (current != null && current.contentId != next.contentId) {
            pushTrail(
                state.backTrail,
                ReadingTrailEntry(
                    contentId = current.contentId,
                    title = current.title,
                    scrollPermille = currentScrollPermille.coerceIn(0, 1000),
                    bibleTranslationId = currentTranslationId,
                ),
            )
        } else {
            state.backTrail
        }

        val trimmedForward = state.forwardTrail.dropLast(1)
        val nextState = state.copy(
            backTrail = nextBack,
            forwardTrail = trimmedForward,
        )
        val synced = openExternalOrSyncActive(
            state = nextState,
            contentId = next.contentId,
            title = next.title,
            subtitle = state.screens.firstOrNull { it.contentId == next.contentId }?.subtitle.orEmpty(),
            scrollPermille = next.scrollPermille,
            bibleTranslationId = next.bibleTranslationId,
            departingScrollPermille = currentScrollPermille,
            departingTranslationId = currentTranslationId,
            recordInTrail = false,
            nowMs = nowMs,
        )
        return synced to next
    }

    private fun pushTrail(
        trail: List<ReadingTrailEntry>,
        entry: ReadingTrailEntry,
    ): List<ReadingTrailEntry> {
        if (entry.contentId.isBlank()) return trail
        val withoutConsecutiveDup = if (trail.lastOrNull()?.contentId == entry.contentId) {
            trail.dropLast(1)
        } else {
            trail
        }
        val appended = withoutConsecutiveDup + entry
        return if (appended.size > MAX_TRAIL_DEPTH) {
            appended.takeLast(MAX_TRAIL_DEPTH)
        } else {
            appended
        }
    }

    // Compact, atomic-friendly line serialization for study_screens.txt
    fun encodeState(state: StudySessionState): String = buildString {
        append("v1\n")
        append("active=").append(sanitize(state.activeScreenId.orEmpty())).append('\n')
        for (s in state.screens.take(MAX_STUDY_SCREENS)) {
            append("screen\t")
            append(sanitize(s.id)).append('\t')
            append(sanitize(s.contentId)).append('\t')
            append(sanitize(s.title)).append('\t')
            append(sanitize(s.subtitle)).append('\t')
            append(s.scrollPermille.coerceIn(0, 1000)).append('\t')
            append(sanitize(s.bibleTranslationId)).append('\t')
            append(s.updatedAt).append('\n')
        }
        for (t in state.backTrail.takeLast(MAX_TRAIL_DEPTH)) {
            append("back\t")
            append(sanitize(t.contentId)).append('\t')
            append(sanitize(t.title)).append('\t')
            append(t.scrollPermille.coerceIn(0, 1000)).append('\t')
            append(sanitize(t.bibleTranslationId)).append('\n')
        }
    }

    fun decodeState(raw: String): StudySessionState {
        var activeId: String? = null
        val screens = ArrayList<StudyScreenEntry>(MAX_STUDY_SCREENS)
        val backTrail = ArrayList<ReadingTrailEntry>(MAX_TRAIL_DEPTH)
        val seenContentIds = HashSet<String>()

        for (line in raw.lineSequence()) {
            when {
                line.startsWith("active=") -> {
                    activeId = line.removePrefix("active=").trim().ifBlank { null }
                }
                line.startsWith("screen\t") -> {
                    if (screens.size >= MAX_STUDY_SCREENS) continue
                    val parts = line.split('\t')
                    if (parts.size < 8) continue
                    val id = parts[1].trim()
                    val contentId = parts[2].trim()
                    val title = parts[3].trim()
                    val subtitle = parts[4].trim()
                    val permille = parts[5].toIntOrNull()?.coerceIn(0, 1000) ?: 0
                    val transId = parts[6].trim().ifBlank { BibleTranslation.KJV.id }
                    val updatedAt = parts[7].toLongOrNull() ?: 0L
                    if (id.isNotEmpty() && contentId.isNotEmpty() && seenContentIds.add(contentId)) {
                        screens.add(
                            StudyScreenEntry(
                                id = id,
                                contentId = contentId,
                                title = title.ifBlank { contentId },
                                subtitle = subtitle,
                                scrollPermille = permille,
                                bibleTranslationId = transId,
                                updatedAt = updatedAt,
                            )
                        )
                    }
                }
                line.startsWith("back\t") -> {
                    val parts = line.split('\t')
                    if (parts.size < 5) continue
                    val contentId = parts[1].trim()
                    val title = parts[2].trim()
                    val permille = parts[3].toIntOrNull()?.coerceIn(0, 1000) ?: 0
                    val transId = parts[4].trim().ifBlank { BibleTranslation.KJV.id }
                    if (contentId.isNotEmpty()) {
                        backTrail.add(
                            ReadingTrailEntry(
                                contentId = contentId,
                                title = title.ifBlank { contentId },
                                scrollPermille = permille,
                                bibleTranslationId = transId,
                            )
                        )
                    }
                }
            }
        }

        val resolvedActive = if (activeId != null && screens.any { it.id == activeId }) {
            activeId
        } else {
            screens.firstOrNull()?.id
        }
        return StudySessionState(
            screens = screens,
            activeScreenId = resolvedActive,
            backTrail = backTrail.takeLast(MAX_TRAIL_DEPTH),
            forwardTrail = emptyList(),
        )
    }

    private fun sanitize(value: String): String =
        value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
}
