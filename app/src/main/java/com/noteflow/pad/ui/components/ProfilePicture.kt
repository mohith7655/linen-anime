package com.noteflow.pad.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.noteflow.pad.data.ProfileFace
import com.noteflow.pad.ui.theme.NoteFlowColors
import com.noteflow.pad.ui.theme.SuminekoBrand
import com.noteflow.pad.ui.theme.outlinedPaper

/** The picture of a profile: a small face on a matte tile. */
@Composable
fun ProfilePicture(face: ProfileFace, size: Dp, modifier: Modifier = Modifier, outline: Color = NoteFlowColors.CardBorder, line: Dp = 2.dp) {
    Canvas(modifier.size(size).outlinedPaper(tileOf(face), outline, cornerRadius = size * 0.24f, line = line)) {
        scale(this.size.width / TILE, pivot = Offset.Zero) { drawFace(face) }
    }
}

/** The pictures are drawn in a square with sides of this length. */
private const val TILE = 64f
private const val MIDDLE = TILE / 2f
private val SIDES = floatArrayOf(-1f, 1f)
private val Line = Stroke(width = 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)

private val BearFur = Color(0xFFB3A493)
private val FoxFur = Color(0xFFC4A899)
private val PandaPatch = Color(0xFF9A9A9F)
private val DarkFur = Color(0xFF5B5B60)
private val Leaf = Color(0xFF93A591)
private val Seaweed = Color(0xFF454A47)

private fun tileOf(face: ProfileFace): Color = when (face) {
    ProfileFace.CAT -> Color(0xFFB9C2CC)
    // Blush itself is only for cheeks and ears, and the ears have to be seen in front of this.
    ProfileFace.BUNNY -> Color(0xFFD9C3C0)
    ProfileFace.BEAR -> Color(0xFFDDD5C8)
    ProfileFace.FOX -> Color(0xFFDCD9CE)
    ProfileFace.PANDA -> Color(0xFFB9C4B7)
    ProfileFace.RICE_BALL -> Color(0xFFC6B9AD)
    ProfileFace.SPROUT -> Color(0xFFCAD2CB)
    ProfileFace.GHOST -> Color(0xFFABA9B8)
}

private fun DrawScope.part(path: Path, color: Color) {
    drawPath(path, color)
    drawPath(path, SuminekoBrand.Ink, style = Line)
}

private fun DrawScope.part(oval: Rect, color: Color) {
    drawOval(color, oval.topLeft, oval.size)
    drawOval(SuminekoBrand.Ink, oval.topLeft, oval.size, style = Line)
}

/** An ear that ends in a tip. */
private fun DrawScope.pointedEar(side: Float, color: Color, inside: Color) {
    fun ear(from: Float, tip: Float, to: Float, top: Float, bottom: Float) = Path().apply {
        moveTo(MIDDLE + side * from, bottom)
        lineTo(MIDDLE + side * (tip + 0.7f), top + 3f)
        quadraticTo(MIDDLE + side * tip, top, MIDDLE + side * (tip - 2.8f), top + 1.8f)
        lineTo(MIDDLE + side * to, bottom - 12f)
        close()
    }
    part(ear(from = 20f, tip = 18.5f, to = 4f, top = 9f, bottom = 37f), color)
    drawPath(ear(from = 16.5f, tip = 15.9f, to = 8.5f, top = 15f, bottom = 34f), inside)
}

private fun DrawScope.roundEar(side: Float, color: Color, inside: Color) {
    val center = Offset(MIDDLE + side * 15.5f, 21.5f)
    part(Rect(center, 7.6f), color)
    drawCircle(inside, radius = 3.6f, center = center)
}

private fun DrawScope.eyesAndMouth(y: Float, spread: Float = 7.6f, open: Boolean = false, wink: Boolean = false) =
    drawKawaiiFace(cx = MIDDLE, cy = y, eyeSpread = spread, eyeRadius = 2.5f, lightFace = false, smileOpen = open, winkRight = wink)

private fun DrawScope.drawFace(face: ProfileFace) {
    val head = Rect(left = 11.5f, top = 20f, right = 52.5f, bottom = 55f)
    when (face) {
        ProfileFace.CAT -> {
            for (side in SIDES) pointedEar(side, SuminekoBrand.Milk, SuminekoBrand.Blush)
            part(head, SuminekoBrand.Milk)
            for (side in SIDES) {
                drawLine(SuminekoBrand.Ink, Offset(MIDDLE + side * 16.5f, 40f), Offset(MIDDLE + side * 24.5f, 38.4f), 1.5f, StrokeCap.Round)
                drawLine(SuminekoBrand.Ink, Offset(MIDDLE + side * 16f, 44f), Offset(MIDDLE + side * 23.5f, 45.2f), 1.5f, StrokeCap.Round)
            }
            eyesAndMouth(36f)
        }

        ProfileFace.BUNNY -> {
            for (side in SIDES) rotate(side * 9f, pivot = Offset(MIDDLE + side * 8f, 28f)) {
                part(Rect(MIDDLE + side * 8f - 5.4f, 3.5f, MIDDLE + side * 8f + 5.4f, 33f), SuminekoBrand.Milk)
                drawOval(SuminekoBrand.Blush, Offset(MIDDLE + side * 8f - 2.5f, 8.5f), Size(5f, 18f))
            }
            part(head.translate(0f, 2f), SuminekoBrand.Milk)
            eyesAndMouth(38.5f)
        }

        ProfileFace.BEAR -> {
            for (side in SIDES) roundEar(side, BearFur, SuminekoBrand.Biscuit)
            part(head, BearFur)
            eyesAndMouth(36f)
        }

        ProfileFace.FOX -> {
            for (side in SIDES) pointedEar(side, FoxFur, DarkFur)
            val round = Path().apply { addOval(head) }
            drawPath(round, FoxFur)
            clipPath(round) {
                for (side in SIDES) drawOval(SuminekoBrand.Milk, Offset(MIDDLE + side * 15f - 15f, 38.5f), Size(30f, 26f))
            }
            drawPath(round, SuminekoBrand.Ink, style = Line)
            eyesAndMouth(36f, wink = true)
        }

        ProfileFace.PANDA -> {
            for (side in SIDES) roundEar(side, DarkFur, DarkFur)
            part(head, SuminekoBrand.Milk)
            for (side in SIDES) rotate(side * 28f, pivot = Offset(MIDDLE + side * 8.4f, 36.5f)) {
                drawOval(PandaPatch, Offset(MIDDLE + side * 8.4f - 4.8f, 30.3f), Size(9.6f, 12.4f))
            }
            eyesAndMouth(36f)
        }

        ProfileFace.RICE_BALL -> {
            val ball = Path().apply {
                moveTo(25f, 14.5f)
                quadraticTo(32f, 5.5f, 39f, 14.5f)
                lineTo(54.5f, 42f)
                quadraticTo(59f, 55f, 47f, 55f)
                lineTo(17f, 55f)
                quadraticTo(5f, 55f, 9.5f, 42f)
                close()
            }
            part(ball, SuminekoBrand.Milk)
            drawRoundRect(Seaweed, Offset(23f, 45f), Size(18f, 10f), CornerRadius(2f))
            eyesAndMouth(33f, spread = 6.8f)
        }

        ProfileFace.SPROUT -> {
            drawLine(SuminekoBrand.Ink, Offset(MIDDLE, 22f), Offset(MIDDLE, 14f), 2.4f, StrokeCap.Round)
            for (side in SIDES) part(
                Path().apply {
                    moveTo(MIDDLE, 15f)
                    quadraticTo(MIDDLE + side * 11.5f, 16.5f, MIDDLE + side * 14f, 6f)
                    quadraticTo(MIDDLE + side * 2.5f, 3.5f, MIDDLE, 15f)
                    close()
                },
                Leaf,
            )
            part(head, SuminekoBrand.Biscuit)
            eyesAndMouth(36f)
        }

        ProfileFace.GHOST -> {
            val body = Path().apply {
                moveTo(13.5f, 55f)
                lineTo(13.5f, 31f)
                cubicTo(13.5f, 4.5f, 50.5f, 4.5f, 50.5f, 31f)
                lineTo(50.5f, 55f)
                quadraticTo(45.9f, 49f, 41.3f, 54f)
                quadraticTo(36.6f, 59f, 32f, 54f)
                quadraticTo(27.4f, 49f, 22.8f, 54f)
                quadraticTo(18.1f, 59f, 13.5f, 55f)
                close()
            }
            part(body, SuminekoBrand.Milk)
            eyesAndMouth(31f, open = true)
        }
    }
}
