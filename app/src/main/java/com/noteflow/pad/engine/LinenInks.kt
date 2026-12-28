package com.noteflow.pad.engine

import com.noteflow.pad.model.PaperColor

/** An ink, and what it becomes on White, Black, and Cream paper so that it stays harmonious and readable everywhere. */
class LinenInk(
    val label: String,
    val onLight: Long,
    val onBlack: Long,
    val onCream: Long = onLight,
) {
    fun on(blackPaper: Boolean): Long = if (blackPaper) onBlack else onLight

    fun on(paper: PaperColor): Long = when (paper) {
        PaperColor.WHITE -> onLight
        PaperColor.BLACK -> onBlack
        PaperColor.CREAM -> onCream
    }

    fun matches(argb: Long): Boolean = argb == onLight || argb == onBlack || argb == onCream
}

/** Three inks that go together on one kind of paper: for the main notes, for headings and key terms, and for highlights and alerts. */
class InkPalette(val name: String, val inks: List<NamedInk>)

class NamedInk(val label: String, val argb: Long)

private fun palette(name: String, vararg inks: Pair<String, Long>) = InkPalette(name, inks.map { (label, argb) -> NamedInk(label, argb) })

/** Default paper-matched writing palettes and legacy design inks. */
object LinenInks {
    val Sumi = LinenInk("Sumi black", 0xFF1A1A1FL, 0xFFF0F0F2L)
    private val Indigo = LinenInk("Faded indigo", 0xFF4A5866L, 0xFF8A99A8L)
    private val Clay = LinenInk("Muted clay", 0xFF8C685DL, 0xFFC29E93L)

    /** Legacy six design inks preserved so existing notes adapt cleanly between light and dark paper. */
    val all = listOf(
        Sumi,
        LinenInk("Graphite", 0xFF636366L, 0xFF9A9A9FL),
        Indigo,
        LinenInk("Dried sage", 0xFF5D6B5EL, 0xFF94A695L),
        Clay,
        LinenInk("Warm taupe", 0xFF8E8579L, 0xFFB8AFA3L),
    )

    /**
     * 1. Main Notes · 2. Headings & Key Terms · 3. Highlights & Alerts:
     * - White Paper: Dark Blue · Deep Green · Red
     * - Black Paper: Opaque White · Pastel Yellow · Neon Pink
     * - Cream Paper: Dark Brown · Forest Green · Burgundy
     */
    val MainNotes = LinenInk(
        label = "Main Notes",
        onLight = 0xFF163A70L, // Dark Blue
        onBlack = 0xFFFFFFFFL, // Opaque White
        onCream = 0xFF432818L, // Dark Brown
    )
    val Headings = LinenInk(
        label = "Headings & Key Terms",
        onLight = 0xFF0F5E36L, // Deep Green
        onBlack = 0xFFFFE57FL, // Pastel Yellow
        onCream = 0xFF23532AL, // Forest Green
    )
    val Highlights = LinenInk(
        label = "Highlights & Alerts",
        onLight = 0xFFD32F2FL, // Red
        onBlack = 0xFFFF3D9AL, // Neon Pink
        onCream = 0xFF801830L, // Burgundy
    )

    /** What the three color circles in the top bar hold by default for each paper color. */
    val quick = listOf(MainNotes, Headings, Highlights)

    fun defaultsFor(paper: PaperColor): List<Long> = quick.map { it.on(paper) }

    private val whitePalettes = listOf(
        palette("Classic Scholar", "Black" to 0xFF1A1A1AL, "Navy Blue" to 0xFF1B3F73L, "Crimson Red" to 0xFFC4262EL),
        palette("Cool & Calm", "Slate Gray" to 0xFF6B747EL, "Royal Blue" to 0xFF2A4FAEL, "Teal" to 0xFF1C8089L),
        palette("Warm & Earthy", "Espresso Brown" to 0xFF4E3223L, "Olive Green" to 0xFF61703AL, "Burnt Orange" to 0xFFC5622AL),
        palette("Modern Minimal", "Charcoal" to 0xFF3A3D40L, "Deep Purple" to 0xFF5E3A80L, "Coral Magenta" to 0xFFC8447AL),
    )
    private val blackPalettes = listOf(
        palette("Cyber Neon", "Opaque White" to 0xFFFFFFFFL, "Electric Cyan" to 0xFF3CCBEFL, "Neon Lime" to 0xFFB4EE3CL),
        palette("Soft Pastel", "Ivory Cream" to 0xFFF5E8C8L, "Lavender" to 0xFFC6B2EAL, "Peach Pink" to 0xFFF7A1A8L),
        palette("Luxury Metallic", "Metallic Silver" to 0xFFB4B7BAL, "Metallic Gold" to 0xFFD4AE55L, "Rose Gold" to 0xFFD9978AL),
        palette("Mint & Sky", "Pale Gray" to 0xFFC9CCCBL, "Mint Green" to 0xFF8FD6B4L, "Sky Blue" to 0xFF86C5EEL),
    )
    private val creamPalettes = listOf(
        palette("Vintage Library", "Sepia Brown" to 0xFF5A3A28L, "Deep Navy" to 0xFF1F3B66L, "Maroon Wine" to 0xFF7E1F3AL),
        palette("Autumn Study", "Charcoal Gray" to 0xFF474747L, "Moss Green" to 0xFF66703BL, "Terracotta Rust" to 0xFFB9532FL),
        palette("Muted Aesthetic", "Warm Black" to 0xFF26211FL, "Dusty Blue" to 0xFF5F83A3L, "Mustard Ochre" to 0xFFB98724L),
        palette("Royal Warmth", "Dark Espresso" to 0xFF452A22L, "Deep Plum" to 0xFF5B2A5EL, "Burnt Sienna" to 0xFF96402AL),
    )

    /** What the "Default" tab of the color panel offers on [paper]. */
    fun palettesFor(paper: PaperColor): List<InkPalette> = when (paper) {
        PaperColor.WHITE -> whitePalettes
        PaperColor.BLACK -> blackPalettes
        PaperColor.CREAM -> creamPalettes
    }

    /** [argb] as it is on the other paper if it is one of the legacy inks, and any other color as it is. */
    fun adapt(argb: Long, blackPaper: Boolean): Long =
        all.firstOrNull { it.on(!blackPaper) == argb }?.on(blackPaper) ?: argb

    /** Maps one of the default 3-role paper inks to its counterpart on [targetPaper], or returns null if not a role ink. */
    fun adaptRoleForPaper(argb: Long, targetPaper: PaperColor): Long? =
        quick.firstOrNull { it.matches(argb) }?.on(targetPaper)
}
