package com.noteflow.pad.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The line icons of the interface, on a grid of 24 by 24. */
object LinenIcons {
    // Parts that several icons share
    private const val STAR = "M16.25 3.25Q17.6 6.4 20.75 7.75Q17.6 9.1 16.25 12.25Q14.9 9.1 11.75 7.75Q14.9 6.4 16.25 3.25z"
    private const val PAGE_ENDS = "M6 5A2 2 0 0 1 8 3H16A2 2 0 0 1 18 5 M6 19A2 2 0 0 0 8 21H16A2 2 0 0 0 18 19"
    private const val LETTER_A = "M3 18.5L7.03 7.52A1.3 1.3 0 0 1 9.47 7.52L13.5 18.5 M4.8 14H11.7"
    private const val RIBBON =
        "M6 6.5A3 3 0 0 1 9 3.5H15A3 3 0 0 1 18 6.5V19.13A0.9 0.9 0 0 1 16.54 19.83 " +
            "L12.81 16.85A1.3 1.3 0 0 0 11.19 16.85L7.46 19.83A0.9 0.9 0 0 1 6 19.13z"
    private const val SHEET = "M13 3H8A3 3 0 0 0 5 6V18A3 3 0 0 0 8 21H16A3 3 0 0 0 19 18V9L13 3V7.8A1.2 1.2 0 0 0 14.2 9H19"
    private const val OPEN_CLOUD = "M4.1 16.15A3.75 3.75 0 0 1 6.06 9.81A5.75 5.75 0 1 1 17.45 9.76A3.75 3.75 0 0 1 19.9 16.15"

    // Editor bars
    val Back: ImageVector by lazy { icon("Back", "M4.4 12H20 M10.1 5.5Q6.96 7.94 4.52 11.08Q3.81 12 4.52 12.92Q6.96 16.06 10.1 18.5", mirrored = true) }
    val Pages: ImageVector by lazy {
        icon(
            "Pages",
            "M4 6A2 2 0 0 1 6 4H8A2 2 0 0 1 10 6V8A2 2 0 0 1 8 10H6A2 2 0 0 1 4 8z " +
                "M14 6A2 2 0 0 1 16 4H18A2 2 0 0 1 20 6V8A2 2 0 0 1 18 10H16A2 2 0 0 1 14 8z " +
                "M4 16A2 2 0 0 1 6 14H8A2 2 0 0 1 10 16V18A2 2 0 0 1 8 20H6A2 2 0 0 1 4 18z " +
                "M14 16A2 2 0 0 1 16 14H18A2 2 0 0 1 20 16V18A2 2 0 0 1 18 20H16A2 2 0 0 1 14 18z"
        )
    }
    val Undo: ImageVector by lazy {
        icon(
            "Undo",
            "M4.4 8.8C8 8.4 11.6 8.3 14.2 8.7C17.8 9.3 20 11.5 20 14.4C20 17.8 17.2 20 13.4 20C11.9 20 10.6 19.8 9.4 19.3 " +
                "M8.3 4.1Q6.06 5.64 4.52 7.88Q3.89 8.8 4.52 9.72Q6.06 11.96 8.3 13.5",
            mirrored = true
        )
    }
    val Redo: ImageVector by lazy {
        icon(
            "Redo",
            "M19.6 8.8C16 8.4 12.4 8.3 9.8 8.7C6.2 9.3 4 11.5 4 14.4C4 17.8 6.8 20 10.6 20C12.1 20 13.4 19.8 14.6 19.3 " +
                "M15.7 4.1Q17.94 5.64 19.48 7.88Q20.11 8.8 19.48 9.72Q17.94 11.96 15.7 13.5",
            mirrored = true
        )
    }
    val PageAdd: ImageVector by lazy {
        icon("PageAdd", "M17 9.8V6A3 3 0 0 0 14 3H7A3 3 0 0 0 4 6V18A3 3 0 0 0 7 21H11 M17 14V21 M13.5 17.5H20.5")
    }
    val ChapterAdd: ImageVector by lazy {
        icon(
            "ChapterAdd",
            "M3 7.5A2.5 2.5 0 0 1 5.5 5H9.6L11.6 7.5H18.5A2.5 2.5 0 0 1 21 10V11 " +
                "M3 7.5V17.5A2.5 2.5 0 0 0 5.5 20H11.5 M17.5 14V21 M14 17.5H21",
        )
    }
    val Share: ImageVector by lazy {
        icon(
            "Share",
            "M8 10.5H7.5A3 3 0 0 0 4.5 13.5V18A3 3 0 0 0 7.5 21H16.5A3 3 0 0 0 19.5 18V13.5A3 3 0 0 0 16.5 10.5H16 M12 3.4V15 " +
                "M15.8 6.4Q14.5 4.68 12.78 3.38Q12 2.79 11.22 3.38Q9.5 4.68 8.2 6.4"
        )
    }
    val Wand: ImageVector by lazy { icon("Wand", "M3.75 20.25L11.6 12.4 $STAR") }
    val WandOff: ImageVector by lazy { icon("WandOff", "M3.75 20.25L8.3 15.7 M3.2 4.85L19.15 20.8 $STAR") }
    val BeautifyBox: ImageVector by lazy {
        icon(
            "BeautifyBox",
            "M3.5 10V7.5A2 2 0 0 1 5.5 5.5H9.5 M3.5 15V18A2 2 0 0 0 5.5 20H9.5 M14.5 20H17.5A2 2 0 0 0 19.5 18V15 $STAR",
        )
    }
    val SelectLoop: ImageVector by lazy {
        icon(
            "SelectLoop",
            "M12 4.5C17 4.5 20.5 7.4 20.5 11.2C20.5 15 17 17.8 12 17.8C7 17.8 3.5 15 3.5 11.2C3.5 7.4 7 4.5 12 4.5z " +
                "M9.5 17.5C8.2 19 8.5 20.5 10.5 20.5C12.2 20.5 13 19.2 12.6 17.8",
        )
    }
    val CanvasExpand: ImageVector by lazy {
        icon(
            "CanvasExpand",
            "M14.5 4H20V9.5 M20 4L13.2 10.8 M9.5 20H4V14.5 M4 20L10.8 13.2",
        )
    }
    val CanvasCollapse: ImageVector by lazy {
        icon(
            "CanvasCollapse",
            "M19.5 10H14V4.5 M14 10L20.5 3.5 M4.5 14H10V19.5 M10 14L3.5 20.5",
        )
    }
    val Moon: ImageVector by lazy { icon("Moon", "M20.47 12.68A8.5 8.5 0 1 1 11.32 3.53A6.5 6.5 0 0 0 20.47 12.68z") }
    val Sun: ImageVector by lazy {
        icon(
            "Sun",
            "M12 8.25A3.75 3.75 0 1 1 12 15.75A3.75 3.75 0 1 1 12 8.25z M19.75 12H21 M17.48 17.48L18.36 18.36 M12 19.75V21 " +
                "M6.52 17.48L5.64 18.36 M4.25 12H3 M6.52 6.52L5.64 5.64 M12 4.25V3 M17.48 6.52L18.36 5.64"
        )
    }
    val More: ImageVector by lazy {
        icon(
            "More",
            fill = "M12 3.9A1.6 1.6 0 1 1 12 7.1A1.6 1.6 0 1 1 12 3.9z M12 10.4A1.6 1.6 0 1 1 12 13.6A1.6 1.6 0 1 1 12 10.4z " +
                "M12 16.9A1.6 1.6 0 1 1 12 20.1A1.6 1.6 0 1 1 12 16.9z"
        )
    }
    val MoreHorizontal: ImageVector by lazy {
        icon(
            "MoreHorizontal",
            fill = "M5.5 10.4A1.6 1.6 0 1 1 5.5 13.6A1.6 1.6 0 1 1 5.5 10.4z M12 10.4A1.6 1.6 0 1 1 12 13.6A1.6 1.6 0 1 1 12 10.4z " +
                "M18.5 10.4A1.6 1.6 0 1 1 18.5 13.6A1.6 1.6 0 1 1 18.5 10.4z"
        )
    }
    val Lock: ImageVector by lazy {
        icon(
            "Lock",
            "M5.5 14A3 3 0 0 1 8.5 11H15.5A3 3 0 0 1 18.5 14V18A3 3 0 0 1 15.5 21H8.5A3 3 0 0 1 5.5 18z M8 11V7A4 4 0 0 1 16 7V11 " +
                "M12 15.2V16.8"
        )
    }
    val LockOpen: ImageVector by lazy {
        icon(
            "LockOpen",
            "M3 14A3 3 0 0 1 6 11H13A3 3 0 0 1 16 14V18A3 3 0 0 1 13 21H6A3 3 0 0 1 3 18z M12.75 11V7A4 4 0 0 1 20.75 7V8.5 " +
                "M9.5 15.2V16.8"
        )
    }
    val Minus: ImageVector by lazy { icon("Minus", "M5 12H19") }
    val Plus: ImageVector by lazy { icon("Plus", "M5 12H19 M12 5V19") }
    val Reset: ImageVector by lazy {
        icon("Reset", "M19.76 14.24A8 8 0 1 1 19.06 8.54 M20.08 4.19Q20.06 6.07 19.44 7.84Q19.13 8.74 18.17 8.73Q16.29 8.7 14.52 8.09")
    }
    val FullPage: ImageVector by lazy {
        icon(
            "FullPage",
            "$PAGE_ENDS M3.4 12H9.5 M14.5 12H20.6 M5.6 9Q4.31 10.01 3.31 11.29Q2.76 12 3.31 12.71Q4.31 13.99 5.6 15 " +
                "M18.4 15Q19.69 13.99 20.69 12.71Q21.24 12 20.69 11.29Q19.69 10.01 18.4 9"
        )
    }
    val FullPageExit: ImageVector by lazy {
        icon(
            "FullPageExit",
            "$PAGE_ENDS M3 12H9 M15 12H21 M6.7 15Q7.99 13.99 8.99 12.71Q9.54 12 8.99 11.29Q7.99 10.01 6.7 9 " +
                "M17.3 9Q16.01 10.01 15.01 11.29Q14.46 12 15.01 12.71Q16.01 13.99 17.3 15"
        )
    }

    // Arrows
    val ChevronLeft: ImageVector by lazy {
        icon("ChevronLeft", "M14.75 5.5Q11.69 7.83 9.34 10.87Q8.46 12 9.34 13.13Q11.69 16.17 14.75 18.5",
            mirrored = true
        )
    }
    val ChevronRight: ImageVector by lazy {
        icon("ChevronRight", "M9.25 5.5Q12.31 7.83 14.66 10.87Q15.54 12 14.66 13.13Q12.31 16.17 9.25 18.5",
            mirrored = true
        )
    }
    val ChevronDown: ImageVector by lazy {
        icon("ChevronDown", "M5.5 9.25Q7.83 12.31 10.87 14.66Q12 15.54 13.13 14.66Q16.17 12.31 18.5 9.25")
    }
    val ChevronUp: ImageVector by lazy { icon("ChevronUp", "M18.5 14.75Q16.17 11.69 13.13 9.34Q12 8.46 10.87 9.34Q7.83 11.69 5.5 14.75") }
    val Unfold: ImageVector by lazy {
        icon(
            "Unfold",
            "M7 8.5Q8.72 6.21 11.01 4.49Q12 3.74 12.99 4.49Q15.28 6.21 17 8.5 " +
                "M7 15.5Q8.72 17.79 11.01 19.51Q12 20.26 12.99 19.51Q15.28 17.79 17 15.5"
        )
    }
    val ArrowUp: ImageVector by lazy {
        icon("ArrowUp", "M12 4.4V20 M18.5 10.1Q16.06 6.96 12.92 4.52Q12 3.81 11.08 4.52Q7.94 6.96 5.5 10.1")
    }
    val ArrowDown: ImageVector by lazy {
        icon("ArrowDown", "M12 19.6V4 M5.5 13.9Q7.94 17.04 11.08 19.48Q12 20.19 12.92 19.48Q16.06 17.04 18.5 13.9")
    }

    // Things to do
    val Edit: ImageVector by lazy {
        icon(
            "Edit",
            "M4.52 20.11A0.5 0.5 0 0 1 3.89 19.48L5.37 14.81L15.48 4.7A2.7 2.7 0 0 1 19.3 4.7A2.7 2.7 0 0 1 19.3 8.52L9.19 18.63z " +
                "M13.29 6.89L17.11 10.71"
        )
    }
    val Delete: ImageVector by lazy {
        icon(
            "Delete",
            "M3.5 7H20.5 M8.5 7V5.25A2.25 2.25 0 0 1 10.75 3H13.25A2.25 2.25 0 0 1 15.5 5.25V7 " +
                "M5 7L5.8 18.21A3 3 0 0 0 8.79 21H15.21A3 3 0 0 0 18.2 18.21L19 7 M9.75 11.5V16.5 M14.25 11.5V16.5"
        )
    }
    val Copy: ImageVector by lazy {
        icon(
            "Copy",
            "M9 11A3 3 0 0 1 12 8H17A3 3 0 0 1 20 11V18A3 3 0 0 1 17 21H12A3 3 0 0 1 9 18z " +
                "M14.9 4A3 3 0 0 0 12.6 3H7A3 3 0 0 0 4 6V13.6A3 3 0 0 0 4.8 15.6"
        )
    }
    val Close: ImageVector by lazy { icon("Close", "M5.75 5.75Q12.35 11.65 18.25 18.25 M18.25 5.75Q12.35 12.35 5.75 18.25") }
    val Search: ImageVector by lazy { icon("Search", "M10.75 4A6.75 6.75 0 1 1 10.75 17.5A6.75 6.75 0 1 1 10.75 4z M15.6 15.6L20.5 20.5") }
    val Eyedropper: ImageVector by lazy {
        icon(
            "Eyedropper",
            "M12 8.6L4.52 16.08A1.2 1.2 0 0 0 4.18 16.8L3.97 18.71 " +
                "A1.2 1.2 0 0 0 5.29 20.03L7.2 19.82A1.2 1.2 0 0 0 7.92 19.48L15.4 12 M10.16 6.76L17.24 13.84 " +
                "M11.44 8.04L15.4 4.08A3.2 3.2 0 0 1 19.92 8.6L15.96 12.56"
        )
    }
    val TextSmaller: ImageVector by lazy { icon("TextSmaller", "$LETTER_A M15.75 8H21.25") }
    val TextLarger: ImageVector by lazy { icon("TextLarger", "$LETTER_A M15.75 8H21.25 M18.5 5.25V10.75") }
    val Reorder: ImageVector by lazy { icon("Reorder", "M9.5 6H20 M9.5 12H20 M9.5 18H20 M4 5V7 M4 11V13 M4 17V19") }
    val Bookmark: ImageVector by lazy { icon("Bookmark", RIBBON) }
    val Bookmarked: ImageVector by lazy { icon("Bookmarked", RIBBON, fill = RIBBON) }
    val SignOut: ImageVector by lazy {
        icon(
            "SignOut",
            "M10 3.5H7A3 3 0 0 0 4 6.5V17.5A3 3 0 0 0 7 20.5H10 M10 12H19.8 " +
                "M16 16.6Q18.19 15.11 19.68 12.92Q20.3 12 19.68 11.08Q18.19 8.89 16 7.4"
        )
    }

    // Kinds of notes and files
    val Quick: ImageVector by lazy {
        icon(
            "Quick",
            "M13.6 4.7A0.6 0.6 0 0 0 12.55 4.24L5.65 12.14A1 1 0 0 0 6.4 13.8H10.22A0.7 0.7 0 0 1 10.92 14.58 " +
                "L10.4 19.3A0.6 0.6 0 0 0 11.45 19.76L18.35 11.86A1 1 0 0 0 17.6 10.2H13.78A0.7 0.7 0 0 1 13.08 9.42z"
        )
    }
    val Note: ImageVector by lazy {
        icon(
            "Note",
            "M16.5 7V6A3 3 0 0 0 13.5 3H6.5A3 3 0 0 0 3.5 6V18A3 3 0 0 0 6.5 21H7.5 M7.5 8H12.5 M7.5 12H10.5 " +
                "M12.25 20.28A0.5 0.5 0 0 1 11.62 19.65L12.71 16.36L17.81 11.27 " +
                "A2 2 0 0 1 20.63 11.27A2 2 0 0 1 20.63 14.09L15.54 19.19z"
        )
    }
    val Notebook: ImageVector by lazy {
        icon("Notebook", "M5 6A3 3 0 0 1 8 3H17A3 3 0 0 1 20 6V18A3 3 0 0 1 17 21H8A3 3 0 0 1 5 18z M10.5 3V21 M3 8.5H6.5 M3 15.5H6.5")
    }
    val Drawing: ImageVector by lazy {
        icon(
            "Drawing",
            "M9.88 14.74A0.5 0.5 0 0 1 9.26 14.12L10.48 9.98L16.35 4.11 " +
                "A2.5 2.5 0 0 1 19.89 4.11A2.5 2.5 0 0 1 19.89 7.65L14.02 13.52z " +
                "M9 15C6 15.4 3.6 16.9 3.6 18.8C3.6 20.4 5.4 20.9 7.4 20.4C9.6 19.9 10.7 18.7 12.6 18.9 " +
                "C14.7 19.1 15 20.9 17.3 20.8C18.6 20.7 19.7 20.1 20.5 19.3"
        )
    }
    val Image: ImageVector by lazy {
        icon(
            "Image",
            "M3.5 7A3 3 0 0 1 6.5 4H17.5A3 3 0 0 1 20.5 7V17A3 3 0 0 1 17.5 20H6.5A3 3 0 0 1 3.5 17z " +
                "M3.5 17L7.59 12.91A2 2 0 0 1 10.41 12.91L17.5 20",
            fill = "M15.5 7.4A1.6 1.6 0 1 1 15.5 10.6A1.6 1.6 0 1 1 15.5 7.4z"
        )
    }
    val Text: ImageVector by lazy { icon("Text", "M6 7.5V6A2 2 0 0 1 8 4H16A2 2 0 0 1 18 6V7.5 M12 4V15.5 M5 20.5H19") }
    val Pdf: ImageVector by lazy { icon("Pdf", "$SHEET M9 13H15 M9 17H12.5") }
    val File: ImageVector by lazy { icon("File", SHEET) }

    // On the covers of notebooks
    val School: ImageVector by lazy {
        icon("School", "M12 4.5L21.5 9.25L12 14L2.5 9.25z M6.5 11.4V16C8.6 18.7 15.4 18.7 17.5 16V11.4 M21.5 9.25V14.5")
    }
    val Bulb: ImageVector by lazy {
        icon("Bulb", "M9.25 17.25C9.25 14.9 6 13.6 6 9.25A6 6 0 0 1 18 9.25C18 13.6 14.75 14.9 14.75 17.25z M10.25 20.75H13.75")
    }
    val Briefcase: ImageVector by lazy {
        icon(
            "Briefcase",
            "M3 10A3 3 0 0 1 6 7H18A3 3 0 0 1 21 10V17A3 3 0 0 1 18 20H6A3 3 0 0 1 3 17z " +
                "M8.5 7V6A2 2 0 0 1 10.5 4H13.5A2 2 0 0 1 15.5 6V7 M3 12.5H21"
        )
    }
    val Star: ImageVector by lazy {
        icon(
            "Star",
            "M12 3.25L14.47 8.85L20.56 9.47L15.99 13.55L17.29 19.53L12 16.45L6.71 19.53L8.01 13.55L3.44 9.47L9.53 8.85z"
        )
    }
    val Flask: ImageVector by lazy {
        icon(
            "Flask",
            "M9 3.25H15 M10 3.25V9.5L4.62 17.98A2 2 0 0 0 6.31 21H17.69A2 2 0 0 0 19.38 17.98L14 9.5V3.25 M7.5 14.5H16.5"
        )
    }
    val Globe: ImageVector by lazy {
        icon(
            "Globe",
            "M12 3A9 9 0 1 1 12 21A9 9 0 1 1 12 3z M3.25 12H20.75 " +
                "M12 3C14.9 5.6 16 8.7 16 12C16 15.3 14.9 18.4 12 21C9.1 18.4 8 15.3 8 12C8 8.7 9.1 5.6 12 3z"
        )
    }

    // Shapes
    val Rectangle: ImageVector by lazy {
        icon("Rectangle", "M3.5 7.5A2 2 0 0 1 5.5 5.5H18.5A2 2 0 0 1 20.5 7.5V16.5A2 2 0 0 1 18.5 18.5H5.5A2 2 0 0 1 3.5 16.5z")
    }
    val RoundedBox: ImageVector by lazy {
        icon("RoundedBox", "M3.5 11A5.5 5.5 0 0 1 9 5.5H15A5.5 5.5 0 0 1 20.5 11V13A5.5 5.5 0 0 1 15 18.5H9A5.5 5.5 0 0 1 3.5 13z")
    }
    val Circle: ImageVector by lazy { icon("Circle", "M12 3.5A8.5 8.5 0 1 1 12 20.5A8.5 8.5 0 1 1 12 3.5z") }
    val Line: ImageVector by lazy { icon("Line", "M5 19L19 5") }
    val Arrow: ImageVector by lazy { icon("Arrow", "M5 19L18.2 5.8 M8.8 5.2Q13.15 4.7 17.5 5.2Q18.67 5.33 18.8 6.5Q19.3 10.85 18.8 15.2") }
    val Triangle: ImageVector by lazy {
        icon("Triangle", "M10.7 5.48A1.5 1.5 0 0 1 13.3 5.48L20.44 17.75A1.5 1.5 0 0 1 19.14 20H4.86A1.5 1.5 0 0 1 3.56 17.75z")
    }

    // States
    val Done: ImageVector by lazy { icon("Done", "M12 3A9 9 0 1 1 12 21A9 9 0 1 1 12 3z M8 12.5L10.8 15.2Q12.8 11.9 16 9.3") }
    val Clock: ImageVector by lazy { icon("Clock", "M12 3A9 9 0 1 1 12 21A9 9 0 1 1 12 3z M12 7.2V11.4A1.2 1.2 0 0 0 12.5 12.4L15.2 14.2") }
    val Person: ImageVector by lazy {
        icon(
            "Person",
            "M12 3.5A3.75 3.75 0 1 1 12 11A3.75 3.75 0 1 1 12 3.5z M4.25 20.5C5.3 16.9 8.4 15 12 15C15.6 15 18.7 16.9 19.75 20.5"
        )
    }
    val CloudDownload: ImageVector by lazy {
        icon("CloudDownload", "$OPEN_CLOUD M12 11V20.4 M8.6 17.8Q9.7 19.32 11.22 20.42Q12 20.98 12.78 20.42Q14.3 19.32 15.4 17.8")
    }
    val CloudUpload: ImageVector by lazy {
        icon("CloudUpload", "$OPEN_CLOUD M12 21V12 M15.4 14.6Q14.3 13.08 12.78 11.98Q12 11.42 11.22 11.98Q9.7 13.08 8.6 14.6")
    }
    val CloudSync: ImageVector by lazy {
        icon(
            "CloudSync",
            "M3 13.5A3.75 3.75 0 0 1 6.06 9.81A5.75 5.75 0 1 1 17.45 9.76A3.75 3.75 0 0 1 21 13.5 M8.2 21V14.9 M15.8 14.1V20.3 " +
                "M10.4 16.3Q9.72 15.34 8.77 14.67Q8.2 14.27 7.63 14.67Q6.68 15.34 6 16.3 " +
                "M13.6 18.9Q14.28 19.86 15.23 20.53Q15.8 20.93 16.37 20.53Q17.32 19.86 18 18.9"
        )
    }
    val CloudDone: ImageVector by lazy { icon("CloudDone", "$OPEN_CLOUD M8.1 16.8L11 19.8Q13 16.4 16.2 13.8") }
    val CloudOff: ImageVector by lazy {
        icon(
            "CloudOff",
            "M10.35 4.67A5.75 5.75 0 0 1 17.45 11.01A3.75 3.75 0 0 1 20.9 15.22 M12.81 18.5H6.75A3.75 3.75 0 0 1 5.52 11.2 " +
                "M4 4L20 20"
        )
    }

    // The larger, straight ones in the bar across the top.
    val BarBack: ImageVector by lazy { icon("BarBack", "M1.7 12H22.3 M8.8 4.9L1.7 12L8.8 19.1", mirrored = true, width = 2.15f) }
    val BarUndo: ImageVector by lazy { icon("BarUndo", "M3.2 8.4H13.8A7 7 0 0 1 20.8 15.4V20.8 M8.7 2.9L3.2 8.4L8.7 13.9", mirrored = true) }
    val BarRedo: ImageVector by lazy { icon("BarRedo", "M20.8 8.4H10.2A7 7 0 0 0 3.2 15.4V20.8 M15.3 2.9L20.8 8.4L15.3 13.9", mirrored = true) }
    val BarMore: ImageVector by lazy {
        icon(
            "BarMore",
            fill = "M12 3.15A1.7 1.7 0 1 1 12 6.55A1.7 1.7 0 1 1 12 3.15z M12 10.3A1.7 1.7 0 1 1 12 13.7A1.7 1.7 0 1 1 12 10.3z " +
                "M12 17.45A1.7 1.7 0 1 1 12 20.85A1.7 1.7 0 1 1 12 17.45z"
        )
    }
    val BarShare: ImageVector by lazy {
        icon(
            "BarShare",
            "M9 8.35H7.2A3.4 3.4 0 0 0 3.8 11.75V19.5A3.4 3.4 0 0 0 7.2 22.9H16.8A3.4 3.4 0 0 0 20.2 19.5V11.75A3.4 3.4 0 0 0 16.8 8.35H15 " +
                "M12 1.1V16 M7.9 5.2L12 1.1L16.1 5.2"
        )
    }

    /** [stroke] is drawn with a round pen [width] wide, [fill] is filled. A [mirrored] icon turns around in right-to-left languages. */
    private fun icon(name: String, stroke: String = "", fill: String = "", mirrored: Boolean = false, width: Float = 2f): ImageVector {
        val ink = SolidColor(Color.Black)
        val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirrored)
        if (stroke.isNotEmpty()) {
            builder.addPath(
                pathData = addPathNodes(stroke),
                stroke = ink,
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }
        if (fill.isNotEmpty()) builder.addPath(pathData = addPathNodes(fill), fill = ink)
        return builder.build()
    }
}
