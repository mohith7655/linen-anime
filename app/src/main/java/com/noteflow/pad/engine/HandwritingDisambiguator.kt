package com.noteflow.pad.engine

import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.StrokePoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin geometric + lexical handwriting disambiguator tailored to stylus notes.
 *
 * Specifically eliminates classic digital-ink confusions on fast tablet handwriting:
 *  - `u` vs `v` (bottom-bowl width, mid-wall taper vs parallel walls, turn sharpness, right down-stem retrace)
 *  - `i` / `j` vs `l` (dot stroke detection above the column + stem height vs x-height ratio)
 *  - Short tech/note abbreviations (e.g. `ui`, `ux`, `ai`, `api`, `ml`, `id`, `io`) vs vowel-less noise (`vl`, `vv`, `ln`)
 *
 * Designed to be strictly differential and safe: it only adjusts rankings among plausible
 * `u`/`v`/`i`/`l`/`1`/`|` alternatives (plus single-char split candidates for short suspect tokens)
 * so normal words like "hello" are never disturbed.
 */
object HandwritingDisambiguator {

    data class Pt(val x: Float, val y: Float)

    data class UVShape(
        val uScore: Float,
        val vScore: Float,
        val bottomWidthRatio: Float = 0f,
        val midWidthRatio: Float = 0f,
        val turnConcentration: Float = 0f,
        val hasRightDownStem: Boolean = false,
    ) {
        val isConfidentU: Boolean get() = uScore >= 0.45f && uScore > vScore + 0.16f
        val isConfidentV: Boolean get() = vScore >= 0.45f && vScore > uScore + 0.16f
    }

    data class ILShape(
        val iScore: Float,
        val lScore: Float,
        val hasDotAbove: Boolean,
        val heightRatio: Float,
    )

    data class GlyphCluster(
        val bodyStrokes: List<InkStroke>,
        val dotStrokes: List<InkStroke>,
        val bodyBox: FloatRect,
    ) {
        val allStrokes: List<InkStroke> get() = (bodyStrokes + dotStrokes).sortedBy { it.points.firstOrNull()?.t ?: it.createdAt }
        val centerX: Float get() = bodyBox.centerX
    }

    /** Common short English words & tech/study acronyms often confused by ink recognizers. */
    private val COMMON_SHORT_WORDS = setOf(
        "a", "i",
        "ui", "ux", "ai", "io", "id", "ip", "it", "is", "in", "if", "os", "ml", "db", "pr", "qa",
        "am", "an", "as", "at", "be", "by", "do", "go", "he", "hi", "me", "my", "no", "of", "oh",
        "ok", "on", "or", "so", "to", "up", "us", "vs", "we",
        "api", "app", "apk", "aws", "cli", "cpu", "css", "csv", "dev", "doc", "env", "faq", "gcp",
        "git", "gpu", "gui", "ide", "ios", "jdk", "jpg", "jvm", "key", "lib", "llm", "log", "mac",
        "map", "mvp", "nav", "net", "npm", "ocr", "otp", "pdf", "pen", "pin", "png", "ram", "raw",
        "rgb", "roi", "sdk", "seo", "sql", "ssh", "ssl", "svg", "tab", "tag", "tcp", "tls", "try",
        "two", "url", "usb", "utc", "var", "via", "vim", "vip", "vpn", "web", "win", "xml", "yes",
        "yet", "you", "use", "our", "out", "put", "run", "set", "sum", "fun", "cut", "but", "guy",
        "buy", "oil", "ill", "all", "let", "lit", "bit", "fit", "hit", "kit", "sit", "tip", "top",
        "url", "uv", "vu", "uid", "uri", "tui", "umi",
    )

    /** Legitimate vowel-less 2-letter abbreviations we should NOT penalize. */
    private val VALID_SHORT_ABBREVS = setOf(
        "vs", "vm", "vr", "ml", "db", "os", "id", "io", "ok", "pr", "qa", "js", "py", "ts", "kb",
        "mb", "gb", "tb", "hr", "ms", "px", "dp", "sp", "pt", "kg", "km", "cm", "mm", "pm", "am",
        "tv", "pc", "cd", "dj", "dr", "mr", "st", "rd", "nd", "th", "fx", "cv", "cs", "dx", "dy",
        "fn", "gt", "lt", "rx", "tx", "v1", "v2", "v3", "v4", "v5",
    )

    /**
     * Estimates italic letter lean (forward/backward slant of individual vertical stems,
     * NOT baseline tilt). Returns a horizontal shear factor `k` such that:
     * `rx = x + k * (y - cy)` straightens the stems vertically.
     */
    fun estimateItalicShearFactor(strokes: List<InkStroke>): Float {
        val slopes = mutableListOf<Float>()
        for (stroke in strokes) {
            val pts = stroke.points
            if (pts.size < 2) continue
            for (i in 1 until pts.size) {
                val p0 = pts[i - 1]
                val p1 = pts[i]
                val dy = p1.y - p0.y
                val dx = p1.x - p0.x
                val absDy = abs(dy)
                if (absDy < 6f) continue
                // Only inspect vertical-ish stem segments (ignore horizontal crossbars & curves)
                if (absDy < abs(dx) * 1.1f) continue
                // Normalize direction downward (dy > 0) so forward italic `/` yields negative dx/dy
                val normDx = if (dy >= 0f) dx else -dx
                val ratio = (normDx / absDy).coerceIn(-0.6f, 0.6f)
                slopes.add(ratio)
            }
        }
        if (slopes.size < 3) return 0f
        slopes.sort()
        val medianSlope = slopes[slopes.size / 2]
        // Straightening shear opposes the measured slant
        val shear = (-medianSlope).coerceIn(-0.48f, 0.48f)
        return if (abs(shear) < 0.13f) 0f else shear
    }

    /**
     * Separates small `i`/`j` dots from body strokes and clusters horizontally overlapping
     * body strokes into left-to-right glyph groups, attaching each dot to its nearest stem.
     */
    fun clusterIntoGlyphs(strokes: List<InkStroke>): List<GlyphCluster> {
        if (strokes.isEmpty()) return emptyList()
        val boxes = strokes.associate { it.id to it.rawBounds() }
        val heights = strokes.mapNotNull { s ->
            val b = boxes[s.id] ?: return@mapNotNull null
            max(b.width, b.height).takeIf { it > 0f }
        }.sorted()
        if (heights.isEmpty()) return emptyList()
        val refSize = heights[(heights.size * 0.65).toInt().coerceIn(0, heights.lastIndex)].coerceAtLeast(20f)
        val bodyCenterYs = strokes.mapNotNull { s ->
            val b = boxes[s.id] ?: return@mapNotNull null
            if (max(b.width, b.height) >= refSize * 0.45f) b.centerY else null
        }.sorted()
        val medianBodyY = bodyCenterYs.getOrElse(bodyCenterYs.size / 2) {
            boxes.values.map { it.centerY }.average().toFloat()
        }

        val dotStrokes = mutableListOf<InkStroke>()
        val bodyStrokes = mutableListOf<InkStroke>()
        for (s in strokes) {
            val b = boxes[s.id] ?: continue
            val maxDim = max(b.width, b.height)
            val isSmall = maxDim <= max(refSize * 0.42f, 18f)
            val isAbove = b.centerY <= medianBodyY - refSize * 0.14f
            if (isSmall && isAbove && strokes.size >= 2) {
                dotStrokes.add(s)
            } else {
                bodyStrokes.add(s)
            }
        }
        if (bodyStrokes.isEmpty()) {
            return listOf(
                GlyphCluster(
                    bodyStrokes = strokes,
                    dotStrokes = emptyList(),
                    bodyBox = FloatRect.unionAll(strokes.map { it.rawBounds() }),
                )
            )
        }

        // Merge horizontally overlapping body strokes (e.g. `t` + crossbar, `H`, `x`)
        val sortedBody = bodyStrokes.sortedBy { boxes[it.id]?.left ?: 0f }
        val groups = mutableListOf<MutableList<InkStroke>>()
        var curBox = FloatRect.EMPTY
        for (s in sortedBody) {
            val b = boxes[s.id] ?: continue
            if (groups.isEmpty()) {
                groups.add(mutableListOf(s))
                curBox = b
            } else {
                val overlap = min(curBox.right, b.right) - max(curBox.left, b.left)
                val minW = max(min(curBox.width, b.width), 8f)
                val shouldMerge = overlap > minW * 0.25f || (b.left - curBox.right) < -refSize * 0.08f
                if (shouldMerge) {
                    groups.last().add(s)
                    curBox = FloatRect.unionAll(listOf(curBox, b))
                } else {
                    groups.add(mutableListOf(s))
                    curBox = b
                }
            }
        }

        val groupBoxes = groups.map { g -> FloatRect.unionAll(g.map { it.rawBounds() }) }
        val groupDots = MutableList(groups.size) { mutableListOf<InkStroke>() }
        for (dot in dotStrokes) {
            val db = boxes[dot.id] ?: continue
            var bestIdx = -1
            var bestDist = Float.MAX_VALUE
            groupBoxes.forEachIndexed { idx, gb ->
                // Right-handed writers often drift `i`-dots slightly right of the stem
                val dx = if (db.centerX in gb.left..gb.right) {
                    0f
                } else {
                    min(abs(db.centerX - gb.left), abs(db.centerX - gb.right))
                }
                val rightBias = if (db.centerX >= gb.centerX) 0.85f else 1.15f
                val d = dx * rightBias
                if (d < max(gb.width, refSize) * 1.1f && d < bestDist) {
                    bestDist = d
                    bestIdx = idx
                }
            }
            if (bestIdx >= 0) {
                groupDots[bestIdx].add(dot)
            } else {
                // Attach orphan dot to nearest horizontal group anyway so it is never lost
                val fallbackIdx = groupBoxes.indices.minByOrNull { abs(groupBoxes[it].centerX - db.centerX) } ?: 0
                groupDots[fallbackIdx].add(dot)
            }
        }

        return groups.indices.map { i ->
            GlyphCluster(
                bodyStrokes = groups[i],
                dotStrokes = groupDots[i],
                bodyBox = groupBoxes[i],
            )
        }
    }

    /**
     * Classifies whether a single stroke forms a rounded **`u`** bowl or a pointed **`v`** vertex.
     * Invariant to size, slant, and whether the user retraced a right down-stem on `u`.
     */
    fun classifyUV(stroke: InkStroke): UVShape {
        val raw = stroke.points
        if (raw.size < 4) return UVShape(0f, 0f)
        val pts = resampleUniform(raw, 36)
        if (pts.size < 8) return UVShape(0f, 0f)

        val b = stroke.rawBounds()
        if (b.width < 8f || b.height < 10f) return UVShape(0f, 0f)

        // Find primary lowest valley point (ignore trailing tail points in the last 10%)
        var valleyIdx = -1
        var valleyY = Float.NEGATIVE_INFINITY
        val searchStart = (pts.size * 0.14f).toInt().coerceAtLeast(1)
        val searchEnd = (pts.size * 0.86f).toInt().coerceAtMost(pts.lastIndex - 1)
        for (i in searchStart..searchEnd) {
            if (pts[i].y > valleyY) {
                valleyY = pts[i].y
                valleyIdx = i
            }
        }
        if (valleyIdx < 2 || valleyIdx >= pts.lastIndex - 1) return UVShape(0f, 0f)

        // Ensure it genuinely descends into the valley and ascends back up afterwards
        var leftMinY = pts[0].y
        for (i in 0 until valleyIdx) if (pts[i].y < leftMinY) leftMinY = pts[i].y
        var rightPeakIdx = valleyIdx
        var rightMinY = valleyY
        for (i in valleyIdx..pts.lastIndex) {
            if (pts[i].y < rightMinY) {
                rightMinY = pts[i].y
                rightPeakIdx = i
            }
        }
        val leftDrop = valleyY - leftMinY
        val rightRise = valleyY - rightMinY
        val vh = min(leftDrop, rightRise)
        if (vh < b.height * 0.45f) return UVShape(0f, 0f)

        // Check for a classic handwritten `u` right-hand vertical down-stem retrace
        var hasRightDownStem = false
        if (rightPeakIdx < pts.lastIndex - 2) {
            var afterPeakMaxY = pts[rightPeakIdx].y
            for (i in (rightPeakIdx + 1)..pts.lastIndex) {
                if (pts[i].y > afterPeakMaxY) afterPeakMaxY = pts[i].y
            }
            val retraceDrop = afterPeakMaxY - rightMinY
            if (retraceDrop >= vh * 0.48f) {
                hasRightDownStem = true
            }
        }

        // Measure valley width strictly along the primary down-and-up cycle [0..rightPeakIdx]
        val cycle = pts.subList(0, rightPeakIdx + 1)
        val vw = (cycle.maxOf { it.x } - cycle.minOf { it.x }).coerceAtLeast(1f)

        val bottomBand = cycle.filter { it.y >= valleyY - vh * 0.16f }
        val bottomSpan = if (bottomBand.size >= 2) bottomBand.maxOf { it.x } - bottomBand.minOf { it.x } else 0f
        val bottomWidthRatio = (bottomSpan / vw).coerceIn(0f, 1.2f)

        val midBand = cycle.filter { it.y <= valleyY - vh * 0.30f && it.y >= valleyY - vh * 0.48f }
        val topBand = cycle.filter { it.y <= valleyY - vh * 0.72f }
        val midSpan = if (midBand.size >= 2) midBand.maxOf { it.x } - midBand.minOf { it.x } else 0f
        val topSpan = if (topBand.size >= 2) topBand.maxOf { it.x } - topBand.minOf { it.x } else vw
        val midWidthRatio = if (topSpan > 2f) (midSpan / topSpan).coerceIn(0f, 1.5f) else 0f

        // Measure peak turning-angle concentration inside the bottom 40% zone
        val angles = mutableListOf<Double>()
        for (i in 1 until cycle.lastIndex) {
            if (cycle[i].y < valleyY - vh * 0.45f) continue
            val ax = (cycle[i].x - cycle[i - 1].x).toDouble()
            val ay = (cycle[i].y - cycle[i - 1].y).toDouble()
            val bx = (cycle[i + 1].x - cycle[i].x).toDouble()
            val by = (cycle[i + 1].y - cycle[i].y).toDouble()
            val la = hypot(ax, ay)
            val lb = hypot(bx, by)
            if (la < 1e-3 || lb < 1e-3) continue
            val cosTheta = ((ax * bx + ay * by) / (la * lb)).coerceIn(-1.0, 1.0)
            angles.add(acos(cosTheta))
        }
        val totalTurn = angles.sum().coerceAtLeast(1e-3)
        val maxTurn = angles.maxOrNull() ?: 0.0
        val turnConcentration = (maxTurn / totalTurn).toFloat().coerceIn(0f, 1f)
        // Also compute peak local bend over a small window (3 steps) vs total bend
        val peakWindowTurn = if (angles.size >= 2) {
            (0..angles.lastIndex).maxOf { i ->
                val prev = if (i > 0) angles[i - 1] else 0.0
                val next = if (i < angles.lastIndex) angles[i + 1] else 0.0
                (prev + angles[i] + next) / totalTurn
            }.toFloat()
        } else 1f

        var uScore = 0f
        var vScore = 0f

        // Signal 1: Bottom floor flatness / width ratio (strongest signal!)
        when {
            bottomWidthRatio >= 0.44f -> uScore += 0.48f
            bottomWidthRatio >= 0.34f -> uScore += 0.30f
            bottomWidthRatio <= 0.19f -> vScore += 0.48f
            bottomWidthRatio <= 0.27f -> vScore += 0.26f
        }

        // Signal 2: Mid-height leg parallelism vs V-taper
        when {
            midWidthRatio >= 0.80f -> uScore += 0.36f
            midWidthRatio >= 0.68f -> uScore += 0.20f
            midWidthRatio in 0.10f..0.52f -> vScore += 0.36f
            midWidthRatio in 0.52f..0.61f -> vScore += 0.16f
        }

        // Signal 3: Vertex sharpness vs smooth bowl curvature
        when {
            turnConcentration >= 0.48f || (maxTurn >= 1.55 && peakWindowTurn >= 0.78f) -> vScore += 0.28f
            turnConcentration <= 0.28f && totalTurn >= PI * 0.55 -> uScore += 0.24f
        }

        // Signal 4: Handwritten right down-stem retrace back to baseline -> strong `u` tell
        if (hasRightDownStem) {
            uScore += 0.42f
        }

        return UVShape(
            uScore = uScore.coerceIn(0f, 1f),
            vScore = vScore.coerceIn(0f, 1f),
            bottomWidthRatio = bottomWidthRatio,
            midWidthRatio = midWidthRatio,
            turnConcentration = turnConcentration,
            hasRightDownStem = hasRightDownStem,
        )
    }

    /**
     * Classifies whether a vertical-stem glyph cluster is an **`i`** (dotted or short x-height)
     * vs an **`l`** (tall undotted ascender).
     */
    fun classifyIL(cluster: GlyphCluster, refXHeight: Float, hasHeightContrast: Boolean = true): ILShape {
        val safeRef = refXHeight.coerceAtLeast(18f)
        val hasDot = cluster.dotStrokes.isNotEmpty()
        val heightRatio = cluster.bodyBox.height / safeRef
        return when {
            hasDot -> ILShape(iScore = 0.92f, lScore = 0.0f, hasDotAbove = true, heightRatio = heightRatio)
            !hasHeightContrast -> ILShape(iScore = 0.14f, lScore = 0.14f, hasDotAbove = false, heightRatio = heightRatio)
            heightRatio >= 1.32f -> ILShape(iScore = 0.05f, lScore = 0.82f, hasDotAbove = false, heightRatio = heightRatio)
            heightRatio <= 1.15f -> ILShape(iScore = 0.52f, lScore = 0.12f, hasDotAbove = false, heightRatio = heightRatio)
            else -> ILShape(iScore = 0.18f, lScore = 0.18f, hasDotAbove = false, heightRatio = heightRatio)
        }
    }

    private val SUSPECT_TWO_LETTER = setOf("ul", "vl", "vi", "li", "il", "iv", "vv", "ii", "rn")

    /**
     * True when a short 2–3 character token looks suspicious enough to trigger the
     * isolated character-split fallback pass (e.g. `"vl"`, `"v1"`, `"ul"`, `"ln"`, `"vv"`).
     */
    fun isSuspectShortToken(text: String): Boolean {
        val clean = text.trim()
        if (clean.length !in 2..3) return false
        if (!clean.all { it.isLetterOrDigit() }) return false
        val low = clean.lowercase()
        if (low in COMMON_SHORT_WORDS || low in VALID_SHORT_ABBREVS) return false
        val hasConfusable = low.any { it in charArrayOf('u', 'v', 'i', 'l', '1', 'r', 'n', 'c') }
        val hasNoVowel = low.none { it in charArrayOf('a', 'e', 'i', 'o', 'u', 'y') }
        return hasConfusable && (hasNoVowel || low in SUSPECT_TWO_LETTER)
    }

    /**
     * Applies strictly differential geometric + lexical scoring to a ranked candidate map
     * (`text -> rrfScore`, higher = better). Never corrupts normal words that have no
     * `u`/`v`/`i`/`l` ambiguity.
     */
    fun rerankCandidates(
        baseScores: Map<String, Float>,
        clusters: List<GlyphCluster>,
        baseWeight: Float = 1.0f,
        externalXHeight: Float? = null,
    ): List<String> = rescore(baseScores, clusters, baseWeight, externalXHeight).keys.toList()

    /**
     * The same candidates with their new scores, best first.
     *
     * @param isWord whether letters spell a word, so that they are no number.
     */
    fun rescore(
        baseScores: Map<String, Float>,
        clusters: List<GlyphCluster>,
        baseWeight: Float = 1.0f,
        externalXHeight: Float? = null,
        isWord: (String) -> Boolean = { false },
    ): Map<String, Float> {
        if (baseScores.isEmpty()) return emptyMap()
        val adjusted = baseScores.toMutableMap()
        val keys = baseScores.keys.toList()
        // A space takes no strokes.
        val letters = keys.associateWith { it.lowercase().replace(" ", "") }

        // Precompute geometric cues when glyph count matches short token lengths (1..4 chars)
        val minClusterH = clusters.minOfOrNull { it.bodyBox.height } ?: 40f
        val maxClusterH = clusters.maxOfOrNull { it.bodyBox.height } ?: 40f
        val refXHeight = if (externalXHeight != null && externalXHeight >= 18f) {
            minOf(externalXHeight, minClusterH).coerceAtLeast(18f)
        } else if (clusters.size >= 2) {
            minClusterH.coerceAtLeast(18f)
        } else {
            clusters.firstOrNull()?.bodyBox?.height ?: 40f
        }
        val hasHeightContrast = externalXHeight != null ||
            (clusters.size >= 2 && maxClusterH >= refXHeight * 1.25f)
        val uvShapes = clusters.map { c ->
            if (c.bodyStrokes.size == 1) classifyUV(c.bodyStrokes.first()) else UVShape(0f, 0f)
        }
        val ilShapes = clusters.map { c -> classifyIL(c, refXHeight, hasHeightContrast) }

        // Detect whether ANY pair of candidates (or a single short suspect word) involves u/v or i/l
        val hasUVOrILPair = keys.size >= 2 && keys.any { a ->
            keys.any { b -> a != b && isConfusablePair(a, b) }
        }
        val hasShortSingleToken = keys.any { it.length in 2..3 && clusters.size == it.length && it.all { ch -> ch.isLetterOrDigit() } }
        val hasUndottedNumericAlt = clusters.none { it.dotStrokes.isNotEmpty() } && keys.any { k ->
            k.length == clusters.size && k.all { it.isDigit() }
        }

        // Many people leave out the dot, and "in" is far likelier than "ln". Where nothing is a word, only the shape can tell.
        val hasWord = letters.any { (text, all) -> all.length == clusters.size && all.all { it.isLetter() } && isWord(text) }
        val ilWeight = if (hasWord) 0.27f else 0.55f

        for (cand in keys) {
            var delta = 0f
            val low = letters.getValue(cand)

            // Per-glyph geometric verification for matching-length tokens with u/v/i/l/1/|
            if ((hasUVOrILPair || hasShortSingleToken) && low.length == clusters.size && low.length in 1..5 && !low.all { it.isDigit() }) {
                for (i in low.indices) {
                    val ch = low[i]
                    val uv = uvShapes[i]
                    val il = ilShapes[i]
                    when (ch) {
                        'u' -> delta += (uv.uScore - uv.vScore) * 0.55f * baseWeight
                        'v' -> delta += (uv.vScore - uv.uScore) * 0.55f * baseWeight
                        'i', 'j' -> {
                            // Never boost dotless 'i' over digit '1' when a pure numeric candidate competes
                            val competingL = letters.values.any { it.length == low.length && it[i] in charArrayOf('l', '1', '|') }
                            if ((!hasUndottedNumericAlt || il.hasDotAbove) && (competingL || hasShortSingleToken)) {
                                delta += (il.iScore - il.lScore) * ilWeight * baseWeight
                            }
                        }
                        'l', '1', '|' -> {
                            val competingI = letters.values.any { it.length == low.length && it[i] in charArrayOf('i', 'j') }
                            if ((!hasUndottedNumericAlt || il.hasDotAbove) &&
                                (competingI || (ch != '1' && hasShortSingleToken) || il.hasDotAbove)
                            ) {
                                delta += (il.lScore - il.iScore) * ilWeight * baseWeight
                            }
                        }
                    }
                }
            }

            adjusted[cand] = (adjusted[cand] ?: 0f) + delta
        }

        val ranked = adjusted.entries.sortedByDescending { it.value }.map { it.key }
        val best = adjusted.getValue(ranked.first())
        val order = numberFirst(ranked, clusters, isWord)
        return order.associateWith { if (it == order.first()) best else adjusted.getValue(it) }
    }

    /** Digits that are written with the same strokes as a letter. */
    private val DIGIT_FOR_LETTER = mapOf(
        'l' to '1', 'I' to '1', 'i' to '1', '|' to '1', 'o' to '0', 'O' to '0', 'z' to '2', 'Z' to '2',
        's' to '5', 'S' to '5', 'b' to '6', 'B' to '8', 'g' to '9', 'q' to '9',
    )

    /**
     * How far apart the start of a stroke and what comes later stay, next to the size of the stroke: 0 for a closed ring.
     * People close an "o" or leave a small gap, while a "u" is open at the top. Null for strokes that are too short to tell.
     */
    fun openness(stroke: InkStroke): Float? {
        val path = resampleUniform(stroke.points, 48)
        if (path.size < 48) return null
        val size = max(path.maxOf { it.x } - path.minOf { it.x }, path.maxOf { it.y } - path.minOf { it.y })
        if (size <= 0f) return null
        val half = path.size / 2
        return (0 until half / 2).minOf { i -> (i + half until path.size).minOf { j -> hypot(path[i].x - path[j].x, path[i].y - path[j].y) } } / size
    }

    /**
     * "10" and "lo" are the same strokes. Digits are all equally tall, though, while an "o" is only about half as
     * tall as an "l". So letters that spell nothing and stand equally tall are a number.
     */
    private fun numberFirst(ranked: List<String>, clusters: List<GlyphCluster>, isWord: (String) -> Boolean): List<String> {
        val top = ranked.first()
        val low = top.lowercase()
        if (top.length < 2 || top.length != clusters.size || top.all { it.isDigit() }) return ranked
        if (low != "io" && (low in COMMON_SHORT_WORDS || isWord(low))) return ranked
        if (clusters.any { it.dotStrokes.isNotEmpty() }) return ranked
        if (clusters.minOf { it.bodyBox.height } < 0.7f * clusters.maxOf { it.bodyBox.height }) return ranked
        val digits = top.map { if (it.isDigit()) it else DIGIT_FOR_LETTER[it] ?: return ranked }.joinToString("")
        return if (digits in ranked) listOf(digits) + (ranked - digits) else ranked
    }

    /** True when two words are identical except at `u`↔`v` or `i`/`j`↔`l`/`1`/`|` positions. */
    fun isConfusablePair(a: String, b: String): Boolean {
        if (a.length != b.length || a.isEmpty()) return false
        val la = a.lowercase()
        val lb = b.lowercase()
        var diffs = 0
        for (i in la.indices) {
            val ca = la[i]
            val cb = lb[i]
            if (ca == cb) continue
            val uvPair = (ca == 'u' && cb == 'v') || (ca == 'v' && cb == 'u')
            val ilPair = (ca in "ij" && cb in "l1|") || (cb in "ij" && ca in "l1|")
            if (!uvPair && !ilPair) return false
            diffs++
        }
        return diffs > 0
    }

    /** Resamples a stroke uniformly by arc length so fast 240Hz vs sparse strokes compare identically. */
    fun resampleUniform(points: List<StrokePoint>, targetCount: Int): List<Pt> {
        if (points.size < 2 || targetCount < 2) {
            return points.map { Pt(it.x, it.y) }
        }
        val cumLen = FloatArray(points.size)
        var total = 0f
        for (i in 1 until points.size) {
            val d = hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
            total += d
            cumLen[i] = total
        }
        if (total < 1e-3f) return listOf(Pt(points.first().x, points.first().y))

        val out = ArrayList<Pt>(targetCount)
        val step = total / (targetCount - 1)
        var seg = 1
        out.add(Pt(points[0].x, points[0].y))
        for (k in 1 until targetCount - 1) {
            val targetD = k * step
            while (seg < cumLen.lastIndex && cumLen[seg] < targetD) seg++
            val prevD = cumLen[seg - 1]
            val segD = (cumLen[seg] - prevD).coerceAtLeast(1e-4f)
            val t = ((targetD - prevD) / segD).coerceIn(0f, 1f)
            val x = points[seg - 1].x + (points[seg].x - points[seg - 1].x) * t
            val y = points[seg - 1].y + (points[seg].y - points[seg - 1].y) * t
            out.add(Pt(x, y))
        }
        out.add(Pt(points.last().x, points.last().y))
        return out
    }
}
