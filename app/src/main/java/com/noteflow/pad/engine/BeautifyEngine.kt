package com.noteflow.pad.engine

import android.content.Context
import android.graphics.Paint
import android.graphics.Rect
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.ShapeItem
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.ui.theme.NoteFlowFonts
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

enum class ModelStatus {
    UNKNOWN, DOWNLOADING, READY, ERROR
}

/**
 * Upgraded Auto-Beautification Engine tuned specifically for fast, messy, slanted handwriting!
 *
 * Key accuracy upgrades over v1.1:
 *  1) Canonical scaling: normalizes line ink to ~140px height before feeding ML Kit
 *     so tiny chicken-scratch and giant hasty words hit ML Kit's sweet spot.
 *  2) Relative stroke timestamps starting at t=0 with clamped inter-stroke gaps (stops
 *     weird uptimeMillis / long pause distortion inside ML Kit's sequence model).
 *  3) Dual-pass recognition (raw + deskewed) when slanted > 5° and chooses the cleanest
 *     high-confidence candidate, penalizing stray symbol/digit noise inside words.
 *  4) Context-aware `preContext`: feeds the immediately preceding word on the same line
 *     into ML Kit's language model so sloppy cursive words get decoded in context!
 *  5) Slant-aware line grouping + relaxed single-stroke guard so `t`-crossbars, `i`-dots,
 *     and looping cursive words are NEVER accidentally dropped before recognition!
 *  6) Returns top `alternatives` so the user can tap any alternative guess in 1 click!
 */
class BeautifyEngine(private val context: Context) {
    private val modelManager = RemoteModelManager.getInstance()
    private val recognizers = ConcurrentHashMap<String, DigitalInkRecognizer>()
    private val _modelStatuses = MutableStateFlow<Map<String, ModelStatus>>(emptyMap())
    val modelStatuses: StateFlow<Map<String, ModelStatus>> = _modelStatuses

    fun statusFor(languageTag: String): ModelStatus =
        _modelStatuses.value[languageTag] ?: ModelStatus.UNKNOWN

    suspend fun ensureModelReady(languageTag: String): Boolean {
        if (recognizers.containsKey(languageTag) && statusFor(languageTag) == ModelStatus.READY) {
            return true
        }
        if (statusFor(languageTag) == ModelStatus.DOWNLOADING) {
            return false
        }
        updateStatus(languageTag, ModelStatus.DOWNLOADING)
        return try {
            val identifier = DigitalInkRecognitionModelIdentifier.fromLanguageTag(languageTag)
                ?: error("Unsupported handwriting language: $languageTag")
            val model = DigitalInkRecognitionModel.builder(identifier).build()
            val downloaded = modelManager.isModelDownloaded(model).await()
            if (!downloaded) {
                modelManager.download(model, DownloadConditions.Builder().build()).await()
            }
            val client = DigitalInkRecognition.getClient(
                DigitalInkRecognizerOptions.builder(model).setMaxResultCount(15).build()
            )
            recognizers[languageTag] = client
            updateStatus(languageTag, ModelStatus.READY)
            true
        } catch (_: Exception) {
            updateStatus(languageTag, ModelStatus.ERROR)
            false
        }
    }

    private fun updateStatus(tag: String, status: ModelStatus) {
        _modelStatuses.value = _modelStatuses.value.toMutableMap().apply { put(tag, status) }
    }

    data class BeautifyResult(
        val textItem: BeautifiedTextItem,
        val consumedStrokeIds: Set<String>,
        val replacedTextId: String? = null,
        val alternatives: List<String> = emptyList(),
    )

    data class SmartAttachment(
        val consumedStrokeIds: Set<String>,
        val addedShape: ShapeItem,
        val updatedText: BeautifiedTextItem? = null,
        val updatedStrokes: List<InkStroke> = emptyList(),
        val banner: String,
    )

    data class SmartRecognizeOutput(
        val textReplacements: List<BeautifyResult> = emptyList(),
        val attachments: List<SmartAttachment> = emptyList(),
    )

    suspend fun recognizeAndBuildReplacements(
        pendingStrokes: List<InkStroke>,
        existingTexts: List<BeautifiedTextItem>,
        languageTag: String,
        fontId: String,
        template: PaperTemplate,
    ): List<BeautifyResult> = recognizeAndBuildSmartContent(
        pendingStrokes = pendingStrokes,
        existingTexts = existingTexts,
        existingShapes = emptyList(),
        languageTag = languageTag,
        fontId = fontId,
        template = template,
    ).textReplacements

    suspend fun recognizeAndBuildSmartContent(
        pendingStrokes: List<InkStroke>,
        existingTexts: List<BeautifiedTextItem>,
        existingShapes: List<ShapeItem>,
        languageTag: String,
        fontId: String,
        template: PaperTemplate,
        existingCanvasStrokes: List<InkStroke> = emptyList(),
    ): SmartRecognizeOutput {
        if (pendingStrokes.isEmpty()) return SmartRecognizeOutput()
        val inkOnly = pendingStrokes.filter { it.tool != "HIGHLIGHTER" && it.points.isNotEmpty() }
        if (inkOnly.isEmpty()) return SmartRecognizeOutput()

        val attachments = mutableListOf<SmartAttachment>()
        val consumedByAttachments = mutableSetOf<String>()

        // 1. Check if the whole pending gesture is a drawn connector ARROW linking Shape A -> Shape B!
        val drawnArrow = DiagramLogic.detectDrawnArrowConnection(inkOnly, existingShapes)
        if (drawnArrow != null) {
            val (fromShape, toShape) = drawnArrow
            val firstStroke = inkOnly.first()
            val connector = DiagramLogic.makeConnectorArrow(
                fromShape = fromShape,
                toShape = toShape,
                colorArgb = firstStroke.colorArgb,
                strokeWidth = firstStroke.width.coerceIn(3f, 5.5f),
                alpha = firstStroke.alpha,
            )
            attachments.add(
                SmartAttachment(
                    consumedStrokeIds = inkOnly.map { it.id }.toSet(),
                    addedShape = connector,
                    banner = "Connected with arrow · move either shape!",
                )
            )
            return SmartRecognizeOutput(attachments = attachments)
        }

        val lines = groupIntoLinesSlantAware(inkOnly)
        val results = mutableListOf<BeautifyResult>()
        val usedReplaceIds = mutableSetOf<String>()
        val mutableTexts = existingTexts.toMutableList()
        val mutableCanvasStrokes = existingCanvasStrokes.toMutableList()
        val assignedGroupIds = mutableMapOf<String, String>()
        var modelReadyChecked = false
        var recognizer: DigitalInkRecognizer? = null

        fun buildContainerAttachment(
            shapeStrokes: List<InkStroke>,
            union: FloatRect,
            batchOtherStrokes: List<InkStroke>,
        ): SmartAttachment? {
            if (union.isEmpty || union.width < 52f || union.height < 36f) return null
            val shapeIds = shapeStrokes.map { it.id }.toSet()
            val kind = DiagramLogic.detectCircleOrRectangle(shapeStrokes, union)
            val first = shapeStrokes.first()
            val probeShape = ShapeItem(
                kind = kind.id,
                left = union.left,
                top = union.top,
                right = union.right,
                bottom = union.bottom,
                strokeColorArgb = first.colorArgb,
                strokeWidth = first.width.coerceIn(3f, 5.5f),
                alpha = first.alpha,
            )
            val targetWord = findWrappedText(union, mutableTexts)
            val wrappedExisting = DiagramLogic.findWrappedStrokesForShape(probeShape, mutableCanvasStrokes, excludeIds = shapeIds)
            val wrappedInBatch = if (targetWord == null && wrappedExisting.isEmpty()) {
                val cand = DiagramLogic.findWrappedStrokesForShape(probeShape, batchOtherStrokes, excludeIds = shapeIds)
                if (cand.size >= 2) cand else emptyList()
            } else {
                DiagramLogic.findWrappedStrokesForShape(probeShape, batchOtherStrokes, excludeIds = shapeIds)
            }
            val wrappedAllStrokes = wrappedExisting + wrappedInBatch
            if (targetWord == null && wrappedAllStrokes.isEmpty()) return null

            val gId = targetWord?.groupId
                ?: wrappedAllStrokes.firstNotNullOfOrNull { assignedGroupIds[it.id] ?: it.groupId }
                ?: DiagramLogic.newGroupId()
            val shape = probeShape.copy(groupId = gId)
            val updatedWord = targetWord?.copy(groupId = gId)
            if (updatedWord != null) {
                val tIdx = mutableTexts.indexOfFirst { it.id == targetWord.id }
                if (tIdx >= 0) mutableTexts[tIdx] = updatedWord
            }
            val updatedExisting = wrappedExisting.map { st ->
                val u = st.copy(groupId = gId)
                val sIdx = mutableCanvasStrokes.indexOfFirst { it.id == st.id }
                if (sIdx >= 0) mutableCanvasStrokes[sIdx] = u
                assignedGroupIds[st.id] = gId
                u
            }
            wrappedInBatch.forEach { st -> assignedGroupIds[st.id] = gId }
            val shapeLabel = if (kind == ShapeKind.CIRCLE) "circle" else "frame"
            val bannerText = when {
                targetWord != null -> "Attached $shapeLabel to \"${targetWord.text.take(16)}\""
                else -> "Attached $shapeLabel to ${wrappedAllStrokes.size} stroke(s)"
            }
            consumedByAttachments.addAll(shapeIds)
            return SmartAttachment(
                consumedStrokeIds = shapeIds,
                addedShape = shape,
                updatedText = updatedWord,
                updatedStrokes = updatedExisting,
                banner = bannerText,
            )
        }

        for (lineStrokesRaw in lines) {
            // 2. Check FIRST for 2-4 stroke rectangle drawn around an existing word OR normal canvas ink
            // so individual L-shapes NEVER attach separately as 2 overlapping shapes!
            val remainingRaw = lineStrokesRaw.filterNot { it.id in consumedByAttachments }
            if (isMultiStrokeEnclosingBox(remainingRaw, mutableTexts, mutableCanvasStrokes)) {
                val union = FloatRect.unionAll(remainingRaw.map { it.rawBounds() })
                buildContainerAttachment(remainingRaw, union, emptyList())?.let { attachments.add(it) }
                continue
            }

            // 3. Check for single-stroke CLOSED (or mostly closed) square/rectangle/circle wrapping an existing word OR normal canvas ink
            for (st in remainingRaw) {
                if (st.id in consumedByAttachments || st.points.size < 4) continue
                val b = st.rawBounds()
                if (b.width < 52f || b.height < 36f) continue
                val diag = hypot(b.width, b.height).coerceAtLeast(1f)
                val startEndDist = hypot(st.points.last().x - st.points.first().x, st.points.last().y - st.points.first().y)
                if (startEndDist <= diag * 0.58f && perimeterPointRatio(listOf(st), b, edgeTolRatio = 0.22f) >= 0.72f) {
                    val others = remainingRaw.filter { it.id != st.id && it.id !in consumedByAttachments }
                    buildContainerAttachment(listOf(st), b, others)?.let { attachments.add(it) }
                }
            }

            val afterSingleAttach = lineStrokesRaw.filterNot { it.id in consumedByAttachments }
            val lineStrokes = afterSingleAttach.filterNot { isStandaloneDiagramStroke(it, lineStrokesRaw, mutableTexts) }
            if (lineStrokes.isEmpty()) continue

            if (isMultiStrokeEnclosingBox(lineStrokes, mutableTexts, mutableCanvasStrokes)) {
                val union = FloatRect.unionAll(lineStrokes.map { it.rawBounds() })
                buildContainerAttachment(lineStrokes, union, emptyList())?.let { attachments.add(it) }
                continue
            }

            if (!modelReadyChecked) {
                modelReadyChecked = true
                if (!ensureModelReady(languageTag)) return SmartRecognizeOutput(attachments = attachments)
                recognizer = recognizers[languageTag] ?: return SmartRecognizeOutput(attachments = attachments)
            }
            val activeRecognizer = recognizer ?: continue

            val pendingIds = pendingStrokes.map { it.id }.toSet()
            val lineBox = FloatRect.unionAll(lineStrokes.map { it.rawBounds() })
            if (lineBox.isEmpty || (lineBox.width < 10f && lineBox.height < 14f)) continue

            val estRawH = lineBox.height.coerceAtLeast(20f)
            val roughBaselineY = lineBox.centerY + estRawH * 0.28f

            // Find an existing beautified word right next to this ink on the same baseline
            val refVertTol = if (template == PaperTemplate.LINED) PageRenderer.RULED_SPACING * 1.15f else maxOf(estRawH, 60f) * 1.05f
            val continuationTarget = existingTexts.firstOrNull { existing ->
                existing.id !in usedReplaceIds &&
                    existing.colorArgb == lineStrokes.first().colorArgb &&
                    existing.fontId == fontId &&
                    abs(existing.baselineY - roughBaselineY) < maxOf(existing.fontSize, refVertTol) &&
                    (lineBox.left - existing.inkRightX) in (-existing.fontSize * 1.4f)..(existing.fontSize * 5.0f)
            } ?: results.lastOrNull()?.textItem?.takeIf { existing ->
                existing.id !in usedReplaceIds &&
                    existing.colorArgb == lineStrokes.first().colorArgb &&
                    abs(existing.baselineY - roughBaselineY) < maxOf(existing.fontSize, refVertTol) &&
                    (lineBox.left - existing.inkRightX) in (-existing.fontSize * 1.4f)..(existing.fontSize * 5.0f)
            }

            // If this looks like a finishing letter / tail / dot / crossbar for a recent word
            // (e.g. "o" written right after "hell"!), re-recognize ALL strokes together as ONE word!
            val gapToPrev = if (continuationTarget != null) lineBox.left - continuationTarget.inkRightX else Float.MAX_VALUE
            val canReMergeWholeWord = continuationTarget != null &&
                continuationTarget.sourceStrokes.isNotEmpty() &&
                gapToPrev < maxOf(continuationTarget.inkHeight, estRawH) * 1.15f &&
                (lineStrokes.size <= 3 || gapToPrev < 18f) &&
                (System.currentTimeMillis() - continuationTarget.createdAt) < 12_000L

            if (canReMergeWholeWord) {
                val mergedStrokes = (continuationTarget.sourceStrokes + lineStrokes).sortedBy { it.createdAt }
                val mergedBox = FloatRect.unionAll(mergedStrokes.map { it.rawBounds() })
                val mergedTilt = estimateBaselineSlantAngle(mergedStrokes)
                val mergedRanked = recognizeBestCandidates(activeRecognizer, mergedStrokes, mergedTilt, "")
                val mergedText = mergedRanked.firstOrNull()?.takeIf { it.isNotBlank() }
                if (mergedText != null) {
                    val mergedH = estimateDeskewedHeight(mergedStrokes, mergedTilt).coerceAtLeast(20f)
                    val mergedSize = continuationTarget.fontSize
                    val mergedBaseline = continuationTarget.baselineY
                    usedReplaceIds.add(continuationTarget.id)
                    results.add(
                        BeautifyResult(
                            textItem = continuationTarget.copy(
                                text = mergedText,
                                x = mergedBox.left,
                                baselineY = mergedBaseline,
                                fontSize = mergedSize,
                                sourceStrokes = mergedStrokes,
                                inkRightX = mergedBox.right,
                                inkHeight = mergedH,
                                createdAt = System.currentTimeMillis(),
                            ),
                            consumedStrokeIds = pendingIds.intersect(lineStrokes.map { it.id }.toSet()),
                            replacedTextId = continuationTarget.id,
                            alternatives = mergedRanked.drop(1).take(3),
                        )
                    )
                    continue
                }
            }

            val tiltRad = estimateBaselineSlantAngle(lineStrokes)
            val estDeskewH = estimateDeskewedHeight(lineStrokes, tiltRad).coerceAtLeast(20f)
            val preContext = continuationTarget?.text?.takeLast(32)?.trim().orEmpty()

            // Dual-pass recognition for slanted / messy handwriting: compare deskewed vs raw!
            val ranked = recognizeBestCandidates(activeRecognizer, lineStrokes, tiltRad, preContext)
            if (ranked.isEmpty()) continue
            val cleanText = ranked.first()
            if (cleanText.isBlank()) continue
            if (cleanText.length == 1 && cleanText[0] in charArrayOf('-', '_', '.', ',', '|', '/', '\\', '~', '—', '*')) {
                continue
            }

            val primaryStroke = lineStrokes.first()
            val nearbyAnchor = existingTexts
                .filter { it.fontId == fontId && it.colorArgb == primaryStroke.colorArgb && abs(it.baselineY - roughBaselineY) < 420f }
                .minByOrNull { abs(it.baselineY - roughBaselineY) }
                ?: results.lastOrNull()?.textItem?.takeIf { it.fontId == fontId && it.colorArgb == primaryStroke.colorArgb }

            val rawFontSize = estimateFontSize(
                text = cleanText,
                inkHeight = estDeskewH,
                fontId = fontId,
                ruled = template == PaperTemplate.LINED,
            )
            // Keep body text uniform across words & lines (eliminates big/small jumps between
            // short words like "ts more" and descender words like "promising"!).
            val fontSize = when {
                continuationTarget != null -> continuationTarget.fontSize
                template == PaperTemplate.LINED && estDeskewH <= RULED_NORMAL_MAX_HEIGHT -> rawFontSize
                nearbyAnchor != null && rawFontSize in (nearbyAnchor.fontSize * 0.55f)..(nearbyAnchor.fontSize * 1.85f) ->
                    nearbyAnchor.fontSize
                else -> rawFontSize
            }

            val baselineY = computeBaselineY(
                text = cleanText,
                inkBox = lineBox,
                inkHeight = estDeskewH,
                fontSize = fontSize,
                fontId = fontId,
                ruled = template == PaperTemplate.LINED,
            )

            if (continuationTarget != null) {
                val gap = lineBox.left - continuationTarget.inkRightX
                val refHeight = maxOf(estDeskewH, continuationTarget.inkHeight)
                val needsSpace = gap > refHeight * 0.22f || gap > continuationTarget.fontSize * 0.18f
                val sep = if (needsSpace) " " else ""
                val joined = continuationTarget.text + sep + cleanText
                val altJoined = ranked.drop(1).take(3).map { continuationTarget.text + sep + it }
                usedReplaceIds.add(continuationTarget.id)
                val inheritedGroupId = continuationTarget.groupId
                    ?: lineStrokes.firstNotNullOfOrNull { assignedGroupIds[it.id] ?: it.groupId }
                val updated = continuationTarget.copy(
                    text = joined,
                    sourceStrokes = continuationTarget.sourceStrokes + lineStrokes,
                    inkRightX = maxOf(continuationTarget.inkRightX, lineBox.right),
                    inkHeight = refHeight,
                    groupId = inheritedGroupId,
                    createdAt = System.currentTimeMillis(),
                )
                results.add(
                    BeautifyResult(
                        textItem = updated,
                        consumedStrokeIds = lineStrokes.map { it.id }.toSet(),
                        replacedTextId = continuationTarget.id,
                        alternatives = altJoined,
                    )
                )
            } else {
                val inheritedGroupId = lineStrokes.firstNotNullOfOrNull { assignedGroupIds[it.id] ?: it.groupId }
                val item = BeautifiedTextItem(
                    text = cleanText,
                    x = lineBox.left,
                    baselineY = baselineY,
                    fontSize = fontSize,
                    colorArgb = primaryStroke.colorArgb,
                    alpha = if (primaryStroke.alpha < 0.7f) 1f else primaryStroke.alpha,
                    fontId = fontId,
                    sourceStrokes = lineStrokes,
                    inkRightX = lineBox.right,
                    inkHeight = estDeskewH,
                    groupId = inheritedGroupId,
                )
                results.add(
                    BeautifyResult(
                        textItem = item,
                        consumedStrokeIds = lineStrokes.map { it.id }.toSet(),
                        alternatives = ranked.drop(1).take(3),
                    )
                )
            }
        }

        return SmartRecognizeOutput(textReplacements = results, attachments = attachments)
    }

    private enum class RecognitionPassMode {
        CANONICAL_GENEROUS_AREA,
        RAW_UNCONSTRAINED,
        ITALIC_SHEAR_DESKEW,
    }

    private suspend fun recognizeBestCandidates(
        recognizer: DigitalInkRecognizer,
        strokes: List<InkStroke>,
        tiltRad: Double,
        preContext: String,
    ): List<String> {
        val clusters = HandwritingDisambiguator.clusterIntoGlyphs(strokes)
        val shearFactor = HandwritingDisambiguator.estimateItalicShearFactor(strokes)

        val passSpecs = mutableListOf<Triple<RecognitionPassMode, Double, Float>>()
        // Pass 1: Deskewed canonical scaling with generous WritingArea headroom (avoids cramping `i`-dots -> `l`!)
        passSpecs.add(Triple(RecognitionPassMode.CANONICAL_GENEROUS_AREA, tiltRad, 1.0f))
        // Pass 2: Raw natural Focus Pen proportions & exact relative timestamps, NO tight WritingArea constraint
        passSpecs.add(Triple(RecognitionPassMode.RAW_UNCONSTRAINED, 0.0, 0.96f))
        // Pass 3: Italic shear straightening pass when individual letter stems visibly lean forward/backward
        if (kotlin.math.abs(shearFactor) >= 0.13f) {
            passSpecs.add(Triple(RecognitionPassMode.ITALIC_SHEAR_DESKEW, 0.0, 0.92f))
        }

        // Reciprocal Rank Fusion (higher score = better!) avoids broken cross-model `abs(score)` sign assumptions
        val rrfScores = LinkedHashMap<String, Float>()
        for ((mode, angle, weight) in passSpecs) {
            val useShear = if (mode == RecognitionPassMode.ITALIC_SHEAR_DESKEW) shearFactor else 0f
            val useGenerousArea = mode != RecognitionPassMode.RAW_UNCONSTRAINED
            val canonicalScale = mode != RecognitionPassMode.RAW_UNCONSTRAINED
            val candidates = runSinglePass(
                recognizer = recognizer,
                strokes = strokes,
                tiltRad = angle,
                preContext = preContext,
                shearFactor = useShear,
                canonicalHeight = canonicalScale,
                useWritingArea = useGenerousArea,
            )
            candidates.forEachIndexed { idx, raw ->
                val clean = normalizeCandidateText(raw)
                if (clean.isBlank()) return@forEachIndexed
                var vote = weight / (2.5f + idx)
                if (mode == RecognitionPassMode.CANONICAL_GENEROUS_AREA && kotlin.math.abs(tiltRad) > 0.14) {
                    vote *= 1.08f
                }
                rrfScores[clean] = (rrfScores[clean] ?: 0f) + vote
            }
        }

        // Subtract mild noise penalty cleanly inside RRF space
        for (key in rrfScores.keys.toList()) {
            rrfScores[key] = (rrfScores[key] ?: 0f) - noisePenalty(key) * 0.12f
        }

        // Differential geometric (`u`/`v` bowl & `i`/`l` dot/height) + short-word lexicon reranking
        val initialRanked = HandwritingDisambiguator.rerankCandidates(rrfScores, clusters)

        // Pass 4 (Fallback): Per-character cluster recognition ONLY when top guess is a short
        // suspect token (e.g. "vl", "v1", "ul", "ln", "vv") and strokes split cleanly into 2..3 glyphs!
        val topGuess = initialRanked.firstOrNull().orEmpty()
        if (clusters.size in 2..3 && HandwritingDisambiguator.isSuspectShortToken(topGuess)) {
            val perClusterGuesses = mutableListOf<List<Pair<String, Float>>>()
            var ok = true
            for (cluster in clusters) {
                val cRaw = runSinglePass(
                    recognizer = recognizer,
                    strokes = cluster.allStrokes,
                    tiltRad = 0.0,
                    preContext = "",
                    shearFactor = shearFactor,
                    canonicalHeight = true,
                    useWritingArea = true,
                )
                val singleMap = LinkedHashMap<String, Float>()
                cRaw.forEachIndexed { idx, raw ->
                    val ch = normalizeCandidateText(raw)
                    if (ch.length == 1 && ch[0].isLetterOrDigit()) {
                        singleMap[ch] = (singleMap[ch] ?: 0f) + (1f / (2.0f + idx))
                    }
                }
                if (singleMap.isEmpty()) {
                    ok = false
                    break
                }
                val rerankedChar = HandwritingDisambiguator.rerankCandidates(singleMap, listOf(cluster))
                perClusterGuesses.add(rerankedChar.take(3).map { c -> c to (singleMap[c] ?: 0.1f) })
            }
            if (ok && perClusterGuesses.size == clusters.size) {
                val combos = mutableListOf("" to 0f)
                for (choices in perClusterGuesses) {
                    val next = mutableListOf<Pair<String, Float>>()
                    for ((prefix, pScore) in combos) {
                        for ((ch, cScore) in choices) {
                            next.add((prefix + ch.lowercase()) to (pScore + cScore))
                        }
                    }
                    combos.clear()
                    combos.addAll(next.sortedByDescending { it.second }.take(9))
                }
                for ((word, cScore) in combos) {
                    val normalized = if (topGuess.all { it.isUpperCase() }) word.uppercase() else word
                    // Gentle injection weight so geometry + lexicon decide ties cleanly
                    rrfScores[normalized] = (rrfScores[normalized] ?: 0f) + (cScore * 0.24f)
                }
                return HandwritingDisambiguator.rerankCandidates(rrfScores, clusters).take(5)
            }
        }

        return initialRanked.take(5)
    }

    private suspend fun runSinglePass(
        recognizer: DigitalInkRecognizer,
        strokes: List<InkStroke>,
        tiltRad: Double,
        preContext: String,
        shearFactor: Float = 0f,
        canonicalHeight: Boolean = true,
        useWritingArea: Boolean = true,
    ): List<String> {
        val box = FloatRect.unionAll(strokes.map { it.rawBounds() })
        val cx = box.centerX
        val cy = box.centerY
        val cosA = cos(-tiltRad)
        val sinA = sin(-tiltRad)

        // Sort strokes by genuine Focus Pen timestamp order (with createdAt tiebreak)
        val ordered = strokes.sortedWith(compareBy({ it.points.firstOrNull()?.t ?: Long.MAX_VALUE }, { it.createdAt }))
        var relTime = 0L
        var lastRawT = ordered.firstOrNull()?.points?.firstOrNull()?.t ?: 0L

        data class TempPt(val x: Float, val y: Float, val t: Long)
        val transformed = mutableListOf<List<TempPt>>()

        for (s in ordered) {
            if (s.points.isEmpty()) continue
            val pts = mutableListOf<TempPt>()
            for ((pIdx, p) in s.points.withIndex()) {
                val rawDelta = (p.t - lastRawT).coerceIn(0L, 1800L)
                // Preserve real Focus Pen 240Hz intra-stroke timing (>= 1ms monotonic) so rounded `u`
                // velocities aren't distorted into slow sharp `v` pauses!
                relTime += if (pIdx == 0) {
                    rawDelta.coerceIn(25L, 450L)
                } else {
                    rawDelta.coerceIn(1L, 220L)
                }
                lastRawT = p.t
                val dx = p.x - cx
                val dy = p.y - cy
                val shearedX = dx + shearFactor * dy
                val rx = (shearedX * cosA - dy * sinA + cx).toFloat()
                val ry = (shearedX * sinA + dy * cosA + cy).toFloat()
                pts.add(TempPt(rx, ry, relTime))
            }
            // Distance-preserving light simplification only for ultra-dense strokes
            // (never blindly drop odd points that may be the bottom of a `u` or corner of a `v`!)
            val cleaned = if (pts.size > 180) {
                val kept = ArrayList<TempPt>(pts.size / 2 + 2)
                kept.add(pts.first())
                var last = pts.first()
                for (i in 1 until pts.lastIndex) {
                    val cur = pts[i]
                    if (hypot(cur.x - last.x, cur.y - last.y) >= 1.8f) {
                        kept.add(cur)
                        last = cur
                    }
                }
                kept.add(pts.last())
                kept
            } else pts
            transformed.add(cleaned)
        }

        if (transformed.isEmpty()) return emptyList()

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (pts in transformed) {
            for (pt in pts) {
                if (pt.x < minX) minX = pt.x
                if (pt.y < minY) minY = pt.y
                if (pt.x > maxX) maxX = pt.x
                if (pt.y > maxY) maxY = pt.y
            }
        }

        val rawH = (maxY - minY).coerceAtLeast(18f)
        val rawW = (maxX - minX).coerceAtLeast(18f)
        val scale = if (canonicalHeight) {
            (140f / rawH).coerceIn(0.45f, 3.2f)
        } else {
            // Preserve natural stylus scale unless ink is extremely tiny or giant
            when {
                rawH < 32f -> (80f / rawH).coerceAtMost(3.0f)
                rawH > 420f -> 300f / rawH
                else -> 1.0f
            }
        }

        val padX = if (useWritingArea) maxOf(rawH * scale * 0.35f, 36f) else 0f
        val padY = if (useWritingArea) rawH * scale * 0.55f else 0f

        val inkBuilder = Ink.builder()
        for (pts in transformed) {
            val sb = Ink.Stroke.builder()
            for (pt in pts) {
                sb.addPoint(Ink.Point.create((pt.x - minX) * scale + padX, (pt.y - minY) * scale + padY, pt.t))
            }
            // Single-point dots (like on `i` / `j`) need a tiny second point so ML Kit registers them cleanly
            if (pts.size == 1) {
                val only = pts.first()
                sb.addPoint(
                    Ink.Point.create(
                        (only.x - minX) * scale + padX + 0.6f,
                        (only.y - minY) * scale + padY + 0.6f,
                        only.t + 12L,
                    )
                )
            }
            inkBuilder.addStroke(sb.build())
        }

        val ctxBuilder = RecognitionContext.builder().setPreContext(preContext)
        if (useWritingArea) {
            // Generous line-height headroom so short x-height words + `i`-dots don't clip into ascender `l`!
            val areaW = (rawW * scale + padX * 2f).coerceAtLeast(180f)
            val areaH = (rawH * scale + padY * 2f).coerceAtLeast(220f)
            ctxBuilder.setWritingArea(WritingArea(areaW, areaH))
        }

        return try {
            val result = recognizer.recognize(inkBuilder.build(), ctxBuilder.build()).await()
            result.candidates.map { it.text }
        } catch (e: Exception) {
            android.util.Log.w("BeautifyEngine", "recognize failed", e)
            emptyList()
        }
    }

    private fun normalizeCandidateText(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ")

    /**
     * Penalizes garbled non-word symbol/punctuation soup common on messy cursive strokes.
     */
    private fun noisePenalty(text: String): Float {
        var p = 0f
        for (ch in text) {
            if (ch in charArrayOf('|', '_', '~', '`', '^', '{', '}', '[', ']', '\\', '<', '>', '§')) {
                p += 1.6f
            }
        }
        // Mixed digit inside a pure lowercase word (e.g. "l1ke", "d0ing") is usually sloppy ink confusion
        for (word in text.split(" ")) {
            val hasLetter = word.any { it.isLetter() }
            val hasDigit = word.any { it.isDigit() }
            if (hasLetter && hasDigit && word.length <= 7) p += 0.9f
        }
        return p
    }

    /**
     * Estimates writing slant from the BOTTOM baseline of strokes (NOT centerY!).
     * Using centerY caused flat words like "hello" (tall 'h'/'l' vs short 'e'/'o')
     * to appear falsely tilted downward and drop the trailing 'o' -> "hell"!
     */
    private fun estimateBaselineSlantAngle(strokes: List<InkStroke>): Double {
        if (strokes.size < 4) return 0.0
        val boxes = strokes.map { it.rawBounds() }.filter { !it.isEmpty }
        if (boxes.size < 4) return 0.0
        val widthSpan = boxes.maxOf { it.right } - boxes.minOf { it.left }
        if (widthSpan < 140f) return 0.0
        val xs = boxes.map { it.centerX.toDouble() }
        val ys = boxes.map { it.bottom.toDouble() }
        val meanX = xs.average()
        val meanY = ys.average()
        var num = 0.0
        var den = 0.0
        for (i in xs.indices) {
            val dx = xs[i] - meanX
            num += dx * (ys[i] - meanY)
            den += dx * dx
        }
        if (den < 2400.0) return 0.0
        val slope = num / den
        val maxRad = 34.0 * PI / 180.0
        val angle = atan(slope).coerceIn(-maxRad, maxRad)
        return if (abs(angle) < 0.08) 0.0 else angle
    }

    private fun estimateDeskewedHeight(strokes: List<InkStroke>, tiltRad: Double): Float {
        val box = FloatRect.unionAll(strokes.map { it.rawBounds() })
        val cx = box.centerX
        val cy = box.centerY
        val cosA = cos(-tiltRad)
        val sinA = sin(-tiltRad)
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (s in strokes) {
            for (p in s.points) {
                val ry = ((p.x - cx) * sinA + (p.y - cy) * cosA + cy).toFloat()
                if (ry < minY) minY = ry
                if (ry > maxY) maxY = ry
            }
        }
        return if (minY.isFinite()) (maxY - minY).coerceAtLeast(18f) else box.height
    }

    companion object {
        // Upper bound for normal 1-2 line handwriting on ruled tablet paper (no cliff at 95px!)
        private const val RULED_NORMAL_MAX_HEIGHT = 165f
    }

    /** Computes a consistent, natural font size per typeface calibrated to 1 ruled row (56f). */
    private fun ruledUniformFontSize(fontId: String): Float {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = NoteFlowFonts.androidTypeface(context, fontId)
            textSize = 100f
        }
        val r = Rect()
        paint.getTextBounds("H", 0, 1, r)
        val capRatio = (r.height().coerceAtLeast(36) / 100f)
        // Target ~31px cap height inside 56px ruled line spacing — crisp, uniform across all fonts!
        return (31f / capRatio).coerceIn(38f, 56f)
    }

    private fun estimateFontSize(
        text: String,
        inkHeight: Float,
        fontId: String,
        ruled: Boolean,
    ): Float {
        if (ruled) {
            val base = ruledUniformFontSize(fontId)
            // Zero discontinuous jump! All normal handwriting uses one clean ruled-line size;
            // only unmistakably giant headings (>165px tall) smoothly scale up from `base`.
            if (inkHeight <= RULED_NORMAL_MAX_HEIGHT) return base
            return (base + (inkHeight - RULED_NORMAL_MAX_HEIGHT) * 0.42f).coerceIn(base, 108f)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = NoteFlowFonts.androidTypeface(context, fontId)
            textSize = 100f
        }
        val r = Rect()
        paint.getTextBounds("Hg", 0, 2, r)
        val glyphRatio = (r.height().coerceAtLeast(45) / 100f)
        val rawSize = (inkHeight / glyphRatio) * 0.78f
        return rawSize.coerceIn(34f, 96f)
    }

    private fun computeBaselineY(
        text: String,
        inkBox: FloatRect,
        inkHeight: Float,
        fontSize: Float,
        fontId: String,
        ruled: Boolean,
    ): Float {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = NoteFlowFonts.androidTypeface(context, fontId)
            textSize = fontSize
        }
        val r = Rect()
        val ref = text.ifBlank { "H" }
        paint.getTextBounds(ref, 0, ref.length, r)
        val midY = inkBox.centerY
        val glyphMidOffset = (r.top + r.bottom) * 0.5f
        val centeredBaseline = midY - glyphMidOffset
        if (ruled && inkHeight <= RULED_NORMAL_MAX_HEIGHT) {
            val spacing = PageRenderer.RULED_SPACING
            val snapped = (centeredBaseline / spacing).roundToInt() * spacing - 6f
            // Never float above the first visible ruled line (`RULED_SPACING * 2f`)
            return snapped.coerceAtLeast(spacing * 2f - 6f)
        }
        return centeredBaseline
    }

    /**
     * Slant-aware line grouper: joins strokes in the same slanted sentence by comparing
     * against the NEAREST stroke in the line (not the global average centerY!), plus
     * keeps `i`-dots and `t`-crossbars attached cleanly!
     */
    private fun groupIntoLinesSlantAware(strokes: List<InkStroke>): List<List<InkStroke>> {
        if (strokes.size <= 1) return listOf(strokes)
        val sorted = strokes.sortedBy { it.rawBounds().left }
        val lines = mutableListOf<MutableList<InkStroke>>()

        for (stroke in sorted) {
            val sb = stroke.rawBounds()
            var bestLineIdx = -1
            var bestDist = Float.MAX_VALUE

            lines.forEachIndexed { idx, line ->
                // Check proximity against the rightmost / nearest strokes in that line
                val nearest = line.minByOrNull { abs(it.rawBounds().centerX - sb.centerX) } ?: return@forEachIndexed
                val nb = nearest.rawBounds()
                val refH = maxOf(nb.height, sb.height, 56f)
                val horizGap = maxOf(sb.left - nb.right, nb.left - sb.right, 0f)
                val vertDist = abs(sb.centerY - nb.centerY)
                val isSmallDotOrCross = sb.width < refH * 1.4f && sb.height < refH * 0.45f
                val maxVert = if (isSmallDotOrCross) refH * 1.45f else refH * 0.95f
                val maxHoriz = refH * 4.2f
                if (horizGap < maxHoriz && vertDist < maxVert) {
                    val score = vertDist + horizGap * 0.35f
                    if (score < bestDist) {
                        bestDist = score
                        bestLineIdx = idx
                    }
                }
            }

            if (bestLineIdx >= 0) {
                lines[bestLineIdx].add(stroke)
            } else {
                lines.add(mutableListOf(stroke))
            }
        }
        return lines.map { line -> line.sortedBy { it.createdAt } }
    }

    /**
     * Checks what fraction of stroke points sit near the outer 4 perimeter edges of `box`.
     * Squares, rectangles, and frames drawn around words score >= 0.78; handwritten letters
     * (like 'D' or 'O') or strikethroughs score much lower.
     */
    private fun perimeterPointRatio(strokes: List<InkStroke>, box: FloatRect, edgeTolRatio: Float = 0.20f): Float {
        if (box.isEmpty || box.width <= 1f || box.height <= 1f) return 0f
        val tolX = box.width * edgeTolRatio
        val tolY = box.height * edgeTolRatio
        var total = 0
        var onEdge = 0
        for (s in strokes) {
            for (p in s.points) {
                total++
                val nearEdge = (p.x - box.left) <= tolX || (box.right - p.x) <= tolX ||
                    (p.y - box.top) <= tolY || (box.bottom - p.y) <= tolY
                if (nearEdge) onEdge++
            }
        }
        return if (total == 0) 0f else onEdge.toFloat() / total.toFloat()
    }

    private fun findWrappedText(box: FloatRect, existingTexts: List<BeautifiedTextItem>): BeautifiedTextItem? {
        if (box.isEmpty || box.width < 52f || box.height < 36f) return null
        return existingTexts.firstOrNull { item ->
            val right = maxOf(item.inkRightX, item.x + maxOf(item.fontSize * 0.8f, item.text.length * item.fontSize * 0.42f))
            val tTop = item.baselineY - item.fontSize * 0.92f
            val tBottom = item.baselineY + item.fontSize * 0.32f
            val tCx = (item.x + right) * 0.5f
            val tCy = (tTop + tBottom) * 0.5f
            box.contains(tCx, tCy) &&
                box.height >= item.fontSize * 0.85f &&
                box.width >= (right - item.x) * 0.55f
        }
    }

    private fun wrapsExistingText(box: FloatRect, existingTexts: List<BeautifiedTextItem>): Boolean =
        findWrappedText(box, existingTexts) != null

    /**
     * Detects a box/rectangle drawn using 2-4 separate wall strokes (e.g., L-shape + L-shape or 4 sides)
     * around an existing beautified word — requires long spanning walls so normal multi-letter words
     * written near existing text are NEVER mistakenly skipped!
     */
    private fun isMultiStrokeEnclosingBox(
        strokes: List<InkStroke>,
        existingTexts: List<BeautifiedTextItem>,
        existingCanvasStrokes: List<InkStroke> = emptyList(),
    ): Boolean {
        if (strokes.size !in 2..4) return false
        val union = FloatRect.unionAll(strokes.map { it.rawBounds() })
        if (union.isEmpty || union.width < 52f || union.height < 36f) return false
        val probe = ShapeItem(
            kind = ShapeKind.RECTANGLE.id,
            left = union.left,
            top = union.top,
            right = union.right,
            bottom = union.bottom,
        )
        val wrapsText = wrapsExistingText(union, existingTexts)
        val wrapsInk = !wrapsText && DiagramLogic.findWrappedStrokesForShape(
            probe,
            existingCanvasStrokes,
            excludeIds = strokes.map { it.id }.toSet(),
        ).isNotEmpty()
        if (!wrapsText && !wrapsInk) return false
        val longWallCount = strokes.count { s ->
            val sb = s.rawBounds()
            sb.width >= union.width * 0.55f || sb.height >= union.height * 0.65f
        }
        if (longWallCount < 2) return false
        return perimeterPointRatio(strokes, union, edgeTolRatio = 0.16f) >= 0.85f
    }

    /**
     * Skips strokes that are unmistakably standalone underlines, vertical dividers,
     * OR squares/rectangles/circles drawn around words (preventing boxes from becoming "D" or "O")!
     */
    private fun isStandaloneDiagramStroke(
        stroke: InkStroke,
        lineStrokes: List<InkStroke>,
        existingTexts: List<BeautifiedTextItem>,
    ): Boolean {
        val pts = stroke.points
        if (pts.size < 2) return false
        val b = stroke.rawBounds()

        // Case A: Single-stroke square/rectangle/circle drawn AROUND an existing beautified word
        if (wrapsExistingText(b, existingTexts) && perimeterPointRatio(listOf(stroke), b, edgeTolRatio = 0.22f) >= 0.72f) {
            return true
        }

        // Case B: Single-stroke box/circle drawn around >= 2 OTHER ink strokes in the same batch!
        if (lineStrokes.size >= 3 && b.width >= 70f && b.height >= 45f) {
            val enclosedCount = lineStrokes.count { other ->
                other.id != stroke.id && b.contains(other.rawBounds().centerX, other.rawBounds().centerY)
            }
            if (enclosedCount >= 2 && perimeterPointRatio(listOf(stroke), b, edgeTolRatio = 0.22f) >= 0.72f) {
                return true
            }
        }

        // Case C: Standalone closed rectangle/square/frame (even on blank paper or looser closure)
        if (pts.size >= 12 && b.width >= 85f && b.height >= 60f) {
            val startEndDist = hypot(pts.last().x - pts.first().x, pts.last().y - pts.first().y)
            val diag = hypot(b.width, b.height)
            val perimRatio = perimeterPointRatio(listOf(stroke), b, edgeTolRatio = 0.16f)
            if (startEndDist < diag * 0.26f && perimRatio >= 0.80f) return true
            if (b.width > 155f && b.height > 110f && startEndDist < diag * 0.16f) return true
        }

        // Very wide underline spanning MUCH wider than typical words
        if (b.width > 340f && b.height < b.width * 0.08f && lineStrokes.size == 1) return true
        // Very tall margin divider line
        if (b.height > 260f && b.width < b.height * 0.08f && lineStrokes.size == 1) return true
        return false
    }

    fun close() {
        recognizers.values.forEach { it.close() }
        recognizers.clear()
    }
}
