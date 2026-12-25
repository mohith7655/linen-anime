package com.noteflow.pad.model

import androidx.annotation.Keep
import java.util.UUID

/**
 * The 9 realistic vertical stylus tools shown in Image 5, plus Text (A+ from Images 6-7).
 */
enum class EditorTool(
    val label: String,
    val defaultWidth: Float,
    val defaultAlpha: Float = 1f,
    val isDrawingTool: Boolean = true,
) {
    BALLPOINT("Pen", defaultWidth = 3.2f),
    PENCIL("Pencil", defaultWidth = 2.6f, defaultAlpha = 0.78f),
    FOUNTAIN("Fountain", defaultWidth = 3.8f),
    HIGHLIGHTER("Highlighter", defaultWidth = 22f, defaultAlpha = 0.34f),
    BRUSH("Brush", defaultWidth = 8.5f),
    RAINBOW("Glow", defaultWidth = 5.2f),
    AI_PEN("Rainbow pen", defaultWidth = 3.2f),
    FINELINER("Fineliner", defaultWidth = 1.9f),
    ERASER("Eraser", defaultWidth = 24f, isDrawingTool = false),
    LASSO("Select", defaultWidth = 1f, isDrawingTool = false),
    RULER("Ruler", defaultWidth = 1f, isDrawingTool = false),
    TEXT("Text", defaultWidth = 1f, isDrawingTool = false),
    EYEDROPPER("Eyedropper", defaultWidth = 1f, isDrawingTool = false),
}

enum class EraserMode(val label: String) {
    PIXEL("Pixel eraser"),
    STROKE("Stroke eraser"),
}

data class RulerState(
    val visible: Boolean = false,
    val centerX: Float = 640f,
    val centerY: Float = 620f,
    val angleDeg: Float = 0f,
    val length: Float = 960f,
    val halfThickness: Float = 54f,
    /** The length it goes back to when it reaches across the screen and one of its ends is tapped. */
    val shortLength: Float = 960f,
    /** Where its scale begins, along the ruler from its middle. The marks keep their place on the paper while an end is pulled. */
    val scaleOrigin: Float = 0f,
)

data class CanvasClipboard(
    val strokes: List<InkStroke> = emptyList(),
    val texts: List<BeautifiedTextItem> = emptyList(),
    val shapes: List<ShapeItem> = emptyList(),
) {
    val isEmpty: Boolean get() = strokes.isEmpty() && texts.isEmpty() && shapes.isEmpty()
}

enum class PaperTemplate(val id: String, val label: String) {
    BLANK("blank", "Blank"),
    DOTTED("dotted", "Dotted"),
    LINED("lined", "Ruled"),
    GRID("grid", "Grid");

    companion object {
        fun fromId(id: String?): PaperTemplate = entries.firstOrNull { it.id == id } ?: GRID
    }
}

enum class PaperColor(val id: String, val label: String, val bgArgb: Long, val lineArgb: Long, val defaultInkArgb: Long) {
    WHITE("white", "White", 0xFFFFFDF8, 0xFFDAD1BC, 0xFF111111),
    CREAM("cream", "Cream", 0xFFF6EFE0, 0xFFDDD2BA, 0xFF1A1815),
    BLACK("black", "Dark", 0xFF151412, 0xFF2B2823, 0xFFFFFBF0);

    companion object {
        fun fromId(id: String?): PaperColor = entries.firstOrNull { it.id == id } ?: BLACK
    }
}

enum class AspectRatioOption(
    val id: String,
    val label: String,
    val pageWidth: Float,
    val pageHeight: Float,
    val isLandscape: Boolean = false,
) {
    A4("a4", "A4 Portrait", 1240f, 1754f),
    A4_LAND("a4_land", "A4 Landscape", 1754f, 1240f, isLandscape = true),
    A5("a5", "A5 Portrait", 1050f, 1485f),
    A5_LAND("a5_land", "A5 Landscape", 1485f, 1050f, isLandscape = true),
    LETTER("letter", "US Letter", 1275f, 1650f),
    LETTER_LAND("letter_land", "Letter Landscape", 1650f, 1275f, isLandscape = true),
    TABLET_16_10("tablet_16_10", "16:10 Landscape", 1600f, 1000f, isLandscape = true),
    NOTE_4_3("note_4_3", "4:3 Landscape", 1440f, 1080f, isLandscape = true),
    SQUARE("square", "Square", 1280f, 1280f),
    /** Legacy alias kept only for backwards-compatible deserialization; hidden from pickers and mapped to A4 in fromId(). */
    UNLIMITED("unlimited", "A4 Portrait", 1240f, 1754f);

    companion object {
        val selectableOptions: List<AspectRatioOption>
            get() = entries.filter { it != UNLIMITED }

        fun fromId(id: String?): AspectRatioOption =
            if (id.isNullOrBlank() || id == UNLIMITED.id) A4
            else entries.firstOrNull { it.id == id } ?: A4
    }
}

enum class BeautifyFont(
    val id: String,
    val label: String,
    /** Some faces look larger than others at the same size. Lists of fonts even that out. */
    val fit: Float = 1f,
    /** A font that is no longer offered keeps rendering in notes that already use it. */
    val offered: Boolean = true,
) {
    CAVEAT("caveat", "Caveat"),
    PATRICK_HAND("patrick_hand", "Patrick Hand"),
    DANCING_SCRIPT("dancing_script", "Dancing Script"),
    DM_SANS("dm_sans", "DM Sans", fit = 0.9f),
    INTER("inter", "Inter", fit = 0.88f),
    BRICOLAGE("bricolage", "Bricolage", fit = 0.86f),
    NOTO_SERIF("noto_serif", "Noto Serif", fit = 0.9f),
    JETBRAINS_MONO("jetbrains_mono", "JetBrains Mono", fit = 0.8f),
    KALAM("kalam", "Kalam", offered = false);

    companion object {
        val choices: List<BeautifyFont> = entries.filter { it.offered }

        fun fromId(id: String?): BeautifyFont = entries.firstOrNull { it.id == id } ?: CAVEAT

        /** The font for new text. Notes made with a retired font keep it, new writing does not. */
        fun choiceFor(id: String?): BeautifyFont = fromId(id).takeIf { it.offered } ?: CAVEAT
    }
}

/** How large converted handwriting is set. [capHeight] is that of the capitals in page units, null follows the handwriting. */
data class TextSizeChoice(val capHeight: Float?) {
    val id: String get() = capHeight?.toString() ?: "match"

    companion object {
        val MATCH = TextSizeChoice(null)

        const val SMALLEST = 14f
        /** Fits the lines of a ruled page. */
        const val ORDINARY = 31f
        const val LARGEST = 100f

        /** Earlier versions had only these. */
        private val NAMED = mapOf("small" to 22f, "medium" to ORDINARY, "large" to 46f)

        fun fromId(id: String?): TextSizeChoice =
            (NAMED[id] ?: id?.toFloatOrNull()?.takeIf { it.isFinite() })?.let { TextSizeChoice(it.coerceIn(SMALLEST, LARGEST)) } ?: MATCH
    }
}

enum class ShapeKind(val id: String, val label: String) {
    RECTANGLE("rect", "Rectangle"),
    ROUNDED_RECT("rounded_rect", "Rounded Box"),
    CIRCLE("circle", "Circle / Oval"),
    LINE("line", "Line"),
    ARROW("arrow", "Arrow"),
    TRIANGLE("triangle", "Triangle");

    companion object {
        fun fromId(id: String?): ShapeKind = entries.firstOrNull { it.id == id } ?: RECTANGLE
    }
}

enum class AppThemeMode(val id: String, val label: String) {
    LIGHT("light", "Light"),
    DARK("dark", "Dark");

    companion object {
        fun fromId(id: String?): AppThemeMode = if (id == DARK.id) DARK else LIGHT
    }
}

enum class DriveSyncStatus(val id: String) {
    IDLE("idle"),
    PENDING("pending"),
    SYNCED("synced"),
    ERROR("error");

    companion object {
        fun fromId(id: String?): DriveSyncStatus = entries.firstOrNull { it.id == id } ?: IDLE
    }
}

@Keep
data class StrokePoint(
    val x: Float = 0f,
    val y: Float = 0f,
    val pressure: Float = 0.5f,
    val t: Long = 0L,
    val tilt: Float = 0f,
)

@Keep
data class InkStroke(
    val id: String = UUID.randomUUID().toString(),
    val tool: String = EditorTool.BALLPOINT.name,
    val colorArgb: Long = 0xFFE8E6E3,
    val width: Float = 3.2f,
    val alpha: Float = 1f,
    val points: List<StrokePoint> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    /** Shared ID when attached to a word/frame component so they select & move as one. */
    val groupId: String? = null,
) {
    /** Ink that runs through the colours of the rainbow instead of [colorArgb]. */
    val isRainbow: Boolean get() = tool == EditorTool.AI_PEN.name || tool == EditorTool.RAINBOW.name

    fun bounds(): FloatRect {
        if (points.isEmpty()) return FloatRect.EMPTY
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (p in points) {
            if (p.x < minX) minX = p.x
            if (p.y < minY) minY = p.y
            if (p.x > maxX) maxX = p.x
            if (p.y > maxY) maxY = p.y
        }
        val pad = width * 0.6f
        return FloatRect(minX - pad, minY - pad, maxX + pad, maxY + pad)
    }

    fun rawBounds(): FloatRect {
        if (points.isEmpty()) return FloatRect.EMPTY
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (p in points) {
            if (p.x < minX) minX = p.x
            if (p.y < minY) minY = p.y
            if (p.x > maxX) maxX = p.x
            if (p.y > maxY) maxY = p.y
        }
        return FloatRect(minX, minY, maxX, maxY)
    }
}

@Keep
data class TextEraserPath(
    val radius: Float = 14f,
    val xs: List<Float> = emptyList(),
    val ys: List<Float> = emptyList(),
)

@Keep
data class BeautifiedTextItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "",
    val x: Float = 0f,
    /** Baseline Y position in page coordinates so beautified words stay neatly aligned! */
    val baselineY: Float = 0f,
    val fontSize: Float = 40f,
    val colorArgb: Long = 0xFFE8E6E3,
    val alpha: Float = 1f,
    val fontId: String = BeautifyFont.CAVEAT.id,
    val bold: Boolean = false,
    /** Original ink strokes preserved so the user can tap "Revert to ink" or Undo cleanly. */
    val sourceStrokes: List<InkStroke> = emptyList(),
    /** Track right edge of original ink so follow-up words append seamlessly on the same line. */
    val inkRightX: Float = 0f,
    val inkHeight: Float = 0f,
    val createdAt: Long = System.currentTimeMillis(),
    /** Shared ID when wrapped by an attached shape frame so word + shape move as one component. */
    val groupId: String? = null,
    /** Pixel-level circular brush mask paths punched directly out of the rendered letters! */
    val eraserPaths: List<TextEraserPath> = emptyList(),
    /** Top alternative recognition candidates saved for 1-tap correction anytime. */
    val alternatives: List<String> = emptyList(),
    /** How likely the reader found the text as it was read, and each of the [alternatives]. From 0 to 1. */
    val chances: Map<String, Float> = emptyMap(),
    /** Written with the rainbow pen, so the letters keep its colours instead of [colorArgb]. */
    val rainbow: Boolean = false,
)

@Keep
data class ShapeItem(
    val id: String = UUID.randomUUID().toString(),
    val kind: String = ShapeKind.RECTANGLE.id,
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 160f,
    val bottom: Float = 120f,
    val strokeColorArgb: Long = 0xFFE8E6E3,
    val strokeWidth: Float = 3.5f,
    val alpha: Float = 1f,
    /** Shared ID linking this shape to a wrapped word so they select & move as one component. */
    val groupId: String? = null,
    /** Optional endpoint shape IDs for smart arrows that stay glued when either shape moves! */
    val fromShapeId: String? = null,
    val toShapeId: String? = null,
)

@Keep
data class EmbeddedImageItem(
    val id: String = UUID.randomUUID().toString(),
    val x: Float = 80f,
    val y: Float = 80f,
    val width: Float = 360f,
    val height: Float = 260f,
    /** Small compressed JPEG base64 kept compact so notes remain portable & Firestore Spark-friendly. */
    val jpegBase64: String = "",
)

@Keep
data class PageContent(
    val strokes: List<InkStroke> = emptyList(),
    val texts: List<BeautifiedTextItem> = emptyList(),
    val shapes: List<ShapeItem> = emptyList(),
    val images: List<EmbeddedImageItem> = emptyList(),
    /** Optional per-page aspect ratio mirrored inside gzipped payload so Firestore rules need zero edits. */
    val aspectRatio: String? = null,
    /** Optional chapter grouping mirrored inside gzipped payload so Firestore rules need zero edits. */
    val chapterId: String? = null,
    val chapterTitle: String? = null,
    /** True when this notebook page is an expandable 2D Unlimited Canvas (mirrored inside gzipped payload). */
    val unlimitedCanvas: Boolean = false,
)

@Keep
data class PageData(
    val id: String = UUID.randomUUID().toString(),
    val index: Int = 0,
    val paperTemplate: String = PaperTemplate.GRID.id,
    val paperColor: String = PaperColor.BLACK.id,
    /** Optional per-page paper size/orientation (null falls back to NoteMeta.aspectRatio for legacy pages). */
    val aspectRatio: String? = null,
    val content: PageContent = PageContent(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val isUnlimitedCanvas: Boolean get() = content.unlimitedCanvas

    fun effectiveAspectRatio(fallbackNoteAspectRatio: String): AspectRatioOption =
        AspectRatioOption.fromId(aspectRatio ?: content.aspectRatio ?: fallbackNoteAspectRatio)
}

enum class NotebookCoverStyle(val id: String, val label: String) {
    CLASSIC("classic", "Classic"),
    GRID("grid", "Grid"),
    SPINE("spine", "Spine"),
    MINIMAL("minimal", "Minimal"),
    CORNER("corner", "Accent"),
    DIAGONAL("diagonal", "Stripe");

    companion object {
        fun fromId(id: String?): NotebookCoverStyle = entries.firstOrNull { it.id == id } ?: SPINE
    }
}

enum class NotebookCoverIcon(val id: String, val label: String) {
    BOOK("book", "Book"),
    PEN("pen", "Notes"),
    SCHOOL("school", "Study"),
    LIGHTBULB("lightbulb", "Ideas"),
    WORK("work", "Work"),
    STAR("star", "Star"),
    SCIENCE("science", "Science"),
    GLOBE("globe", "World");

    companion object {
        fun fromId(id: String?): NotebookCoverIcon = entries.firstOrNull { it.id == id } ?: BOOK
    }
}

val NOTEBOOK_COVER_SWATCHES = listOf(
    "#1E3A8A", // Deep Navy
    "#065F46", // Forest Emerald
    "#7F1D1D", // Burgundy Wine
    "#4C1D95", // Royal Indigo
    "#9A3412", // Terracotta Rust
    "#1F2937", // Slate Steel
    "#18181B", // Obsidian Leather
    "#D6C7B2", // Warm Cream Linen
)

@Keep
data class NotebookMeta(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "Quick Notes",
    val colorHex: String = "#1E3A8A",
    val coverStyle: String = NotebookCoverStyle.SPINE.id,
    val coverIcon: String = NotebookCoverIcon.BOOK.id,
    val paperTemplate: String = PaperTemplate.GRID.id,
    val paperColor: String = PaperColor.BLACK.id,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val archived: Boolean = false,
)

@Keep
data class NoteMeta(
    val id: String = UUID.randomUUID().toString(),
    val notebookId: String? = null,
    val title: String = "Untitled Note",
    val paperTemplate: String = PaperTemplate.GRID.id,
    val paperColor: String = PaperColor.BLACK.id,
    val aspectRatio: String = AspectRatioOption.A4.id,
    val pageCount: Int = 1,
    val previewText: String = "",
    val autoBeautify: Boolean = true,
    val driveFileId: String? = null,
    val drivePdfUpdatedAt: Long? = null,
    val driveSyncStatus: String = DriveSyncStatus.IDLE.id,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val archived: Boolean = false,
    /** Standalone handwriting sheet. Older standalone documents are drawing canvases. */
    val singlePageNote: Boolean = false,
)

@Keep
data class UserPrefs(
    val displayName: String? = null,
    val email: String? = null,
    val photoUrl: String? = null,
    val driveFolderId: String? = null,
    val autoDrivePdf: Boolean = true,
    val drawWithFingers: Boolean = false,
    val twoFingerUndo: Boolean = true,
    val preferredFont: String = BeautifyFont.CAVEAT.id,
    val pauseMs: Int = 1500,
    val updatedAt: Long = System.currentTimeMillis(),
    val detectShapes: Boolean = false,
    /** Local only, never sent to Firestore. */
    val textSize: String = TextSizeChoice.MATCH.id,
    /** Converts handwriting while you write. One switch for every note, so off stays off. Local only. */
    val autoBeautify: Boolean = true,
    /** Local-only app UI theme override (`light` | `dark`, defaults to `light`); never sent to Firestore. */
    val themeMode: String = AppThemeMode.LIGHT.id,
    /** The page fills the width of the screen and stays there. Local only. */
    val fullScreenPage: Boolean = false,
    /** Who writes on this tablet at the moment. Local only, because someone else can be writing on another one. */
    val profileId: String = "main",
    /** User-customized 3-slot ink palettes per paper color (null falls back to LinenInks.defaultsFor). Local only. */
    val whiteInkPresets: List<Long>? = null,
    val blackInkPresets: List<Long>? = null,
    val creamInkPresets: List<Long>? = null,
)

data class FloatRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
    val isEmpty: Boolean get() = !left.isFinite() || right < left || bottom < top

    fun intersects(other: FloatRect): Boolean {
        if (isEmpty || other.isEmpty) return false
        return left <= other.right && right >= other.left && top <= other.bottom && bottom >= other.top
    }

    fun contains(px: Float, py: Float): Boolean =
        !isEmpty && px in left..right && py in top..bottom

    fun expand(amount: Float): FloatRect =
        if (isEmpty) this else FloatRect(left - amount, top - amount, right + amount, bottom + amount)

    companion object {
        val EMPTY = FloatRect(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)

        fun unionAll(rects: List<FloatRect>): FloatRect {
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            for (r in rects) {
                if (r.isEmpty) continue
                if (r.left < minX) minX = r.left
                if (r.top < minY) minY = r.top
                if (r.right > maxX) maxX = r.right
                if (r.bottom > maxY) maxY = r.bottom
            }
            return if (minX.isFinite()) FloatRect(minX, minY, maxX, maxY) else EMPTY
        }
    }
}
