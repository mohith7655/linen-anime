package com.noteflow.pad.engine

import android.content.Context
import android.graphics.Rect
import android.util.Log
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.noteflow.pad.BuildConfig
import com.noteflow.pad.engine.WordTail.Companion.isDot
import com.noteflow.pad.engine.WordTail.Companion.moved
import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.PaperTemplate
import com.noteflow.pad.model.ShapeItem
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.model.TextSizeChoice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class ModelStatus {
    UNKNOWN, DOWNLOADING, READY, ERROR
}

/** On-device recognition with per-word stroke ownership and original ink for undo. */
class BeautifyEngine(private val context: Context) {
    private val modelManager = RemoteModelManager.getInstance()
    private val readers = ConcurrentHashMap<String, HandwritingReader>()
    private val _modelStatuses = MutableStateFlow<Map<String, ModelStatus>>(emptyMap())
    val modelStatuses: StateFlow<Map<String, ModelStatus>> = _modelStatuses

    fun statusFor(languageTag: String): ModelStatus =
        _modelStatuses.value[languageTag] ?: ModelStatus.UNKNOWN

    private val modelLocks = ConcurrentHashMap<String, Mutex>()

    /** Without [download], the reader is only used if it is on the device already. */
    suspend fun ensureModelReady(languageTag: String, download: Boolean = true): Boolean =
        modelLocks.getOrPut(languageTag) { Mutex() }.withLock {
            if (readers.containsKey(languageTag)) return@withLock true
            loadModel(languageTag, download)
        }

    private suspend fun loadModel(languageTag: String, download: Boolean): Boolean {
        val before = statusFor(languageTag)
        updateStatus(languageTag, ModelStatus.DOWNLOADING)
        return try {
            val identifier = DigitalInkRecognitionModelIdentifier.fromLanguageTag(languageTag)
                ?: error("Unsupported handwriting language: $languageTag")
            val model = DigitalInkRecognitionModel.builder(identifier).build()
            val downloaded = modelManager.isModelDownloaded(model).await()
            if (!downloaded) {
                if (!download) {
                    updateStatus(languageTag, before)
                    return false
                }
                modelManager.download(model, DownloadConditions.Builder().build()).await()
            }
            val client = DigitalInkRecognition.getClient(
                DigitalInkRecognizerOptions.builder(model).setMaxResultCount(15).build()
            )
            readers[languageTag] = HandwritingReader(MlKitRecognizer(client), withContext(Dispatchers.IO) { Vocabulary.load(context) })
            updateStatus(languageTag, ModelStatus.READY)
            true
        } catch (e: CancellationException) {
            updateStatus(languageTag, ModelStatus.UNKNOWN)
            throw e
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) Log.w(TAG, "model unavailable language=$languageTag", e)
            updateStatus(languageTag, ModelStatus.ERROR)
            false
        }
    }

    private fun updateStatus(tag: String, status: ModelStatus) {
        _modelStatuses.update { it + (tag to status) }
        if (BuildConfig.DEBUG) Log.d(TAG, "model language=$tag status=$status")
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
        val modelUnavailable: Boolean = false,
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
        detectShapes: Boolean = false,
        textSize: TextSizeChoice = TextSizeChoice.MATCH,
        pageWidth: Float = Float.POSITIVE_INFINITY,
        /** Leave ink alone when its shape does not suit the letters it was read as. */
        keepDrawings: Boolean = false,
        /** Ink that was read just before and was no word. It counts again if [pendingStrokes] go on from it. */
        unread: List<InkStroke> = emptyList(),
    ): SmartRecognizeOutput {
        if (pendingStrokes.isEmpty()) return SmartRecognizeOutput()
        val newInk = pendingStrokes.filter { it.tool != "HIGHLIGHTER" && it.points.isNotEmpty() }
        if (newInk.isEmpty()) return SmartRecognizeOutput()
        val inkOnly = HandwritingSegmenter.startOf(newInk, unread) + newInk

        val attachments = mutableListOf<SmartAttachment>()
        val consumedByAttachments = mutableSetOf<String>()

        // A straight letter stem between two frames is indistinguishable from a connector.
        // Only the explicit diagram mode may consume handwriting to create a shape.
        val drawnArrow = if (detectShapes && inkOnly.size in 2..3) {
            DiagramLogic.detectDrawnArrowConnection(inkOnly, existingShapes)
        } else null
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

        val now = System.currentTimeMillis()
        val mutableTexts = existingTexts.toMutableList()
        val mutableCanvasStrokes = existingCanvasStrokes.toMutableList()
        val assignedGroupIds = mutableMapOf<String, String>()
        val rows = mutableListOf<ReadRow>()
        var batch: Batch? = null

        suspend fun openBatch(): Batch? = batch ?: run {
            val reader = if (ensureModelReady(languageTag)) readers[languageTag] else null
            reader?.let {
                Batch(
                    it, fontId, template == PaperTemplate.LINED, textSize, pageWidth, keepDrawings,
                    mutableTexts, assignedGroupIds, now,
                )
            }?.also { batch = it }
        }

        val reserved = mutableSetOf<String>()
        for ((mark, itemId, sign) in lateSigns(inkOnly, existingTexts, fontId, now)) {
            val active = openBatch() ?: return SmartRecognizeOutput(modelUnavailable = true)
            if (active.addSign(itemId, mark, sign)) reserved += mark.id
        }
        val delayed = HandwritingSegmenter.delayedMarks(inkOnly.filterNot { it.id in reserved }, mutableTexts, fontId, now)
        delayed.values.flatten().mapTo(reserved) { it.id }
        val lines = delayed.map { (id, marks) -> id to marks } +
            HandwritingSegmenter.lines(inkOnly.filterNot { it.id in reserved }).map { null to it }
        if (BuildConfig.DEBUG) Log.d(TAG, "batch strokes=${inkOnly.size} lines=${lines.size} late=${reserved.size} detectShapes=$detectShapes")

        fun buildContainerAttachment(
            shapeStrokes: List<InkStroke>,
            union: FloatRect,
            batchOtherStrokes: List<InkStroke>,
        ): SmartAttachment? {
            if (union.isEmpty || union.width < 52f || union.height < 36f) return null
            val shapeIds = shapeStrokes.map { it.id }.toSet()
            val kind = if (shapeStrokes.size > 1) ShapeKind.RECTANGLE
                else DiagramLogic.detectCircleOrRectangle(shapeStrokes, union)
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
            // A dot or a short pen lift inside a loop doesn't make it a diagram.
            if (targetWord == null && wrappedAllStrokes.none {
                val b = it.rawBounds()
                maxOf(b.width, b.height) >= minOf(union.width, union.height) * 0.25f &&
                    union.contains(b.left, b.top) && union.contains(b.right, b.bottom)
            }) return null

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

        for ((markedId, lineStrokesRaw) in lines) {
            val markedItem = markedId?.let { id -> mutableTexts.first { it.id == id } }
            val diagrams = detectShapes && markedItem == null
            // Preserve a clear rectangular border as ink unless explicitly linking diagrams.
            if (lineStrokesRaw.size in 2..4 && isRectangularFrame(lineStrokesRaw)) {
                if (diagrams) {
                    val union = FloatRect.unionAll(lineStrokesRaw.map { it.rawBounds() })
                    buildContainerAttachment(lineStrokesRaw, union, emptyList())?.let(attachments::add)
                }
                continue
            }

            val lineStrokes = lineStrokesRaw.filterNot { stroke ->
                if (isSeparator(stroke, lineStrokesRaw)) return@filterNot true
                val bounds = stroke.rawBounds()
                val rectangle = bounds.width >= 85f && isRectangularFrame(listOf(stroke))
                if (diagrams && (rectangle || isClosedOval(stroke, bounds))) {
                    val others = lineStrokesRaw.filterNot { it.id == stroke.id || it.id in consumedByAttachments }
                    buildContainerAttachment(listOf(stroke), bounds, others)?.let(attachments::add)
                }
                rectangle || stroke.id in consumedByAttachments
            }
            if (lineStrokes.isEmpty()) continue

            val active = openBatch() ?: return SmartRecognizeOutput(attachments = attachments, modelUnavailable = true)
            if (markedItem != null) active.addMarks(markedItem, lineStrokes)
            else if (keepDrawings && isPartOfDrawing(lineStrokes, unread)) continue
            else active.read(lineStrokes)?.let(rows::add)
        }
        batch?.place(rows)

        return SmartRecognizeOutput(textReplacements = batch?.results?.values?.toList().orEmpty(), attachments = attachments)
    }

    /** Whether [ink] is a single line that touches, or nearly touches, other ink that was no word. */
    private fun isPartOfDrawing(ink: List<InkStroke>, unread: List<InkStroke>): Boolean {
        if (!Numerals.isBar(ink)) return false
        val box = ink.single().rawBounds()
        val reach = 0.3f * box.height
        return unread.any { other ->
            other.id != ink.single().id && other.rawBounds().let {
                it.left < box.right + reach && it.right > box.left - reach && it.top < box.bottom + reach && it.bottom > box.top - reach
            }
        }
    }

    /** A handwritten word that has been read but has no place on the page yet. */
    private class ReadWord(
        val ink: List<InkStroke>,
        val box: FloatRect,
        val written: TextSizing.Written,
        val height: Float,
        /** What it may say, the likeliest first, with the chance that each reading is right. */
        val readings: Map<String, Float>,
    )

    /** New words on one row, and the converted word they follow. */
    private class ReadRow(
        val words: List<ReadWord>,
        val anchor: BeautifiedTextItem?,
        /** Whether the row began with the end of [anchor], so that both are on one line for sure. */
        val finishes: Boolean,
    ) {
        val written = words.map { it.written }
        val letters = written.sumOf { w -> w.text.count { it.isLetterOrDigit() } }
        val box = FloatRect.unionAll(words.map { it.box })
    }

    /** Reads all rows of a batch before setting them, because the text size follows the writing as a whole. */
    private inner class Batch(
        private val reader: HandwritingReader,
        private val fontId: String,
        private val ruled: Boolean,
        private val textSize: TextSizeChoice,
        private val pageWidth: Float,
        private val keepDrawings: Boolean,
        private val texts: MutableList<BeautifiedTextItem>,
        private val groupIds: Map<String, String>,
        private val now: Long,
    ) {
        val results = linkedMapOf<String, BeautifyResult>()

        private fun record(item: BeautifiedTextItem, ink: List<InkStroke>, replaces: String?) {
            val earlier = results[item.id]
            results[item.id] = BeautifyResult(
                textItem = item,
                consumedStrokeIds = earlier?.consumedStrokeIds.orEmpty() + ink.map { it.id },
                replacedTextId = if (earlier != null) earlier.replacedTextId else replaces,
                // Other readings are only offered for what was just written.
                alternatives = if (earlier == null && ink.isEmpty()) emptyList() else item.alternatives,
            )
            val index = texts.indexOfFirst { it.id == item.id }
            if (index >= 0) texts[index] = item else texts.add(item)
        }

        /** The words on the row of [item], from the left up to that item. */
        fun rowText(item: BeautifiedTextItem, inclusive: Boolean): String = texts.filter {
            abs(it.baselineY - item.baselineY) <= item.fontSize * 0.35f && if (inclusive) it.x <= item.x else it.x < item.x
        }.sortedBy { it.x }.joinToString(" ") { it.text.trim() }.replace('\n', ' ').trim()

        private fun context(before: String) = if (before.isBlank()) "" else "$before ".takeLast(20)

        /** Ends a converted word with a full stop or a comma. False when it turns out to be the next letter. */
        suspend fun addSign(id: String, mark: InkStroke, sign: WordTail.Sign): Boolean {
            val item = texts.first { it.id == id }
            // The other half of a colon was no sign after all.
            if (sign.char in ":;" && item.text.last() !in ".,") return false
            val ink = listOf(mark).moved(sign.join)
            if (sign.char == ',') {
                val read = reader.readWord(item.sourceStrokes + ink, context(rowText(item, inclusive = false)), null).keys.firstOrNull().orEmpty()
                if (read.length > item.text.length && read.last().isLetterOrDigit()) return false
            }
            val readings = (listOf(item.text) + item.alternatives).associateWith { item.chances[it] ?: if (it == item.text) 1f else 0f }
            return finish(item, ink, readings.mapKeys { (text, _) -> WordTail.withSign(text, sign.char) }) != null
        }

        /** Read a converted word again with the dots or bars that were added to it. */
        suspend fun addMarks(item: BeautifiedTextItem, marks: List<InkStroke>) {
            val ink = item.sourceStrokes + marks
            val ranked = chancesOfWord(reader.readWord(ink, context(rowText(item, inclusive = false)), xHeightOf(ink)))
            // A dot on an "i" does not take away the comma behind the word.
            val end = item.text.lastOrNull()?.takeIf { it in ".,:;!?" }
            finish(item, marks, if (end == null) ranked else ranked.mapKeys { (text, _) -> if (text.last().isLetterOrDigit()) text + end else text })
        }

        /** Replace a converted word by what it became with more ink. It keeps its place and size. */
        private fun finish(item: BeautifiedTextItem, added: List<InkStroke>, readings: Map<String, Float>): BeautifiedTextItem? {
            val text = readings.keys.firstOrNull() ?: return null
            if (WordTail.isRepeat(item.text, text)) return null
            val ink = item.sourceStrokes + added
            val shape = InkLine.of(ink).levelled().strokes
            val kept = ReadingVote.worthKeeping(text, readings, reader::isKnown)
            val done = item.copy(
                text = text,
                sourceStrokes = ink,
                inkRightX = ink.maxOf { it.rawBounds().right },
                inkHeight = shape.maxOf { s -> s.maxOf { it.y } } - shape.minOf { s -> s.minOf { it.y } },
                createdAt = System.currentTimeMillis(),
                alternatives = kept.keys.drop(1),
                chances = kept,
            )
            record(done, added, replaces = item.id)
            if (BuildConfig.DEBUG) Log.d(TAG, "finish strokes=${ink.size} letters=${text.length}")
            return done
        }

        /** The chances of all readings that are a single word. */
        private fun chancesOfWord(scores: Map<String, Float>) = ReadingVote.chances(scores).filterKeys { it.isNotEmpty() && ' ' !in it }

        /** Ink of a row with the way it was read and divided into words. */
        private inner class ReadInk(val ink: List<InkStroke>, val reading: HandwritingReader.Reading, earlier: HandwritingSegmenter.Earlier? = null) {
            val words = HandwritingSegmenter.assign(ink, reading.best.orEmpty().split(' '), earlier)

            /** What the word is read as that has ink both from [earlier] and from later. */
            fun joinedWord(earlier: Set<String>): String? =
                words.firstOrNull { word -> word.ink.any { it.id in earlier } && word.ink.any { it.id !in earlier } }
                    ?.let { scores(it)?.keys?.first().orEmpty() }

            /** Readings of a word with their scores, or null when its ink has to be read by itself. */
            fun scores(word: HandwritingSegmenter.Word): Map<String, Float>? = when {
                word.tokens == null -> null
                word.tokens.first == word.tokens.last -> reading.words[word.tokens.first]
                else -> mapOf(reading.words.slice(word.tokens).joinToString(" ") { it.keys.first() } to reading.scores.values.first())
            }

            fun text(word: HandwritingSegmenter.Word): String? = scores(word)?.keys?.first()

            /** What every way of reading made of a word, if they agree. */
            fun agreed(word: HandwritingSegmenter.Word): String? =
                word.tokens?.takeIf { it.first == it.last }?.let { reading.agreed[it.first] }
        }

        /** Read a row of new ink. Its first letters may finish the word that was converted just before. */
        suspend fun read(line: List<InkStroke>): ReadRow? {
            currentCoroutineContext().ensureActive()
            val box = FloatRect.unionAll(line.map { it.rawBounds() })
            val tail = findTail(line, box)
            val anchor = findAnchor(line, box, tail?.item)
            val known = tail?.item?.sourceStrokes.orEmpty().mapTo(mutableSetOf()) { it.id }
            val before = if (anchor == null) "" else rowText(anchor, inclusive = true)
            val alone = reader.read(line, context(before))
            val joined = tail?.let { readJoined(it, line, box, known, alone) }
            val row = joined ?: ReadInk(line, alone)
            if (row.reading.best == null) return null
            val xHeight = xHeightOf(row.ink)
            if (BuildConfig.DEBUG) Log.d(TAG, "row strokes=${line.size} join=${joined != null} words=${row.words.map { it.ink.size }}")

            var last = anchor
            var soFar = if (joined != null) rowText(tail.item, inclusive = false) else before
            var open = row.words.map { Triple(it.ink, row.scores(it), row.agreed(it)) }
            if (joined != null) {
                val (own, others) = row.words.partition { word -> word.ink.any { it.id in known } }
                val added = own.flatMap { it.ink }.filterNot { it.id in known }
                val scores = own.singleOrNull()?.let(row::scores)
                val ink = tail.item.sourceStrokes + added
                // With more of the row to go by, "Ella" and "mino" turn out to be "El Camino".
                val words = own.mapNotNull { row.scores(it)?.keys?.first() }
                val chances = when {
                    scores != null -> chancesOfWord(rank(ink, scores, row.agreed(own.single()), soFar, others.firstOrNull()?.let(row::text), xHeight, alone = row.words.size == 1))
                    own.size > 1 && words.size == own.size -> mapOf(words.joinToString(" ") to ReadingVote.chances(row.reading.scores).values.first())
                    else -> chancesOfWord(reader.readWord(ink, context(soFar), xHeight))
                }
                val done = finish(tail.item, added, chances)
                last = done ?: tail.item
                soFar = "$soFar ${last.text}".trim()
                open = (if (done == null) listOf(Triple(added, null, null)) else emptyList()) +
                    others.map { Triple(it.ink, row.scores(it), row.agreed(it)) }
            }

            // A bar is a "1" until the next word shows that it was an "I".
            if (joined == null && anchor != null && anchor.text == "1" && isFresh(anchor) && Numerals.isBar(anchor.sourceStrokes) &&
                Numerals.placeOf(rowText(anchor, inclusive = false), row.words.firstOrNull()?.let(row::text)) == Numerals.Place.SPEAKER
            ) {
                last = finish(anchor, emptyList(), mapOf("I" to SURE_ENOUGH, "1" to 1f - SURE_ENOUGH)) ?: anchor
                soFar = rowText(last, inclusive = true)
            }

            val level = InkLine.of(line).centeredOn(box.centerX, box.centerY).levelled().centeredOn(-box.centerX, -box.centerY)
            val written = line.associateBy { it.id }
            val capHeight = row.ink.maxOf { it.rawBounds().height }
            class Found(val ink: List<InkStroke>, val box: FloatRect, val chances: Map<String, Float>) {
                val texts = chances.keys.toList()
            }

            val found = mutableListOf<Found>()
            for ((i, part) in open.withIndex()) {
                val (ink, scores, agreed) = part
                currentCoroutineContext().ensureActive()
                val word = ink.mapNotNull { written[it.id] }
                val wordBox = FloatRect.unionAll(word.map { it.rawBounds() })
                // A lone dot is no word. Judge it by the writing around it, since small letters are tiny too.
                if (maxOf(wordBox.width, wordBox.height) < maxOf(6f, capHeight * 0.16f)) continue
                val next = open.getOrNull(i + 1)?.second?.keys?.first()
                val ranked = if (scores == null) settleNumber(word, reader.readWord(word, context(soFar), xHeight), Numerals.placeOf(soFar, next), xHeight)
                    else rank(word, scores, agreed, soFar, next, xHeight, alone = row.words.size == 1)
                val text = ranked.keys.firstOrNull() ?: continue
                if (text.length == 1 && text[0] in "-_.,|/\\~—*") continue
                found += Found(word, wordBox, ReadingVote.chances(ranked))
                soFar = "$soFar $text".trim()
            }
            // Next to an ordinary word, a wide "J." is not a drawing.
            val isText = last != null || found.any { w ->
                val text = w.texts.first()
                text.count { it.isLetter() } >= 2 && reader.isKnown(text) && looksWritten(text, w.box)
            }
            val words = found.mapNotNull { w ->
                val text = when {
                    !keepDrawings || looksWritten(w.texts.first(), w.box, doubt = if (isText) 2f else 1f) -> w.texts.first()
                    else -> w.texts.firstOrNull { isText && looksWritten(it, w.box) }
                } ?: return@mapNotNull null
                val shape = level.only(w.ink.map { it.id })
                val look = TextSizing.Look.of(shape) ?: return@mapNotNull null
                val height = shape.maxOf { s -> s.maxOf { it.y } } - shape.minOf { s -> s.minOf { it.y } }
                ReadWord(w.ink, w.box, TextSizing.Written(text, look), height, ReadingVote.worthKeeping(text, w.chances, reader::isKnown))
            }
            // Signs without a single letter or digit around them are more likely part of a drawing.
            if (keepDrawings && last == null && words.none { w -> w.written.text.any { it.isLetterOrDigit() } }) return null
            if (keepDrawings && last == null && words.singleOrNull()?.let { Numerals.isBar(it.ink) && it.height !in BAR_HEIGHT } == true) return null
            return if (words.isEmpty()) null else ReadRow(words, last, joined != null)
        }

        /**
         * What a word is, given how it was read in its row. The row is right far more often than its words are by themselves.
         * Only very short words get a closer look at their letters, since they hardly say anything about each other.
         */
        private suspend fun rank(
            ink: List<InkStroke>, scores: Map<String, Float>, agreed: String?, before: String, next: String?, xHeight: Float?, alone: Boolean,
        ): Map<String, Float> {
            val top = scores.keys.first()
            val place = Numerals.placeOf(before, next)
            val ranked = when {
                // The row was read as words. A number behind "Chapter" says more by itself.
                !alone && Numerals.digitsFor(top).let { it != null && (it != top || it.length != HandwritingDisambiguator.clusterIntoGlyphs(ink).size) } &&
                    (place == Numerals.Place.NUMBERED || place == Numerals.Place.COUNTED && top.length == 1 && !top[0].isDigit()) -> {
                    val single = reader.readWord(ink, context(before), xHeight).filterKeys { ' ' !in it }
                    val both = (single.keys + scores.keys).associateWith { (single[it] ?: 0f) + ROW_SHARE * (scores[it] ?: 0f) }
                        .entries.sortedByDescending { it.value }.associate { it.key to it.value }
                    // What was a number already does not turn into anything else.
                    val isBetter = !top.all { it.isDigit() } || both.keys.first().all { it.isDigit() }
                    return settleNumber(ink, if (isBetter) both else scores, place, xHeight)
                }
                alone -> reader.byShape(ink, scores, xHeight)
                top.count { it.isLetterOrDigit() } <= 3 && ' ' !in top -> reader.readWord(ink, context(before), xHeight, scores)
                !reader.isKnown(top) -> {
                    // A long word can lose its end when a whole row is read at once.
                    val single = reader.readWord(ink, context(before), xHeight).keys.firstOrNull()?.takeIf { it.length >= 4 && reader.isKnown(it) }
                    if (single == null) scores else mapOf(single to scores.values.first()) + (scores - single)
                }
                else -> scores
            }
            return settleNumber(ink, reader.asWritten(ink, ranked, agreed), place, xHeight)
        }

        private fun settleNumber(ink: List<InkStroke>, scores: Map<String, Float>, place: Numerals.Place, xHeight: Float?): Map<String, Float> {
            val shapes = HandwritingDisambiguator.clusterIntoGlyphs(ink)
            val letters = shapes.map { it.bodyBox }
            val tallest = letters.maxOfOrNull { it.height } ?: return scores
            val isEven = letters.all { it.height >= 0.8f * tallest } && letters.maxOf { it.bottom } - letters.minOf { it.bottom } <= 0.25f * tallest
            val look = Numerals.Look(ink.size, isEven, isSmall = xHeight != null && tallest < 1.25f * xHeight, hasDot = shapes.any { it.dotStrokes.isNotEmpty() })
            return Numerals.settle(scores, ink, place, look, reader::isKnown)
        }

        private fun isFresh(item: BeautifiedTextItem) = isFresh(item, fontId, now)

        /** The converted word that a row of new ink may go on from. */
        private fun findAnchor(line: List<InkStroke>, box: FloatRect, tail: BeautifiedTextItem?): BeautifiedTextItem? {
            val pen = line.first()
            val last = texts.filter { isFresh(it) && it.groupId == (groupIds[pen.id] ?: pen.groupId) }
                .maxByOrNull { item -> item.sourceStrokes.maxOf { it.createdAt } }
            // The writer goes on from the ink as it was, or from the word as it is on the page now.
            val step = last?.let {
                val shown = WordTail.Join(shownRight(it) - it.inkRightX, it.baselineY - (inkBaseline(it) ?: it.baselineY), 0f)
                listOfNotNull(
                    HandwritingSegmenter.step(it.sourceStrokes, line),
                    HandwritingSegmenter.step(it.sourceStrokes.moved(shown), line),
                ).minByOrNull(::abs)
            }
            val other = tail ?: findRowAnchor(box, fontId, texts)
            if (step == null || other === last) return other
            // An earlier row that ends here as well has to be much closer.
            val nearer = other != null && abs(step) > 0.5f + abs(box.centerY - PageRenderer.textBounds(context, other).centerY) / box.height.coerceAtLeast(1f)
            return if (nearer) other else last
        }

        private fun findTail(line: List<InkStroke>, box: FloatRect): WordTail? {
            val first = line.first()
            val height = line.maxOf { it.rawBounds().height }
            // A long or slanted row says little about its height at the start.
            val start = FloatRect.unionAll(line.map { it.rawBounds() }.filter { it.left <= box.left + 1.5f * height })
            return texts.filter {
                isFresh(it) && it.colorArgb == first.colorArgb && it.rainbow == first.isRainbow &&
                    it.groupId == (groupIds[first.id] ?: first.groupId) && it.text.none(Char::isWhitespace)
            }.mapNotNull(::tailOf).filter { it.isOnRow(start) }.sortedBy { it.reach(start) }.firstOrNull { tail ->
                // Tails and tall letters are left out, since they reach into the lines above and below.
                !tail.isCutOff(start, texts.filter { it.id != tail.item.id }.map { FloatRect(it.x, it.baselineY - 0.6f * it.fontSize, shownRight(it), it.baselineY) })
            }
        }

        /**
         * Reads new ink together with the last word. Null when that shows that the ink starts a new word.
         *
         * @param alone the new ink read by itself.
         */
        private suspend fun readJoined(tail: WordTail, line: List<InkStroke>, box: FloatRect, known: Set<String>, alone: HandwritingReader.Reading): ReadInk? {
            val before = context(rowText(tail.item, inclusive = false))
            val earlier = HandwritingSegmenter.Earlier(known, tail.item.text)
            val rise = riseTo(tail.item, ReadInk(line, alone)) / tail.height(box)
            for (join in tail.joins(box)) {
                val ink = tail.item.sourceStrokes + line.moved(join)
                val reading = reader.read(ink, before)
                if (reading.best == null) continue
                val best = ReadInk(ink, reading, earlier)
                val joined = if (best.joinedWord(known).let { it != null && reader.isKnown(it) }) best else knownWord(ink, reading, earlier) ?: best
                val word = joined.joinedWord(known) ?: continue
                val isSpaced = spaces(reading) > spaces(alone)
                val finishes = finishes(tail, line, box, join, word, joined.reading, alone, isSpaced, rise)
                if (BuildConfig.DEBUG) Log.d(TAG, "join strokes=${ink.size} moved=${join.dx != 0f} joined=$finishes")
                if (finishes) return joined
            }
            return null
        }

        private fun spaces(reading: HandwritingReader.Reading) = reading.best.orEmpty().count { it == ' ' }

        /** How much higher or lower than the last word a new row starts. The writer goes on beside the letters on screen, or beside the ink. */
        private fun riseTo(item: BeautifiedTextItem, row: ReadInk): Float {
            val word = row.words.firstOrNull() ?: return 0f
            val baseline = baselineOf(word.ink, row.scores(word)?.keys?.first() ?: row.reading.best.orEmpty(), fontId) ?: return 0f
            return listOfNotNull(item.baselineY, inkBaseline(item)).minOf { abs(it - baseline) }
        }

        /**
         * Whether new ink finishes the word before it, rather than starting the next one.
         *
         * No sign is certain, so they are added up. Their weights were fitted to words of real writers, some of them cut in two
         * by a pause and the others followed by another word. When in doubt, new ink stays by itself.
         *
         * @param word what both are read as together, and [alone] the new ink by itself.
         * @param isSpaced whether that has one more space than the new ink.
         * @param rise the distance between their baselines, as a share of the height of the writing.
         */
        private fun finishes(
            tail: WordTail, line: List<InkStroke>, box: FloatRect, join: WordTail.Join, word: String,
            joined: HandwritingReader.Reading, alone: HandwritingReader.Reading, isSpaced: Boolean, rise: Float,
        ): Boolean {
            val last = tail.item.text
            val next = alone.words.firstOrNull()?.keys?.first().orEmpty()
            val letters = next.count { it.isLetter() }
            val height = tail.height(box)
            // The writer may have left a space behind the typed letters, even where the ink reached further.
            val widest = maxOf(join.gap, box.left - tail.ink.right, box.left - tail.shownRight)

            // "I am" is no "lam", and "I will" no "Iwill".
            if (widest > 0.3f * height && Numerals.isBar(tail.item.sourceStrokes) && Numerals.placeOf("", next) == Numerals.Place.SPEAKER) return false

            val hasGrown = word.length > last.length && word.startsWith(last, ignoreCase = true)

            var one = 1.6f + 4.6f * joined.scores.values.first()
            if (word != last && reader.isKnown(word)) one += 1.3f
            if (letters <= 1) one += 0.8f
            one -= 2.2f * (join.gap / height).coerceAtLeast(0f) + 2f * (widest / height).coerceIn(0f, 1.2f) + 3.2f * (rise - 0.15f).coerceAtLeast(0f)
            if (isSpaced && !hasGrown) one -= 1.8f
            if (letters >= 2 && reader.isKnown(next)) one -= (if (letters == 2) 1.9f else 3.2f) * ReadingVote.chances(alone.scores).values.first()
            if (reader.isKnown(last)) one -= 2.7f * (tail.item.chances[last] ?: 0f)
            if (isNumberBehind(tail, line, next, word)) one -= 7f
            if (letters > 0 && last.last() in ".,;:!?") one -= 2.5f
            if (letters >= 2 && last.last().isLowerCase() && next[0].isUpperCase() && next.any { it.isLowerCase() }) one -= 2f
            return one > 0f
        }

        /** Whether [line], read as [next], is a number behind a word that is complete, like the "1" of "Chapter 1". Both together were read as [joined]. */
        private fun isNumberBehind(tail: WordTail, line: List<InkStroke>, next: String, joined: String): Boolean {
            val last = tail.item.text
            if (last.count { it.isLetter() } < 2 || !last.all { it.isLetter() } || !reader.isKnown(last)) return false
            // The "ol" of "cool" can look like "01".
            if (!Numerals.isHeading(last)) return next.isNotEmpty() && next.all { it.isDigit() } && !reader.isKnown(joined)
            if (next.isNotEmpty() && next.all { it.isDigit() }) return true
            if (Numerals.digitsFor(next) == null && !Numerals.isBar(line)) return false
            // The "s" of "Chapters" is no taller than its other small letters.
            val top = FloatRect.unionAll(line.map { it.rawBounds() }).top
            val rise = if (last.any { it.isUpperCase() || it in "bdfhklt" }) 0.25f else -0.12f
            return minOf(top - tail.ink.top, top - tail.ink.top - tail.shownDrop) <= rise * tail.ink.height
        }

        /** Another reading that turns the ink from before and after a pause into an ordinary word. */
        private fun knownWord(ink: List<InkStroke>, reading: HandwritingReader.Reading, earlier: HandwritingSegmenter.Earlier): ReadInk? {
            val top = reading.scores.values.first()
            return reading.scores.entries.asSequence().drop(1).takeWhile { it.value > top - KNOWN_WORD_LEAD }
                .filter { (text, _) -> text.substringBefore(' ').let { it != earlier.text && reader.isKnown(it) } }
                .map { (text, _) -> ReadInk(ink, reading.preferring(text), earlier) }
                .firstOrNull { read -> read.joinedWord(earlier.ids)?.let(reader::isKnown) == true }
        }

        /** Puts new text on the page. It starts where the pen started, and only moves to keep clear of other text. */
        fun place(rows: List<ReadRow>) {
            val measured = rows.map { TextSizing.writtenSize(context, fontId, it.written) }
            val baselines = rows.map { TextSizing.writtenBaseline(context, fontId, it.written) }
            val anchors = mutableListOf<BeautifiedTextItem?>()
            for ((row, i) in rows.zip(rows.indices)) {
                val anchor = row.anchor?.let { a -> texts.firstOrNull { it.id == a.id } }
                anchors += anchor?.takeIf { (row.finishes || isNextInLine(it, row.box, baselines[i], measured[i])) && anchors.none { other -> other?.id == it.id } }
            }
            val distances = rows.indices.map { i -> if (anchors[i] != null) null else lineAbove(rows[i], baselines[i], measured[i] ?: 0f, rows.zip(baselines)) }
            val sizes = if (textSize.capHeight != null) rows.map { TextSizing.sizeFor(context, fontId, textSize.capHeight) }
                else settleSizes(rows, measured, baselines, anchors, distances)
            for ((index, row) in rows.withIndex()) {
                val before = anchors[index]?.let { a -> texts.first { it.id == a.id } }
                var size = sizes[index]
                val y = before?.baselineY ?: levelBaseline(row.box, baselines[index], size, distances[index])
                val limit = rightLimit(row.box, y, size)
                // Words that would run off the page or into other text get a little smaller.
                val length = lengthOf(row, before, size)
                if (length > limit) {
                    val start = minOf(row.box.left, length)
                    size = (size * ((limit - start) / (length - start)).coerceIn(0.6f, 1f)).coerceAtLeast(TextSizing.MIN)
                }
                for ((word, x) in row.words.zip(spots(row, before, size, limit))) {
                    val pen = word.ink.first()
                    val item = BeautifiedTextItem(
                        text = word.written.text, x = x, baselineY = y, fontSize = size,
                        colorArgb = pen.colorArgb, alpha = if (pen.alpha < 0.7f) 1f else pen.alpha,
                        fontId = fontId, sourceStrokes = word.ink, inkRightX = word.box.right,
                        inkHeight = word.height,
                        groupId = word.ink.firstNotNullOfOrNull { groupIds[it.id] ?: it.groupId },
                        alternatives = word.readings.keys.drop(1), chances = word.readings, rainbow = pen.isRainbow,
                    )
                    record(item, word.ink, replaces = null)
                }
            }
        }

        /**
         * Finds a size for each new row, and gives the text it belongs to another size if that suits both.
         *
         * A row counts together with the words before it on its line, as long as those can still change. So one odd word does
         * not decide on the size of the whole line.
         * Only text that stands together gets one size. What was written elsewhere on the page keeps its own.
         */
        private fun settleSizes(
            rows: List<ReadRow>, measured: List<Float?>, baselines: List<Float>, anchors: List<BeautifiedTextItem?>, distances: List<Float?>,
        ): List<Float> {
            val lineDistance = TextSizing.lineDistance(context, fontId, 1f)
            val rule = if (ruled) PageRenderer.RULED_SPACING / lineDistance else null
            val sizes = arrayOfNulls<Float>(rows.size)
            val written = mutableListOf<TextSizing.Used>()
            val lines = rows.indices.map { i -> anchors[i]?.let { openLine(it, rows[i].box) }.orEmpty() }
            for ((members, around) in blocks(rows, measured, baselines, anchors).sortedByDescending { (members, _) -> members.sumOf { rows[it].letters } }) {
                val ids = around.mapTo(mutableSetOf()) { it.id }
                val own = members.flatMap { i -> lines[i].map { it.id } }.toSet()
                val near = TextSizing.usedSizes(context, fontId, texts.filter { it.id in ids - own }, { line -> roomBehind(line, rows, baselines) }) { isFresh(it) && it.groupId == null }
                val elsewhere = TextSizing.usedSizes(context, fontId, texts.filter { it.id !in ids }) { false }.map { it.elsewhere() } + written
                val whole = members.map { i ->
                    val words = lines[i].mapNotNull(TextSizing::writtenAs) + rows[i].written
                    val size = TextSizing.measure(context, fontId, words)
                    // A first row takes as many rules as it was written tall.
                    val rules = if (rule != null && size != null && (anchors[i] == null || lines[i].isNotEmpty())) ceil(size.size / (1.3f * rule)) * rule else null
                    val above = if (lines[i].isEmpty()) distances[i]?.div(lineDistance) else TextSizing.room(context, fontId, lines[i], texts)
                    TextSizing.NewRow(
                        size?.size, words.sumOf { w -> w.text.count { it.isLetterOrDigit() } }, follows = anchors[i]?.fontSize?.takeIf { lines[i].isEmpty() },
                        room = above ?: rules, finishes = rows[i].finishes && lines[i].isEmpty(), now = lines[i].firstOrNull()?.fontSize, tall = size?.tall,
                    )
                }
                val settled = TextSizing.settle(whole, near + elsewhere, rule)
                settled.changed.forEach { (from, to) -> resize(ids - own, from, to) }
                for ((i, row, size) in members.zip(whole).zip(settled.rows) { (i, row), size -> Triple(i, row, size) }) {
                    lines[i].firstOrNull()?.let { word -> if (size != null) resize(lines[i].mapTo(mutableSetOf()) { it.id }, word.fontSize, size) }
                    sizes[i] = size ?: anchors[i]?.let { a -> texts.first { it.id == a.id }.fontSize }
                        ?: (near.ifEmpty { elsewhere }).maxByOrNull { it.letters }?.size ?: TextSizing.defaultSize(context, fontId)
                    if (size != null) written += TextSizing.Used(size, row.written ?: size, row.letters, elsewhere = true, tall = row.tall ?: size)
                }
            }
            return sizes.map { it!! }
        }

        /** The words on the line of [last] that a new row goes on with, if all of them can still change their size. */
        private fun openLine(last: BeautifiedTextItem, box: FloatRect): List<BeautifiedTextItem> {
            val level = texts.filter { abs(it.baselineY - last.baselineY) <= 1f && it.text.isNotBlank() }.sortedBy { it.x }
            // Something behind the new row would be in the way.
            if (level.any { it.x > last.x && it.x < box.right + COLUMN * last.fontSize }) return emptyList()
            val line = mutableListOf(last)
            for (word in level.filter { it.x < last.x }.asReversed()) {
                if (line.last().x - shownRight(word) > COLUMN * last.fontSize) break
                line += word
            }
            return line.takeIf { words -> words.all { isFresh(it) && it.groupId == null && it.fontSize == last.fontSize } }.orEmpty()
        }

        /** How far a line of text can grow to the right before it runs into other text, or into what was just written. */
        private fun roomBehind(line: List<BeautifiedTextItem>, rows: List<ReadRow>, baselines: List<Float>): Float {
            val last = line.maxBy { it.x }
            val reach = 0.6f * last.fontSize
            val typed = texts.filter { it.x > last.x && abs(it.baselineY - last.baselineY) <= reach }.map { it.x }
            val written = rows.indices.filter { rows[it].box.left > last.x + reach && abs(baselines[it] - last.baselineY) <= reach }.map { rows[it].box.left }
            return ((typed + written).minOrNull() ?: Float.POSITIVE_INFINITY) - paint(last.fontSize).measureText(" ")
        }

        /** Groups new rows by the text they stand together with: on the same row, or right above or below, and not of quite another size. */
        private fun blocks(
            rows: List<ReadRow>, measured: List<Float?>, baselines: List<Float>, anchors: List<BeautifiedTextItem?>,
        ): List<Pair<List<Int>, List<BeautifiedTextItem>>> {
            class Part(val left: Float, val right: Float, val baseline: Float, val size: Float, val row: Int?, val item: BeautifiedTextItem?)

            fun touch(a: Part, b: Part): Boolean {
                val size = maxOf(a.size, b.size)
                val smaller = minOf(a.size, b.size)
                if (smaller > 0f && size > OTHER_TEXT * smaller) return false
                val gap = maxOf(a.left, b.left) - minOf(a.right, b.right)
                val drop = abs(a.baseline - b.baseline)
                return if (drop <= LEVEL * size) gap <= COLUMN * size else gap < 0f && drop <= BLOCK_DISTANCE * size
            }

            val open = (rows.indices.map { i -> Part(rows[i].box.left, rows[i].box.right, baselines[i], measured[i] ?: 0f, i, null) } +
                texts.filter { it.text.isNotBlank() }.map { Part(it.x, shownRight(it), it.baselineY, it.fontSize, null, it) }).toMutableList()
            val result = mutableListOf<Pair<List<Int>, List<BeautifiedTextItem>>>()
            while (true) {
                val first = open.firstOrNull { it.row != null } ?: return result
                open -= first
                val block = mutableListOf(first)
                var at = 0
                while (at < block.size) {
                    val part = block[at++]
                    val others = open.filter { other ->
                        touch(part, other) || part.row != null && other.item != null && anchors[part.row]?.id == other.item.id ||
                            other.row != null && part.item != null && anchors[other.row]?.id == part.item.id
                    }
                    open -= others.toSet()
                    block += others
                }
                result += block.mapNotNull { it.row } to block.mapNotNull { it.item }
            }
        }

        /** Where a row ends when its words are set with ordinary spaces. */
        private fun lengthOf(row: ReadRow, before: BeautifiedTextItem?, size: Float): Float =
            spots(row, before, size, limit = 0f).last() + paint(size).measureText(row.words.last().written.text)

        /** The next text to the right of a row, or the edge of the page. */
        private fun rightLimit(box: FloatRect, y: Float, size: Float): Float {
            val next = texts.filter { abs(it.baselineY - y) < 0.6f * maxOf(it.fontSize, size) && it.x >= box.right - 0.25f * size }.minOfOrNull { it.x }
            return minOf(pageWidth - TextSizing.PAGE_EDGE, (next ?: Float.POSITIVE_INFINITY) - paint(size).measureText(" "))
        }

        /**
         * Where each word of a row starts.
         *
         * The first one stays where it was written, unless the text before it is in the way. The words that were written in one
         * go with it follow like typed prose, spread out evenly as far as the ink went. Columns stay where they were written.
         */
        private fun spots(row: ReadRow, before: BeautifiedTextItem?, size: Float, limit: Float): List<Float> {
            val paint = paint(size)
            val space = paint.measureText(" ")
            val words = row.words
            val widths = words.map { paint.measureText(it.written.text) }
            fun own(i: Int) = startOf(words[i].written.text, words[i].box.left, size)

            val result = mutableListOf<Float>()
            val parts = words.indices.filter { it == 0 || words[it].box.left - words[it - 1].box.right > COLUMN * size }
            for ((n, from) in parts.withIndex()) {
                val to = (parts.getOrNull(n + 1) ?: words.size) - 1
                val start = when {
                    from > 0 -> maxOf(own(from), result.last() + widths[from - 1] + space)
                    before == null -> own(from)
                    else -> behind(shownRight(before), own(from), PageRenderer.textPaintFor(context, before).measureText(" "), size)
                }
                val letters = widths.subList(from, to + 1).sum()
                val gap = if (to == from) space else {
                    val written = (words[to].box.right - start - letters) / (to - from)
                    val room = (limit - start - letters) / (to - from)
                    minOf(written.coerceIn(0.85f * space, 1.8f * space), maxOf(room, 0.35f * space))
                }
                var x = if (start + letters > limit && from == 0 && before == null) maxOf(minOf(start, TextSizing.PAGE_EDGE), limit - letters) else start
                for (i in from..to) {
                    result += x
                    x += widths[i] + gap
                }
            }
            return result
        }

        /**
         * Where a word starts that was written at [own], behind text that ends at [end].
         *
         * Handwritten spaces differ a lot, so they are evened out a little. The word never moves by more than half a letter for that,
         * and not at all when it stands further away. It only moves to the right when the text before it is in the way.
         */
        private fun behind(end: Float, own: Float, space: Float, size: Float): Float {
            val extra = own - end - space
            if (extra <= 0f) return end + space
            val near = ((1.15f - (own - end) / size) / 0.35f).coerceIn(0f, 1f)
            return own - minOf(extra, 0.35f * size) * near
        }

        /** Gives words that were converted just now another size. Each of them stays where it was written. */
        private fun resize(ids: Set<String>, from: Float, to: Float) {
            for (line in texts.filter { it.id in ids }.groupBy { it.baselineY }.values) {
                if (line.none { it.fontSize == from } || !line.all(::isFresh)) continue
                var before: BeautifiedTextItem? = null
                for (was in line.sortedBy { it.x }) {
                    val size = if (was.fontSize == from) to else was.fontSize
                    val own = startOf(was.text, was.sourceStrokes.minOf { it.rawBounds().left }, size)
                    val x = before?.let { behind(shownRight(it), own, PageRenderer.textPaintFor(context, it).measureText(" "), size) } ?: own
                    val item = was.copy(x = x, fontSize = size)
                    if (abs(item.fontSize - was.fontSize) > 1f || abs(item.x - was.x) > 1f) record(item, emptyList(), replaces = item.id)
                    before = item
                }
            }
        }

        /** Where a text has to start so that its first letter begins at [left]. The letter has a little room before it. */
        private fun startOf(text: String, left: Float, size: Float): Float {
            val r = Rect()
            paint(size).getTextBounds(text, 0, text.length, r)
            return left - r.left
        }

        private fun paint(size: Float) =
            PageRenderer.textPaintFor(context, BeautifiedTextItem(fontId = fontId, fontSize = size))

        /**
         * Whether a new row goes on right behind [item] and level with it. Then it stands on the same line.
         *
         * Text that was written higher, lower or further away has a place of its own. The baselines are compared, since a
         * short word next to a tall one has its middle at another height.
         */
        private fun isNextInLine(item: BeautifiedTextItem, box: FloatRect, baseline: Float, size: Float?): Boolean {
            val text = minOf(item.fontSize, size ?: item.fontSize)
            val end = shownRight(item)
            if (box.left - maxOf(end, item.inkRightX) > COLUMN * text || box.right < item.x) return false
            // Right behind the text, an untidy hand slips by half a letter. What stands further away has to be level.
            fun near(end: Float) = text * (0.5f - 0.35f * ((box.left - end) / text - 0.3f).coerceIn(0f, 1f))
            val off = abs(baseline - item.baselineY)
            // The hand may still follow the ink of a word that was moved to a rule or made level. That may have reached further than the text does.
            return off <= near(end) || off <= 0.55f * text && isAtItsInk(item) && abs(baseline - (inkBaseline(item) ?: return false)) <= near(maxOf(end, item.inkRightX))
        }

        /** How far a new row was written below the line above it. Null when there is nothing above it. */
        private fun lineAbove(row: ReadRow, baseline: Float, size: Float, rows: List<Pair<ReadRow, Float>>): Float? {
            // What is closer than this stands on the same line.
            val limit = baseline - 0.25f * size
            val typed = texts.filter { isAcross(it, row.box) && it.baselineY < baseline }.sortedByDescending { it.baselineY }.asSequence()
                .map { (if (isAtItsInk(it)) inkBaseline(it) else null) ?: it.baselineY }.firstOrNull { it < limit }
            val written = rows.filter { (other, _) -> other !== row && other.box.left < row.box.right && row.box.left < other.box.right }.map { it.second }
            return (listOfNotNull(typed) + written).filter { it < limit }.maxOrNull()?.let { baseline - it }
        }

        /** Whether some text on the page is above or below this place. */
        private fun isAcross(item: BeautifiedTextItem, box: FloatRect) = item.x < box.right && box.left < shownRight(item)

        /** Puts a new row on the rule it was written on, or level with words that already stand at almost the same height. */
        private fun levelBaseline(box: FloatRect, baseline: Float, size: Float, distance: Float?): Float {
            val rule = PageRenderer.RULED_SPACING
            val around = texts.filter { isAcross(it, box) }
            // How much closer to another line this place is than it should be.
            fun crowding(y: Float) = around.maxOfOrNull {
                val clear = if (it.baselineY <= y) TextSizing.lineDistance(context, fontId, size, it.fontSize)
                    else TextSizing.lineDistance(context, fontId, it.fontSize, size)
                clear - abs(it.baselineY - y)
            } ?: 0f
            if (ruled && (distance == null || distance >= PageRenderer.NOT_RULED * rule)) {
                // The first visible rule is the second one. What was written between two rules stays there.
                val y = ((baseline + 6f) / rule).roundToInt().coerceAtLeast(2) * rule - 6f
                // Tall letters may reach up to the rule above, where they can touch what hangs down from it.
                if (abs(y - baseline) <= minOf(0.3f * rule, 0.28f * size) && crowding(y) <= 0.2f * size) return y
            }
            texts.map { it.baselineY }.filter { abs(it - baseline) <= size * 0.15f }.minByOrNull { abs(it - baseline) }
                ?.takeIf { y -> around.none { it.baselineY == y } }?.let { return it }
            // Rows that nearly touch move apart a little.
            return if (around.any { it.baselineY > baseline }) baseline else baseline + crowding(baseline).coerceIn(0f, TextSizing.ROW_SHIFT * size)
        }

        /** A sketch may still be read as a letter or two, but it has other proportions than those letters. */
        private fun looksWritten(text: String, box: FloatRect, doubt: Float = 1f): Boolean {
            val n = text.count { it.isLetterOrDigit() }
            if (n == 0) return true
            val r = Rect()
            paint(200f).getTextBounds(text, 0, text.length, r)
            val typed = r.width() / r.height().coerceAtLeast(1).toFloat()
            val drawn = box.width / box.height.coerceAtLeast(1f)
            // Fonts give the "1" a flag and a foot, but most people just draw a bar.
            if (n == 1 && typed < 0.4f) return drawn < 0.9f * doubt
            if (n == 1 && drawn < 0.9f && text.any { it in "1Il" }) return true
            val widest = when (n) { 1 -> 2.3f; 2 -> 5f; else -> 3.4f }
            return drawn / typed.coerceAtLeast(0.05f) in 0.28f / doubt..widest * doubt
        }
    }

    /** Whether a word has been converted just now, and nobody has moved or changed it since. */
    private fun isFresh(item: BeautifiedTextItem, fontId: String, now: Long): Boolean =
        item.fontId == fontId && now - item.createdAt <= UNFINISHED_MS && item.eraserPaths.isEmpty() && isAtItsInk(item)

    private fun isAtItsInk(item: BeautifiedTextItem): Boolean =
        item.sourceStrokes.isNotEmpty() && abs(item.sourceStrokes.maxOf { it.rawBounds().right } - item.inkRightX) <= 1f

    private fun shownRight(item: BeautifiedTextItem) = item.x + PageRenderer.textPaintFor(context, item).measureText(item.text)

    /** Baseline of the handwriting that a word was converted from. */
    private fun inkBaseline(item: BeautifiedTextItem): Float? = baselineOf(item.sourceStrokes, item.text, item.fontId)

    private fun baselineOf(ink: List<InkStroke>, text: String, fontId: String): Float? {
        val box = FloatRect.unionAll(ink.map { it.rawBounds() })
        val level = InkLine.of(ink).centeredOn(box.centerX, box.centerY).levelled().centeredOn(-box.centerX, -box.centerY)
        return TextSizing.Look.of(level.strokes)?.let { TextSizing.writtenBaseline(context, fontId, listOf(TextSizing.Written(text, it))) }
    }

    /** The end of a converted word, as it was written and as it is shown. */
    private fun tailOf(item: BeautifiedTextItem): WordTail? {
        val ink = FloatRect.unionAll(item.sourceStrokes.map { it.rawBounds() })
        val drop = item.baselineY - (inkBaseline(item) ?: return null)
        val endDrop = InkLine.of(item.sourceStrokes).slope() * ink.width / 2f
        return WordTail(item, ink, shownRight(item), drop, endDrop).takeIf { abs(drop) <= maxOf(item.fontSize, PageRenderer.RULED_SPACING) }
    }

    private data class LateSign(val mark: InkStroke, val itemId: String, val sign: WordTail.Sign)

    /** Small strokes that look like a full stop or a comma after a converted word. The writer sees type by now, and puts them at the end of that. */
    private fun lateSigns(ink: List<InkStroke>, texts: List<BeautifiedTextItem>, fontId: String, now: Long): List<LateSign> {
        val tails = texts.filter { isFresh(it, fontId, now) && it.text.isNotBlank() && it.text.none(Char::isWhitespace) }.mapNotNull(::tailOf)
        if (tails.isEmpty()) return emptyList()
        val cap = TextSizing.letters(context, fontId, "H").height
        val inOrder = ink.inPenOrder()
        val boxes = inOrder.associate { it.id to it.rawBounds() }
        val signs = inOrder.mapIndexedNotNull { i, mark ->
            val box = boxes.getValue(mark.id)
            val (tail, sign) = tails.filter { it.item.colorArgb == mark.colorArgb && it.item.groupId == mark.groupId }
                .mapNotNull { tail -> tail.signAt(box, cap * tail.item.fontSize)?.let { tail to it } }
                .minByOrNull { abs(it.second.join.gap) } ?: return@mapIndexedNotNull null
            val isPartOfNew = WordTail.isPartOf(
                box, before = inOrder.take(i).map { boxes.getValue(it.id) }, after = inOrder.drop(i + 1).map { boxes.getValue(it.id) },
                gap = sign.join.gap, tall = cap * tail.item.fontSize,
            )
            if (isPartOfNew) null else LateSign(mark, tail.item.id, sign)
        }
        // Half a colon is a full stop, or nothing at all.
        val halves = mutableMapOf<String, LateSign>()
        for (sign in signs) {
            if (sign.mark.id in halves || sign.sign.char !in ".,") continue
            val tall = cap * texts.first { it.id == sign.itemId }.fontSize
            val at = inOrder.indexOf(sign.mark)
            val box = boxes.getValue(sign.mark.id)
            val other = inOrder.withIndex().firstOrNull { (i, stroke) ->
                val half = boxes.getValue(stroke.id)
                stroke.id !in halves && if (i < at) WordTail.isColon(half, box, tall) else i > at && WordTail.isColon(box, half, tall)
            }?.value ?: continue
            val char = if (listOf(box, boxes.getValue(other.id)).all { it.isDot(tall) }) ':' else ';'
            halves[other.id] = LateSign(other, sign.itemId, WordTail.Sign(sign.sign.join, char))
        }
        return signs.filterNot { it.mark.id in halves } + halves.values
    }

    /** Height of the small letters on a row, when there are taller ones to compare them with. */
    private fun xHeightOf(ink: List<InkStroke>): Float? {
        val heights = ink.map { it.rawBounds().height }.filter { it > 14f }.sorted()
        if (heights.size < 3) return null
        return heights[heights.size / 3].takeIf { heights.last() >= it * 1.22f }
    }

    companion object {
        private const val TAG = "LinenBeautify"

        /** The only handwriting Linen reads. */
        const val ENGLISH = "en-US"

        /** How long a converted word can still be finished with more ink. */
        private const val UNFINISHED_MS = 45_000L

        /** How much better the best reading may be than one that makes sense. */
        private const val KNOWN_WORD_LEAD = 0.35f

        /** How likely a bar is an "I" before a word like "am". */
        private const val SURE_ENOUGH = 0.9f

        /** How much the reading of a whole row counts for a number in it, next to the number by itself. */
        private const val ROW_SHARE = 0.3f

        /** How tall a bar may be to be a "1" with nothing else around it. Longer and shorter ones are lines in a drawing. */
        private val BAR_HEIGHT = 14f..1.3f * PageRenderer.RULED_SPACING

        /** Text that differs less in height stands on one line, as a share of the text size. */
        private const val LEVEL = 0.27f

        /** From this gap on, words in a row are columns. */
        private const val COLUMN = 1.4f

        /** Rows that are further apart than this do not belong together. Double-spaced writing still does. */
        internal const val BLOCK_DISTANCE = 2.6f

        /** A title and the notes below it differ at least this much in size, as a factor. */
        private const val OTHER_TEXT = 1.5f
    }

    private fun findRowAnchor(
        box: FloatRect,
        fontId: String,
        candidates: List<BeautifiedTextItem>,
    ): BeautifiedTextItem? {
        var best: BeautifiedTextItem? = null
        var bestDist = Float.POSITIVE_INFINITY
        for (item in candidates) {
            if (item.fontId != fontId || item.text.isBlank()) continue
            val tb = PageRenderer.textBounds(context, item)
            val rowTol = maxOf(item.fontSize, box.height, tb.height) * 0.68f
            val dy = abs(box.centerY - tb.centerY)
            if (dy > rowTol) continue
            val gapRendered = box.left - tb.right
            val gapInk = if (item.inkRightX > 0f) box.left - item.inkRightX else gapRendered
            val maxGap = maxOf(item.fontSize, box.height, 44f) * 3.2f
            if (gapRendered in (-box.height * 0.35f)..maxGap || gapInk in (-box.height * 0.35f)..maxGap) {
                val dist = minOf(abs(gapRendered), abs(gapInk)) + dy
                if (dist < bestDist) {
                    bestDist = dist
                    best = item
                }
            }
        }
        return best
    }

    /** Perimeter coverage alone cannot distinguish a looped letter from a drawing. */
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
        return existingTexts.firstOrNull { item ->
            // Test the entire written word rather than just its center. Allow the
            // descenders to touch the bottom edge of a hand-drawn frame.
            val right = item.x + PageRenderer.textBounds(context, item).width
            box.width >= 2.5f * item.fontSize &&
                box.contains(item.x, item.baselineY - item.fontSize * 0.85f) &&
                box.contains(right, item.baselineY)
        }
    }

    private fun isClosedOval(stroke: InkStroke, box: FloatRect): Boolean {
        val points = stroke.points
        if (points.size < 8 || box.width < 52f || box.height < 36f) return false
        val gap = hypot(points.last().x - points.first().x, points.last().y - points.first().y)
        if (gap > minOf(box.width, box.height) * 0.3f) return false
        val onOval = points.count {
            val x = (it.x - box.centerX) * 2f / box.width
            val y = (it.y - box.centerY) * 2f / box.height
            hypot(x, y) in 0.75f..1.25f
        }
        return onOval >= points.size * 0.9f
    }

    /** A perimeter score alone is high for round letters. Require four long straight sides. */
    private fun isRectangularFrame(strokes: List<InkStroke>): Boolean {
        val b = FloatRect.unionAll(strokes.map { it.rawBounds() })
        if (b.width < 85f || b.height < 60f) return false
        val tolerance = minOf(b.width, b.height) * 0.09f
        var left = 0f
        var right = 0f
        var top = 0f
        var bottom = 0f
        for (stroke in strokes) {
            for (i in 1 until stroke.points.size) {
                val p = stroke.points[i - 1]
                val q = stroke.points[i]
                val dx = abs(q.x - p.x)
                val dy = abs(q.y - p.y)
                if (dy <= dx * 0.22f) {
                    if (maxOf(p.y, q.y) <= b.top + tolerance) top += dx
                    if (minOf(p.y, q.y) >= b.bottom - tolerance) bottom += dx
                } else if (dx <= dy * 0.22f) {
                    if (maxOf(p.x, q.x) <= b.left + tolerance) left += dy
                    if (minOf(p.x, q.x) >= b.right - tolerance) right += dy
                }
            }
        }
        return minOf(left, right) >= b.height * 0.65f && minOf(top, bottom) >= b.width * 0.65f &&
            perimeterPointRatio(strokes, b, 0.12f) > 0.9f
    }

    private fun isSeparator(stroke: InkStroke, lineStrokes: List<InkStroke>): Boolean {
        val b = stroke.rawBounds()
        // Very wide underline spanning MUCH wider than typical words
        if (b.width > 340f && b.height < b.width * 0.08f &&
            (lineStrokes.size == 1 || lineStrokes.none { it.rawBounds().centerY > b.centerY })) return true
        // Very tall margin divider line
        if (b.height > 260f && b.width < b.height * 0.08f && lineStrokes.size == 1) return true
        return false
    }

    fun close() {
        readers.values.forEach { it.close() }
        readers.clear()
    }
}
