package com.noteflow.pad.engine

import com.noteflow.pad.model.BeautifiedTextItem
import com.noteflow.pad.model.FloatRect
import com.noteflow.pad.model.InkStroke
import com.noteflow.pad.model.PageContent
import com.noteflow.pad.model.ShapeItem
import com.noteflow.pad.model.ShapeKind
import com.noteflow.pad.model.StrokePoint
import com.noteflow.pad.model.TextEraserPath
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PickingTest {
    /** Letters are 0.4 of their size wide here. */
    private fun boundsOf(t: BeautifiedTextItem) =
        FloatRect(t.x, t.baselineY - 0.96f * t.fontSize, t.x + 0.4f * t.fontSize * t.text.length, t.baselineY + 0.3f * t.fontSize)

    private fun text(id: String, text: String, x: Float, y: Float, size: Float = 60f, group: String? = null) =
        BeautifiedTextItem(id = id, text = text, x = x, baselineY = y, fontSize = size, groupId = group)

    private fun shape(id: String, kind: ShapeKind, l: Float, t: Float, r: Float, b: Float, group: String? = null) =
        ShapeItem(id = id, kind = kind.id, left = l, top = t, right = r, bottom = b, groupId = group)

    private fun ink(id: String, vararg corners: Pair<Float, Float>) = InkStroke(
        id = id,
        points = corners.toList().zipWithNext().flatMap { (a, b) ->
            List(12) { i -> StrokePoint(a.first + (b.first - a.first) * i / 12, a.second + (b.second - a.second) * i / 12) }
        } + StrokePoint(corners.last().first, corners.last().second),
    )

    private fun oval(id: String, x: Float, y: Float, rx: Float, ry: Float) = InkStroke(
        id = id, points = (0..40).map { val a = it * 2 * Math.PI / 40; StrokePoint(x + rx * cos(a).toFloat(), y + ry * sin(a).toFloat()) },
    )

    private fun picking(texts: List<BeautifiedTextItem> = emptyList(), shapes: List<ShapeItem> = emptyList(), strokes: List<InkStroke> = emptyList()) =
        Picking(PageContent(strokes = strokes, texts = texts, shapes = shapes), boundsOf = ::boundsOf)

    private fun Picking.line(id: String) = lineOf(id).map { it.id }
    private fun Picking.shapeAt(x: Float, y: Float) = (at(x, y, 24f) as? Touched.Shape)?.id

    @Test fun aWordBringsItsWholeLine() {
        val page = picking(
            listOf(
                // "Call" is 96 wide, and the words come in the order in which they were written.
                text("me", "me", 210f, 500f), text("call", "Call", 100f, 500f), text("back", "back", 275f, 508f),
                text("price", "20", 700f, 500f), text("next", "Buy milk", 100f, 580f), text("blank", " ", 380f, 500f),
            ),
        )
        for (word in listOf("call", "me", "back")) assertEquals(listOf("call", "me", "back"), page.line(word))
        assertEquals("a column of its own", listOf("price"), page.line("price"))
        assertEquals("the line below", listOf("next"), page.line("next"))
        assertEquals(emptyList<String>(), page.line("nothing"))
    }

    @Test fun aLineKeepsTogetherWhenOneWordWasMadeLarger() {
        val page = picking(listOf(text("a", "so", 100f, 500f), text("b", "BIG", 160f, 500f, size = 120f), text("c", "now", 330f, 500f)))
        assertEquals(listOf("a", "b", "c"), page.line("c"))
    }

    @Test fun aGroupedWordIsNotAPartOfTheLineBesideIt() {
        val page = picking(listOf(text("a", "in", 100f, 500f, group = "g"), text("b", "out", 160f, 500f)))
        assertEquals(listOf("a"), page.line("a"))
        assertEquals(listOf("b"), page.line("b"))
    }

    @Test fun whereLinesAreCloseTogetherTheNearestOneIsMeant() {
        val rows = List(4) { text("row$it", "some words", 100f, 500f + 56f * it) }
        for (order in listOf(rows, rows.reversed())) {
            for ((i, row) in rows.withIndex()) for (off in listOf(-28f, -14f, -2f)) {
                assertEquals("$off from the baseline", Touched.Text("row$i"), picking(order).at(200f, row.baselineY + off, 24f))
            }
        }
        assertNull("far from all of them", picking(rows).at(200f, 300f, 24f))
    }

    @Test fun aSlopingLineIsOnlyWhereItIsDrawn() {
        val page = picking(shapes = listOf(shape("line", ShapeKind.LINE, 200f, 800f, 700f, 400f), shape("arrow", ShapeKind.ARROW, 200f, 900f, 700f, 900f)))
        assertEquals("line", page.shapeAt(450f, 600f))
        assertEquals("a little beside it", "line", page.shapeAt(462f, 612f))
        assertNull("in the corner of its box", page.shapeAt(260f, 440f))
        assertEquals("arrow", page.shapeAt(450f, 915f))
    }

    @Test fun everyShapeIsFoundOnItsLineAndInside() {
        for (kind in listOf(ShapeKind.RECTANGLE, ShapeKind.ROUNDED_RECT, ShapeKind.CIRCLE, ShapeKind.TRIANGLE)) {
            val page = picking(shapes = listOf(shape("s", kind, 200f, 200f, 600f, 500f)))
            assertEquals("$kind", Touched.Shape("s", isOnLine = true), page.at(400f, 498f, 24f))
            assertEquals("$kind", Touched.Shape("s", isOnLine = false), page.at(400f, 380f, 24f))
            assertNull("$kind", page.at(400f, 560f, 24f))
        }
        assertNull("a corner that a circle leaves free", picking(shapes = listOf(shape("s", ShapeKind.CIRCLE, 200f, 200f, 600f, 500f))).at(210f, 210f, 24f))
    }

    @Test fun theSmallestBoxIsMeantAndTextComesBeforeABox() {
        val page = picking(
            texts = listOf(text("word", "word", 330f, 420f)),
            shapes = listOf(shape("small", ShapeKind.RECTANGLE, 300f, 350f, 460f, 460f), shape("large", ShapeKind.RECTANGLE, 200f, 200f, 900f, 800f)),
        )
        assertEquals(Touched.Text("word"), page.at(370f, 405f, 24f))
        assertEquals("small", page.shapeAt(312f, 372f))
        assertEquals("large", page.shapeAt(700f, 600f))
        assertEquals("the line of a box that is close around a word", Touched.Shape("small", isOnLine = true), page.at(370f, 459f, 24f))
    }

    @Test fun aBoxBringsWhatIsInIt() {
        val page = picking(
            texts = listOf(text("in", "word", 330f, 420f), text("out", "word", 700f, 420f), text("friend", "far", 900f, 900f, group = "g")),
            shapes = listOf(
                shape("box", ShapeKind.RECTANGLE, 300f, 300f, 600f, 600f), shape("inner", ShapeKind.CIRCLE, 340f, 480f, 420f, 560f, group = "g"),
                shape("across", ShapeKind.LINE, 500f, 500f, 800f, 500f), shape("larger", ShapeKind.RECTANGLE, 100f, 100f, 1000f, 1000f),
            ),
            strokes = listOf(ink("scribble", 450f to 520f, 480f to 560f), ink("beside", 640f to 520f, 660f to 560f)),
        )
        val box = shape("box", ShapeKind.RECTANGLE, 300f, 300f, 600f, 600f)
        assertEquals(Pick(setOf("scribble"), setOf("in", "friend"), setOf("box", "inner")), page.withContents(box))
        val line = shape("across", ShapeKind.LINE, 500f, 500f, 800f, 500f)
        assertEquals("a line has no inside", Pick(shapes = setOf("across")), page.withContents(line))
    }

    @Test fun aGroupBringsWhatWasPutIntoItsBox() {
        val page = picking(
            texts = listOf(text("first", "one", 330f, 420f, group = "g"), text("later", "two", 330f, 520f), text("other", "no", 900f, 420f)),
            shapes = listOf(shape("box", ShapeKind.RECTANGLE, 300f, 300f, 600f, 600f, group = "g")),
        )
        assertEquals(Pick(emptySet(), setOf("first", "later"), setOf("box")), page.group("g"))
    }

    @Test fun boxesLinesAndArrowsDrawnByHandCanBeTaken() {
        val box = ink("box", 300f to 300f, 620f to 306f, 614f to 520f, 304f to 512f, 298f to 312f)
        val inside = ink("inside", 420f to 400f, 440f to 440f)
        val sides = listOf(
            ink("top", 300f to 700f, 480f to 704f), ink("right", 482f to 700f, 478f to 790f),
            ink("bottom", 484f to 792f, 298f to 788f), ink("left", 302f to 694f, 304f to 794f),
        )
        val arrow = listOf(ink("shaft", 700f to 400f, 960f to 420f), ink("head", 930f to 395f, 962f to 421f, 926f to 446f))
        val page = picking(strokes = listOf(box, inside) + sides + arrow + oval("oval", 900f, 750f, 120f, 70f))
        fun sketch(x: Float, y: Float) = (page.at(x, y, 20f) as? Touched.Sketch)?.all
        assertEquals("a box with what is in it", Pick(strokes = setOf("box", "inside")), sketch(460f, 303f))
        for ((x, y) in listOf(390f to 702f, 480f to 745f, 303f to 750f)) {
            assertEquals("a box of four lines", Pick(strokes = setOf("top", "right", "bottom", "left")), sketch(x, y))
        }
        assertEquals("an arrow with its head", Pick(strokes = setOf("shaft", "head")), sketch(800f, 408f))
        assertEquals(Pick(strokes = setOf("oval")), sketch(1020f, 750f))
        assertNull("nothing is on the paper inside a drawing", page.at(560f, 420f, 20f))
        val joined = picking(strokes = listOf(box) + sides + ink("link", 460f to 520f, 440f to 698f) + ink("line", 620f to 410f, 830f to 410f))
        fun alone(x: Float, y: Float) = (joined.at(x, y, 20f) as? Touched.Sketch)?.all
        assertEquals("a box without the lines that lead to it", Pick(strokes = setOf("box")), alone(460f, 303f))
        assertEquals(Pick(strokes = setOf("top", "right", "bottom", "left")), alone(390f, 790f))
        assertEquals("a line without the box at its end", Pick(strokes = setOf("line")), alone(760f, 412f))
        val barbs = picking(strokes = listOf(ink("shaft", 300f to 300f, 300f to 480f), ink("one", 300f to 480f, 284f to 456f), ink("two", 301f to 479f, 318f to 455f)))
        assertEquals("a head of two strokes", Pick(strokes = setOf("shaft", "one", "two")), (barbs.at(300f, 380f, 20f) as Touched.Sketch).all)
    }

    @Test fun writingStaysFreeForALassoUntilItIsTapped() {
        // "hello" and "you" on one line, with a dot, and "below" on the next one.
        fun word(id: String, x: Float, y: Float) = listOf(
            ink("$id-h", x to y - 60f, x + 2f to y, x + 4f to y - 26f, x + 22f to y - 24f, x + 24f to y), oval("$id-o", x + 46f, y - 15f, 14f, 15f),
            ink("$id-l", x + 74f to y - 62f, x + 72f to y),
        )
        val first = word("a", 200f, 400f) + word("b", 330f, 404f) + ink("dot", 430f to 398f, 432f to 401f)
        val below = word("c", 200f, 500f)
        val page = picking(strokes = first + below + ink("rule", 200f to 440f, 700f to 442f))
        assertNull(page.at(201f, 380f, 20f))
        assertEquals("the whole line", Pick(strokes = first.map { it.id }.toSet()), page.inkAt(201f, 380f, 20f))
        assertEquals(Pick(strokes = below.map { it.id }.toSet()), page.inkAt(247f, 500f, 20f))
        assertEquals("the line that was drawn under it", Pick(strokes = setOf("rule")), page.inkAt(600f, 445f, 20f))
        assertNull(page.inkAt(900f, 300f, 20f))
        val drawing = Picking(PageContent(strokes = first + ink("rule", 200f to 440f, 700f to 442f)), isDrawing = true, boundsOf = ::boundsOf)
        assertNull("a loop can start anywhere on a drawing", drawing.at(600f, 441f, 20f))
        assertEquals("one stroke of it", Pick(strokes = setOf("a-l")), drawing.inkAt(273f, 360f, 20f))
    }

    @Test fun thingsMoveWithAllThatBelongsToThem() {
        val source = ink("source", 100f to 460f, 160f to 500f)
        val word = text("word", "word", 100f, 500f).copy(
            inkRightX = 160f, sourceStrokes = listOf(source), eraserPaths = listOf(TextEraserPath(5f, listOf(110f), listOf(490f))),
        )
        val a = shape("a", ShapeKind.RECTANGLE, 100f, 100f, 200f, 200f)
        val b = shape("b", ShapeKind.RECTANGLE, 500f, 100f, 600f, 200f)
        val arrow = shape("arrow", ShapeKind.ARROW, 200f, 150f, 500f, 150f).copy(fromShapeId = "a", toShapeId = "b")
        val page = PageContent(strokes = listOf(ink("ink", 0f to 0f, 10f to 10f)), texts = listOf(word), shapes = listOf(a, b, arrow))

        val moved = page.moved(Pick(setOf("ink"), setOf("word"), setOf("b")), 30f, 40f)
        assertEquals(30f to 40f, moved.strokes.single().points.first().let { it.x to it.y })
        val text = moved.texts.single()
        assertEquals(listOf(130f, 540f, 190f), listOf(text.x, text.baselineY, text.inkRightX))
        assertEquals(130f to 500f, text.sourceStrokes.single().points.first().let { it.x to it.y })
        assertEquals(140f to 530f, text.eraserPaths.single().let { it.xs.single() to it.ys.single() })
        val follows = moved.shapes.single { it.id == "arrow" }
        assertEquals("the arrow follows its box", listOf(200f, 150f, 530f, 190f), follows.run { listOf(left, top, right, bottom) })

        val loose = page.moved(Pick(shapes = setOf("arrow")), 30f, 40f).shapes.single { it.id == "arrow" }
        assertEquals("an arrow that is dragged away comes loose", listOf(230f, 190f, 530f, 190f), loose.run { listOf(left, top, right, bottom) })
        assertTrue(loose.fromShapeId == null && loose.toShapeId == null)

        val steps = (1..10).fold(page) { now, _ -> now.moved(Pick(texts = setOf("word")), 3f, 4f, withInk = false) }
        assertEquals("the ink waits for the end of a drag", source, steps.texts.single().sourceStrokes.single())
        assertEquals(text, steps.withInkMoved(setOf("word"), 30f, 40f).texts.single())
    }

    @Test fun nothingIsDraggedOutOfReach() {
        val moving = Moving(Pick(texts = setOf("a")), FloatRect(100f, 200f, 300f, 260f), pageWidth = 1240f, pageHeight = 1754f)
        assertEquals(30f to -20f, moving.step(30f, -20f))
        assertEquals("a part of it stays on the page", -282f to 0f, moving.step(-900f, 0f))
        assertEquals("and it waits there for the pen", 0f to 0f, moving.step(100f, 0f))
        assertEquals("until that is back", 270f to 0f, moving.step(788f, 0f))
        assertEquals(18f to -20f, moving.x to moving.y)
        moving.step(5000f, 5000f)
        assertEquals(1240f - 48f - 100f to 1754f - 48f - 200f, moving.x to moving.y)
        val gone = Moving(Pick(), FloatRect(2000f, 100f, 2100f, 140f), pageWidth = 1240f, pageHeight = 1754f)
        assertEquals("what is off the page already can only come back", 0f to 0f, gone.step(50f, 0f))
        assertEquals(-150f to 0f, gone.step(-200f, 0f))
    }

    @Test fun wordsAreCopiedLineByLine() {
        val words = listOf(text("c", "you", 300f, 402f), text("a", "How", 100f, 400f), text("d", "Fine", 100f, 480f), text("b", "are", 200f, 397f))
        assertEquals(listOf(listOf("How", "are", "you"), listOf("Fine")), linesOf(words).map { line -> line.map { it.text } })
        assertEquals(emptyList<Any>(), linesOf(emptyList()))
    }

    @Test fun strokesInBeautifyBoxCapturesHandwritingAndIgnoresHighlightersAndOuterFrames() {
        val wordA = ink("word-a", 210f to 320f, 290f to 325f)
        val dotI = InkStroke(id = "dot-i", points = listOf(StrokePoint(245f, 296f)))
        val highlighter = ink("hl", 200f to 322f, 310f to 322f).copy(tool = com.noteflow.pad.model.EditorTool.HIGHLIGHTER.name)
        val neighbor = ink("word-b", 355f to 320f, 450f to 325f)
        val outerFrame = ink("frame", 50f to 100f, 800f to 100f, 800f to 600f, 50f to 600f, 50f to 100f)

        val picked = strokesInBeautifyBox(
            listOf(wordA, dotI, highlighter, neighbor, outerFrame),
            FloatRect(195f, 298f, 320f, 355f),
        )
        assertEquals(setOf("word-a", "dot-i"), picked)
    }

    @Test fun wordInkAtNarrowsToSingleHandwrittenWordAndUnlimitedMovingIsUnbounded() {
        val w1a = ink("w1a", 100f to 300f, 135f to 340f)
        val w1b = ink("w1b", 142f to 305f, 175f to 340f)
        val w1dot = InkStroke(id = "w1dot", points = listOf(StrokePoint(145f, 288f)))
        // Normal inter-word space on the same line (175 -> 212 = 37px: > 0.28 * tall word split, <= 1.3 * tall line join)
        val w2 = ink("w2", 212f to 300f, 285f to 340f)
        val p = picking(strokes = listOf(w1a, w1b, w1dot, w2))

        assertEquals(setOf("w1a", "w1b", "w1dot", "w2"), p.inkAt(140f, 320f, 20f)?.strokes)
        assertEquals(setOf("w1a", "w1b", "w1dot"), p.wordInkAt(140f, 320f, 20f)?.strokes)
        assertEquals(setOf("w2"), p.wordInkAt(245f, 320f, 20f)?.strokes)

        val freeMove = Moving(Pick(strokes = setOf("w2")), FloatRect(212f, 300f, 285f, 340f), 1240f, 1754f, unlimited = true)
        assertEquals(-1800f to -950f, freeMove.step(-1800f, -950f))
        assertEquals(4200f to 3600f, freeMove.step(4200f, 3600f))
    }
}
