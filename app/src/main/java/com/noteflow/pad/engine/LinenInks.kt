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

    /** [argb] as it is on the other paper if it is one of the legacy inks, and any other color as it is. */
    fun adapt(argb: Long, blackPaper: Boolean): Long =
        all.firstOrNull { it.on(!blackPaper) == argb }?.on(blackPaper) ?: argb

    /** Maps one of the default 3-role paper inks to its counterpart on [targetPaper], or returns null if not a role ink. */
    fun adaptRoleForPaper(argb: Long, targetPaper: PaperColor): Long? =
        quick.firstOrNull { it.matches(argb) }?.on(targetPaper)
}
