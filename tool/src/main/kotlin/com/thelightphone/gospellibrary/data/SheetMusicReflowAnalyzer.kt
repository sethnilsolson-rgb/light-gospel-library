package com.thelightphone.gospellibrary.data

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class SheetMusicViewMode(val label: String) {
    FIT("1×"),
    REFLOW_2X("2×"),
    REFLOW_3X("3×"),
    PAN("Pan");

    val isReflow: Boolean
        get() = this == REFLOW_2X || this == REFLOW_3X

    val reflowSplitsPerSystem: Int
        get() = when (this) {
            REFLOW_2X -> 2
            REFLOW_3X -> 3
            else -> 1
        }
}

data class SheetMusicStrip(
    val pageIndex: Int,
    val srcLeft: Int,
    val srcTop: Int,
    val srcRight: Int,
    val srcBottom: Int,
    val virtualWidthPx: Int,
    val isFullWidthBlock: Boolean,
    val isSystemStart: Boolean,
    val isContinuation: Boolean,
) {
    val srcWidth: Int get() = (srcRight - srcLeft).coerceAtLeast(1)
    val srcHeight: Int get() = (srcBottom - srcTop).coerceAtLeast(1)
}

/**
 * Analyzes rendered hymn sheet music pages into barline-aligned horizontal measure strips
 * so zooming in enlarges notes & lyrics while still fitting 100% of the screen width with
 * effortless vertical scrolling (zero left-right panning needed).
 */
object SheetMusicReflowAnalyzer {

    private const val DARK_LUMA_THRESHOLD = 215
    private const val SIDE_INK_LUMA_THRESHOLD = 200

    private data class StaffBand(val top: Int, val bottom: Int) {
        val height: Int get() = bottom - top + 1
    }

    private data class BarlineCandidate(val x: Int, val score: Float)

    fun analyzePages(
        pages: List<Bitmap>,
        splitsPerSystem: Int,
    ): List<SheetMusicStrip> {
        if (pages.isEmpty()) return emptyList()
        if (splitsPerSystem <= 1) {
            return pages.mapIndexed { idx, bmp ->
                SheetMusicStrip(
                    pageIndex = idx,
                    srcLeft = 0,
                    srcTop = 0,
                    srcRight = bmp.width,
                    srcBottom = bmp.height,
                    virtualWidthPx = bmp.width.coerceAtLeast(1),
                    isFullWidthBlock = true,
                    isSystemStart = false,
                    isContinuation = false,
                )
            }
        }
        val out = mutableListOf<SheetMusicStrip>()
        pages.forEachIndexed { idx, bmp ->
            out.addAll(analyzePage(bmp, idx, splitsPerSystem))
        }
        return out
    }

    fun analyzePage(
        bitmap: Bitmap,
        pageIndex: Int,
        splitsPerSystem: Int,
    ): List<SheetMusicStrip> {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 120 || h < 120 || splitsPerSystem <= 1) {
            return listOf(fullPageStrip(pageIndex, w, h))
        }
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return computeStrips(
            width = w,
            height = h,
            pageIndex = pageIndex,
            splitsPerSystem = splitsPerSystem,
            lumaAt = { x, y ->
                val px = pixels[y * w + x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                (r + g + b) / 3
            },
        )
    }

    internal fun computeStrips(
        width: Int,
        height: Int,
        pageIndex: Int,
        splitsPerSystem: Int,
        lumaAt: (x: Int, y: Int) -> Int,
    ): List<SheetMusicStrip> {
        if (width < 120 || height < 120 || splitsPerSystem <= 1) {
            return listOf(fullPageStrip(pageIndex, width, height))
        }

        // 1. Compute horizontal dark pixel counts per row & identify true continuous staff lines
        val rowDark = IntArray(height)
        val isStaffLineRow = BooleanArray(height)
        val segStart = (width * 0.08f).roundToInt()
        val segEnd = (width * 0.92f).roundToInt()
        val segCount = 8
        val segWidth = ((segEnd - segStart) / segCount).coerceAtLeast(1)
        val segDarkNeeded = (segWidth * 0.55f).roundToInt().coerceAtLeast(1)
        val staffThreshold = (width * 0.50f).roundToInt()

        for (y in 0 until height) {
            var count = 0
            for (x in 0 until width) {
                if (lumaAt(x, y) < DARK_LUMA_THRESHOLD) count++
            }
            rowDark[y] = count
            if (count >= staffThreshold) {
                var coveredSegments = 0
                for (seg in 0 until segCount) {
                    val sx0 = segStart + seg * segWidth
                    val sx1 = min(segEnd, sx0 + segWidth)
                    var segDark = 0
                    for (x in sx0 until sx1) {
                        if (lumaAt(x, y) < DARK_LUMA_THRESHOLD) segDark++
                    }
                    if (segDark >= segDarkNeeded) coveredSegments++
                }
                if (coveredSegments >= 6) {
                    isStaffLineRow[y] = true
                }
            }
        }

        // 2. Group adjacent staff-line rows into 5-line musical staves (rejecting divider rules & text)
        val mergeGap = max(8, (width * 0.018f).roundToInt())
        val rawStaves = mutableListOf<StaffBand>()
        for (y in 0 until height) {
            if (isStaffLineRow[y]) {
                val last = rawStaves.lastOrNull()
                if (last == null || y - last.bottom > mergeGap) {
                    rawStaves.add(StaffBand(y, y))
                } else {
                    rawStaves[rawStaves.lastIndex] = StaffBand(last.top, y)
                }
            }
        }
        val minStaffH = (width * 0.018f).roundToInt().coerceAtLeast(10)
        val maxStaffH = (width * 0.090f).roundToInt().coerceAtLeast(minStaffH + 10)
        val staves = rawStaves.filter { band ->
            if (band.height !in minStaffH..maxStaffH) return@filter false
            // Count distinct thin horizontal staff-line runs inside the band (a real staff has 5 lines)
            var lineRuns = 0
            var inLine = false
            for (y in band.top..band.bottom) {
                if (isStaffLineRow[y]) {
                    if (!inLine) {
                        lineRuns++
                        inLine = true
                    }
                } else {
                    inLine = false
                }
            }
            lineRuns >= 4
        }
        if (staves.isEmpty()) {
            return listOf(fullPageStrip(pageIndex, width, height))
        }

        // 3. Group staves into musical systems (typically 2-staff grand staves: treble + bass)
        val systems = groupStavesIntoSystems(staves, rowDark)
        if (systems.isEmpty()) {
            return listOf(fullPageStrip(pageIndex, width, height))
        }

        val avgStaffH = staves.map { it.height }.average().toFloat().coerceAtLeast(16f)

        // 4. Find clean blank vertical split rows between header, systems, and footer
        val firstSysTop = systems.first().first().top
        val headerLimit = max(0, firstSysTop - (avgStaffH * 1.45f).roundToInt())
        val headerCutY = if (headerLimit > 12) {
            findCleanestHorizontalCut(
                rowDark = rowDark,
                searchTop = (headerLimit * 0.25f).roundToInt(),
                searchBottom = (firstSysTop - (avgStaffH * 0.30f).roundToInt()).coerceAtLeast(1),
            )
        } else {
            0
        }

        val interSystemCuts = IntArray(max(0, systems.size - 1)) { i ->
            val prevBottom = systems[i].last().bottom
            val nextTop = systems[i + 1].first().top
            findCleanestHorizontalCut(
                rowDark = rowDark,
                searchTop = (prevBottom + 3).coerceAtMost(height - 1),
                searchBottom = (nextTop - 3).coerceAtLeast(prevBottom + 3).coerceAtMost(height - 1),
            )
        }

        val lastSysBottom = systems.last().last().bottom
        val footerStartHint = min(height - 1, lastSysBottom + (avgStaffH * 1.55f).roundToInt())
        val footerCutY = if (height - lastSysBottom > avgStaffH * 1.6f) {
            findCleanestHorizontalCut(
                rowDark = rowDark,
                searchTop = (lastSysBottom + (avgStaffH * 0.40f).roundToInt()).coerceAtMost(height - 1),
                searchBottom = footerStartHint,
            )
        } else {
            height
        }

        val rawStrips = mutableListOf<SheetMusicStrip>()

        // Optional Title / Tempo header block (kept full-width & intact)
        if (headerCutY >= 24 && hasMeaningfulInk(rowDark, 0, headerCutY)) {
            val tightTop = firstInkRow(rowDark, 0, headerCutY)
            val tightBottom = lastInkRow(rowDark, 0, headerCutY)
            if (tightBottom - tightTop >= 12) {
                rawStrips.add(
                    SheetMusicStrip(
                        pageIndex = pageIndex,
                        srcLeft = 0,
                        srcTop = max(0, tightTop - 6),
                        srcRight = width,
                        srcBottom = min(headerCutY, tightBottom + 6),
                        virtualWidthPx = width,
                        isFullWidthBlock = true,
                        isSystemStart = false,
                        isContinuation = false,
                    )
                )
            }
        }

        // 5. Slice each musical system cleanly at detected vertical barlines
        val barPad = (width * 0.007f).roundToInt().coerceIn(3, 8)
        val musicStripIndices = mutableListOf<Int>()

        systems.forEachIndexed { sysIdx, sysStaves ->
            val rawTop = if (sysIdx == 0) headerCutY else interSystemCuts[sysIdx - 1]
            val rawBottom = if (sysIdx == systems.lastIndex) footerCutY else interSystemCuts[sysIdx]
            val tightTop = max(rawTop, firstInkRow(rowDark, rawTop, rawBottom) - 6)
            val tightBottom = min(rawBottom, lastInkRow(rowDark, rawTop, rawBottom) + 6)
            if (tightBottom - tightTop < 20) return@forEachIndexed

            // Tight horizontal content bounds for this system
            val (sysLeft, sysRight) = findHorizontalInkBounds(
                width = width,
                top = tightTop,
                bottom = tightBottom,
                lumaAt = lumaAt,
            )

            val barlines = detectBarlines(
                sysLeft = sysLeft,
                sysRight = sysRight,
                sysStaves = sysStaves,
                lumaAt = lumaAt,
            )
            val cuts = chooseBarlineCuts(
                sysLeft = sysLeft,
                sysRight = sysRight,
                barlines = barlines,
                splitsPerSystem = splitsPerSystem,
                sysStaves = sysStaves,
                lumaAt = lumaAt,
            )

            val boundaries = buildList {
                add(sysLeft)
                addAll(cuts)
                add(sysRight)
            }

            for (chunkIdx in 0 until boundaries.lastIndex) {
                val left = if (chunkIdx == 0) {
                    boundaries[chunkIdx]
                } else {
                    (boundaries[chunkIdx] - barPad).coerceAtLeast(sysLeft)
                }
                val right = if (chunkIdx == boundaries.lastIndex - 1) {
                    boundaries[chunkIdx + 1]
                } else {
                    (boundaries[chunkIdx + 1] + barPad).coerceAtMost(sysRight)
                }
                if (right - left < 24) continue

                musicStripIndices.add(rawStrips.size)
                rawStrips.add(
                    SheetMusicStrip(
                        pageIndex = pageIndex,
                        srcLeft = left,
                        srcTop = tightTop,
                        srcRight = right,
                        srcBottom = tightBottom,
                        virtualWidthPx = right - left,
                        isFullWidthBlock = false,
                        isSystemStart = chunkIdx == 0,
                        isContinuation = chunkIdx > 0,
                    )
                )
            }
        }

        // Optional Footer (extra verses / text & music credits — kept full-width & intact)
        if (height - footerCutY >= 24 && hasMeaningfulInk(rowDark, footerCutY, height)) {
            val tightTop = firstInkRow(rowDark, footerCutY, height)
            val tightBottom = lastInkRow(rowDark, footerCutY, height)
            if (tightBottom - tightTop >= 12) {
                rawStrips.add(
                    SheetMusicStrip(
                        pageIndex = pageIndex,
                        srcLeft = 0,
                        srcTop = max(footerCutY, tightTop - 6),
                        srcRight = width,
                        srcBottom = min(height, tightBottom + 6),
                        virtualWidthPx = width,
                        isFullWidthBlock = true,
                        isSystemStart = false,
                        isContinuation = false,
                    )
                )
            }
        }

        if (rawStrips.isEmpty() || musicStripIndices.isEmpty()) {
            return listOf(fullPageStrip(pageIndex, width, height))
        }

        // 6. Normalize musical strips to a uniform virtual width so staff height & lyric size
        // stay consistent from strip to strip (no jarring size jumps between measures!).
        val maxMusicStripW = musicStripIndices.maxOf { rawStrips[it].srcWidth }
        val minRefWidth = if (splitsPerSystem >= 3) {
            (width * 0.28f).roundToInt()
        } else {
            (width * 0.46f).roundToInt()
        }
        val uniformVirtualW = max(maxMusicStripW, minRefWidth).coerceAtMost(width)

        return rawStrips.map { strip ->
            if (strip.isFullWidthBlock) {
                strip
            } else {
                strip.copy(virtualWidthPx = max(uniformVirtualW, strip.srcWidth))
            }
        }
    }

    private fun groupStavesIntoSystems(
        staves: List<StaffBand>,
        rowDark: IntArray,
    ): List<List<StaffBand>> {
        fun averageGapInk(prevBottom: Int, nextTop: Int): Double {
            if (nextTop - prevBottom <= 4) return 0.0
            var sum = 0L
            var count = 0
            for (y in (prevBottom + 2) until (nextTop - 2)) {
                sum += rowDark[y]
                count++
            }
            return if (count > 0) sum.toDouble() / count.toDouble() else 0.0
        }

        // Most hymns are 4-part grand staves (Treble + Lyrics + Bass): inner gaps contain lyrics
        // while inter-system gaps are largely whitespace.
        if (staves.size >= 2 && staves.size % 2 == 0) {
            val innerInks = (0 until staves.size step 2).map { i ->
                averageGapInk(staves[i].bottom, staves[i + 1].top)
            }
            val outerInks = (1 until staves.size - 1 step 2).map { i ->
                averageGapInk(staves[i].bottom, staves[i + 1].top)
            }
            val innerAvg = innerInks.average()
            val outerAvg = if (outerInks.isEmpty()) 0.0 else outerInks.average()
            if (outerInks.isEmpty() || innerAvg > outerAvg * 1.25) {
                return (0 until staves.size step 2).map { i ->
                    listOf(staves[i], staves[i + 1])
                }
            }
        }

        // Fallback for 1-staff unison songs or 3-staff choir pieces: split on blank inter-system rows
        val grouped = mutableListOf<MutableList<StaffBand>>()
        for (staff in staves) {
            if (grouped.isEmpty()) {
                grouped.add(mutableListOf(staff))
            } else {
                val prevBottom = grouped.last().last().bottom
                val curTop = staff.top
                var minGapInk = Int.MAX_VALUE
                if (curTop - prevBottom > 4) {
                    for (y in (prevBottom + 2) until (curTop - 1)) {
                        if (rowDark[y] < minGapInk) minGapInk = rowDark[y]
                    }
                }
                if (minGapInk <= 1) {
                    grouped.add(mutableListOf(staff))
                } else {
                    grouped.last().add(staff)
                }
            }
        }
        return grouped
    }

    private fun findCleanestHorizontalCut(
        rowDark: IntArray,
        searchTop: Int,
        searchBottom: Int,
    ): Int {
        val lo = searchTop.coerceIn(0, rowDark.lastIndex)
        val hi = searchBottom.coerceIn(lo, rowDark.lastIndex)
        if (lo >= hi) return lo

        // Prefer the center of the widest contiguous blank band (<= 1 dark pixel)
        var bestRunStart = -1
        var bestRunLen = 0
        var runStart = -1
        for (y in lo..hi) {
            if (rowDark[y] <= 1) {
                if (runStart < 0) runStart = y
            } else if (runStart >= 0) {
                val len = y - runStart
                if (len > bestRunLen) {
                    bestRunLen = len
                    bestRunStart = runStart
                }
                runStart = -1
            }
        }
        if (runStart >= 0) {
            val len = (hi + 1) - runStart
            if (len > bestRunLen) {
                bestRunLen = len
                bestRunStart = runStart
            }
        }
        if (bestRunStart >= 0 && bestRunLen >= 2) {
            return bestRunStart + bestRunLen / 2
        }

        // Otherwise pick the single row with the lowest ink closest to the middle
        val mid = (lo + hi) / 2
        var bestY = mid
        var bestScore = Int.MAX_VALUE
        for (y in lo..hi) {
            val score = rowDark[y] * 10 + abs(y - mid)
            if (score < bestScore) {
                bestScore = score
                bestY = y
            }
        }
        return bestY
    }

    private fun findHorizontalInkBounds(
        width: Int,
        top: Int,
        bottom: Int,
        lumaAt: (x: Int, y: Int) -> Int,
    ): Pair<Int, Int> {
        var minX = width
        var maxX = -1
        var y = top
        while (y < bottom) {
            var x = 0
            while (x < width) {
                if (lumaAt(x, y) < DARK_LUMA_THRESHOLD) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                }
                x += 2
            }
            y += 2
        }
        if (maxX <= minX) return 0 to width
        val pad = (width * 0.010f).roundToInt().coerceIn(4, 12)
        return max(0, minX - pad) to min(width, maxX + 2 + pad)
    }

    private fun detectBarlines(
        sysLeft: Int,
        sysRight: Int,
        sysStaves: List<StaffBand>,
        lumaAt: (x: Int, y: Int) -> Int,
    ): List<BarlineCandidate> {
        val sysW = (sysRight - sysLeft).coerceAtLeast(1)
        val scanStart = sysLeft + (sysW * 0.14f).roundToInt()
        val scanEnd = sysLeft + (sysW * 0.88f).roundToInt()
        if (scanEnd <= scanStart) return emptyList()

        val hasLyricsBand = sysStaves.size >= 2 && (sysStaves.last().top - sysStaves.first().bottom) > 12
        val lyricsTop = if (hasLyricsBand) sysStaves.first().bottom + 4 else 0
        val lyricsBottom = if (hasLyricsBand) sysStaves.last().top - 4 else 0

        val candidates = mutableListOf<BarlineCandidate>()
        for (x in scanStart until scanEnd) {
            var minCov = 1f
            for (staff in sysStaves) {
                var dark = 0
                val span = (staff.bottom - staff.top + 1).coerceAtLeast(1)
                for (y in staff.top..staff.bottom) {
                    if (lumaAt(x, y) < DARK_LUMA_THRESHOLD) dark++
                }
                val cov = dark.toFloat() / span.toFloat()
                if (cov < minCov) minCov = cov
            }
            if (minCov < 0.78f) continue

            // Clean margin directly beside the barline inside staves (rejects noteheads attached to stems)
            var sideInk = 0
            var sideSamples = 0
            for (staff in sysStaves) {
                val offsets = intArrayOf(-5, -4, -3, 3, 4, 5)
                for (dx in offsets) {
                    val sx = x + dx
                    if (sx in sysLeft until sysRight) {
                        var y = staff.top
                        while (y <= staff.bottom) {
                            sideSamples++
                            if (lumaAt(sx, y) < SIDE_INK_LUMA_THRESHOLD) sideInk++
                            y += 2
                        }
                    }
                }
            }
            val sideRatio = if (sideSamples > 0) sideInk.toFloat() / sideSamples.toFloat() else 0f
            if (sideRatio >= 0.44f) continue

            // Prefer barlines with blank lyric column between staves (zero cut syllables)
            var lyricInk = 0
            var lyricSamples = 0
            if (hasLyricsBand) {
                var y = lyricsTop
                while (y < lyricsBottom) {
                    for (dx in -2..2) {
                        val sx = x + dx
                        if (sx in sysLeft until sysRight) {
                            lyricSamples++
                            if (lumaAt(sx, y) < DARK_LUMA_THRESHOLD) lyricInk++
                        }
                    }
                    y += 2
                }
            }
            val lyricRatio = if (lyricSamples > 0) lyricInk.toFloat() / lyricSamples.toFloat() else 0f
            val score = minCov * 3.0f - sideRatio * 4.0f - lyricRatio * 3.0f
            candidates.add(BarlineCandidate(x, score))
        }

        // Non-maximum suppression so each physical barline yields one crisp peak
        candidates.sortByDescending { it.score }
        val minSep = (sysW * 0.12f).roundToInt().coerceAtLeast(24)
        val picked = mutableListOf<BarlineCandidate>()
        for (cand in candidates) {
            if (picked.none { abs(it.x - cand.x) < minSep }) {
                picked.add(cand)
            }
        }
        picked.sortBy { it.x }
        return picked
    }

    private fun chooseBarlineCuts(
        sysLeft: Int,
        sysRight: Int,
        barlines: List<BarlineCandidate>,
        splitsPerSystem: Int,
        sysStaves: List<StaffBand>,
        lumaAt: (x: Int, y: Int) -> Int,
    ): List<Int> {
        val sysW = (sysRight - sysLeft).coerceAtLeast(1)

        if (splitsPerSystem <= 2) {
            val lo = sysLeft + (sysW * 0.32f).roundToInt()
            val hi = sysLeft + (sysW * 0.68f).roundToInt()
            val midBars = barlines.filter { it.x in lo..hi }
            if (midBars.isNotEmpty()) {
                val best = midBars.maxBy { b ->
                    val frac = (b.x - sysLeft).toFloat() / sysW.toFloat()
                    b.score - abs(frac - 0.50f) * 2.8f
                }
                return listOf(best.x)
            }
            return listOf(findFallbackVerticalCut(sysLeft, sysRight, 0.50f, sysStaves, lumaAt))
        }

        // 3× XL Reflow: choose 2 barline cuts (3 measure groups) or 3 barline cuts (4 measures)
        // minimizing the widest strip so notes & lyrics stay huge and evenly scaled.
        val minChunkPx = (sysW * 0.17f).roundToInt()
        val usable = barlines.filter { it.x - sysLeft >= minChunkPx && sysRight - it.x >= minChunkPx }

        var bestTwo: Pair<List<Int>, Float>? = null
        for (i in 0 until usable.size) {
            for (j in i + 1 until usable.size) {
                val a = usable[i]
                val b = usable[j]
                if (b.x - a.x < minChunkPx) continue
                val maxChunkFrac = maxOf(a.x - sysLeft, b.x - a.x, sysRight - b.x).toFloat() / sysW.toFloat()
                val avgQuality = (a.score + b.score) * 0.5f
                val objective = maxChunkFrac - avgQuality * 0.025f
                if (bestTwo == null || objective < bestTwo.second) {
                    bestTwo = listOf(a.x, b.x) to objective
                }
            }
        }

        // If 4-measure system leaves > 41% max chunk with 2 cuts, try 3 cuts (1 measure per row!)
        if (usable.size >= 3) {
            val twoMaxFrac = bestTwo?.first?.let { cuts ->
                maxOf(cuts[0] - sysLeft, cuts[1] - cuts[0], sysRight - cuts[1]).toFloat() / sysW.toFloat()
            } ?: 1.0f
            if (twoMaxFrac > 0.41f) {
                var bestThree: Pair<List<Int>, Float>? = null
                for (i in 0 until usable.size) {
                    for (j in i + 1 until usable.size) {
                        if (usable[j].x - usable[i].x < minChunkPx) continue
                        for (k in j + 1 until usable.size) {
                            if (usable[k].x - usable[j].x < minChunkPx) continue
                            val maxChunkFrac = maxOf(
                                usable[i].x - sysLeft,
                                usable[j].x - usable[i].x,
                                usable[k].x - usable[j].x,
                                sysRight - usable[k].x,
                            ).toFloat() / sysW.toFloat()
                            val avgQuality = (usable[i].score + usable[j].score + usable[k].score) / 3f
                            val objective = maxChunkFrac - avgQuality * 0.025f
                            if (bestThree == null || objective < bestThree.second) {
                                bestThree = listOf(usable[i].x, usable[j].x, usable[k].x) to objective
                            }
                        }
                    }
                }
                if (bestThree != null) {
                    return bestThree.first
                }
            }
        }

        if (bestTwo != null) {
            return bestTwo.first
        }

        // Graceful fallback if fewer than 2 clean barlines exist (e.g. short final system)
        if (usable.size == 1) {
            return listOf(usable[0].x)
        }
        return listOf(
            findFallbackVerticalCut(sysLeft, sysRight, 0.34f, sysStaves, lumaAt),
            findFallbackVerticalCut(sysLeft, sysRight, 0.67f, sysStaves, lumaAt),
        )
    }

    private fun findFallbackVerticalCut(
        sysLeft: Int,
        sysRight: Int,
        targetFrac: Float,
        sysStaves: List<StaffBand>,
        lumaAt: (x: Int, y: Int) -> Int,
    ): Int {
        val sysW = (sysRight - sysLeft).coerceAtLeast(1)
        val center = sysLeft + (sysW * targetFrac).roundToInt()
        val window = (sysW * 0.08f).roundToInt().coerceAtLeast(12)
        val lo = (center - window).coerceAtLeast(sysLeft + 24)
        val hi = (center + window).coerceAtMost(sysRight - 24)
        if (lo >= hi) return center

        val yTop = sysStaves.first().top
        val yBot = sysStaves.last().bottom
        var bestX = center
        var bestCost = Int.MAX_VALUE
        for (x in lo..hi) {
            var ink = 0
            var y = yTop
            while (y <= yBot) {
                if (lumaAt(x, y) < DARK_LUMA_THRESHOLD) ink++
                y += 2
            }
            val cost = ink * 8 + abs(x - center)
            if (cost < bestCost) {
                bestCost = cost
                bestX = x
            }
        }
        return bestX
    }

    private fun hasMeaningfulInk(rowDark: IntArray, startY: Int, endY: Int): Boolean {
        var total = 0
        for (y in startY.coerceAtLeast(0) until endY.coerceAtMost(rowDark.size)) {
            total += rowDark[y]
            if (total >= 40) return true
        }
        return false
    }

    private fun firstInkRow(rowDark: IntArray, startY: Int, endY: Int): Int {
        val lo = startY.coerceAtLeast(0)
        val hi = endY.coerceAtMost(rowDark.size)
        for (y in lo until hi) {
            if (rowDark[y] >= 2) return y
        }
        return lo
    }

    private fun lastInkRow(rowDark: IntArray, startY: Int, endY: Int): Int {
        val lo = startY.coerceAtLeast(0)
        val hi = endY.coerceAtMost(rowDark.size)
        for (y in (hi - 1) downTo lo) {
            if (rowDark[y] >= 2) return y + 1
        }
        return hi
    }

    private fun fullPageStrip(pageIndex: Int, width: Int, height: Int): SheetMusicStrip =
        SheetMusicStrip(
            pageIndex = pageIndex,
            srcLeft = 0,
            srcTop = 0,
            srcRight = width.coerceAtLeast(1),
            srcBottom = height.coerceAtLeast(1),
            virtualWidthPx = width.coerceAtLeast(1),
            isFullWidthBlock = true,
            isSystemStart = false,
            isContinuation = false,
        )
}
