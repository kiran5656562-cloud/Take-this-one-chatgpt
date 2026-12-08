package com.example.ui.components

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
import androidx.compose.ui.unit.Dp
import com.example.chess.ChessPiece
import com.example.chess.PieceColor
import com.example.chess.PieceType

@Composable
fun ChessPieceIcon(
    piece: ChessPiece,
    modifier: Modifier = Modifier,
    size: Dp? = null
) {
    val finalModifier = if (size != null) modifier.size(size) else modifier
    Canvas(modifier = finalModifier) {
        drawChessPiece(piece = piece, topLeft = Offset.Zero, squareSize = this.size.minDimension)
    }
}

fun DrawScope.drawChessPiece(
    piece: ChessPiece,
    topLeft: Offset,
    squareSize: Float
) {
    val isWhite = piece.color == PieceColor.WHITE
    val fill = if (isWhite) Color(0xFFFAF6EC) else Color(0xFF1D222B)
    val stroke = if (isWhite) Color(0xFF1A1F26) else Color(0xFFD6DCE5)
    val innerAccent = if (isWhite) Color(0xFFD9CFB8) else Color(0xFF475263)
    val strokeWidth = (squareSize * 0.042f).coerceAtLeast(1.3f)

    fun px(nx: Float): Float = topLeft.x + nx * squareSize
    fun py(ny: Float): Float = topLeft.y + ny * squareSize

    // Subtle drop shadow
    val shadowOffsetY = squareSize * 0.03f
    val baseShadow = Color(0x45000000)

    when (piece.type) {
        PieceType.PAWN -> drawPawn(::px, ::py, squareSize, fill, stroke, innerAccent, baseShadow, shadowOffsetY, strokeWidth)
        PieceType.ROOK -> drawRook(::px, ::py, squareSize, fill, stroke, innerAccent, baseShadow, shadowOffsetY, strokeWidth)
        PieceType.KNIGHT -> drawKnight(::px, ::py, squareSize, fill, stroke, innerAccent, baseShadow, shadowOffsetY, strokeWidth)
        PieceType.BISHOP -> drawBishop(::px, ::py, squareSize, fill, stroke, innerAccent, baseShadow, shadowOffsetY, strokeWidth)
        PieceType.QUEEN -> drawQueen(::px, ::py, squareSize, fill, stroke, innerAccent, baseShadow, shadowOffsetY, strokeWidth)
        PieceType.KING -> drawKing(::px, ::py, squareSize, fill, stroke, innerAccent, baseShadow, shadowOffsetY, strokeWidth)
    }
}

private fun DrawScope.drawBasePedestal(
    px: (Float) -> Float,
    py: (Float) -> Float,
    s: Float,
    fill: Color,
    stroke: Color,
    shadow: Color,
    shadowY: Float,
    strokeWidth: Float,
    widthFactor: Float = 0.56f
) {
    val left = 0.5f - widthFactor / 2f
    val right = 0.5f + widthFactor / 2f
    drawRoundRect(
        color = shadow,
        topLeft = Offset(px(left), py(0.78f) + shadowY),
        size = Size(s * widthFactor, s * 0.11f),
        cornerRadius = CornerRadius(s * 0.04f, s * 0.04f)
    )
    drawRoundRect(
        color = fill,
        topLeft = Offset(px(left), py(0.77f)),
        size = Size(s * widthFactor, s * 0.105f),
        cornerRadius = CornerRadius(s * 0.04f, s * 0.04f)
    )
    drawRoundRect(
        color = stroke,
        topLeft = Offset(px(left), py(0.77f)),
        size = Size(s * widthFactor, s * 0.105f),
        cornerRadius = CornerRadius(s * 0.04f, s * 0.04f),
        style = Stroke(width = strokeWidth)
    )
}

private fun DrawScope.drawPawn(
    px: (Float) -> Float,
    py: (Float) -> Float,
    s: Float,
    fill: Color,
    stroke: Color,
    accent: Color,
    shadow: Color,
    shadowY: Float,
    sw: Float
) {
    val body = Path().apply {
        moveTo(px(0.32f), py(0.77f))
        cubicTo(px(0.35f), py(0.62f), px(0.41f), py(0.52f), px(0.42f), py(0.45f))
        lineTo(px(0.58f), py(0.45f))
        cubicTo(px(0.59f), py(0.52f), px(0.65f), py(0.62f), px(0.68f), py(0.77f))
        close()
    }
    drawPath(body, fill)
    drawPath(body, stroke, style = Stroke(sw, join = StrokeJoin.Round))

    // Collar
    drawRoundRect(
        color = accent,
        topLeft = Offset(px(0.36f), py(0.42f)),
        size = Size(s * 0.28f, s * 0.055f),
        cornerRadius = CornerRadius(s * 0.025f)
    )
    drawRoundRect(
        color = stroke,
        topLeft = Offset(px(0.36f), py(0.42f)),
        size = Size(s * 0.28f, s * 0.055f),
        cornerRadius = CornerRadius(s * 0.025f),
        style = Stroke(sw)
    )

    // Head
    drawCircle(color = fill, radius = s * 0.135f, center = Offset(px(0.5f), py(0.30f)))
    drawCircle(color = stroke, radius = s * 0.135f, center = Offset(px(0.5f), py(0.30f)), style = Stroke(sw))

    drawBasePedestal(px, py, s, fill, stroke, shadow, shadowY, sw, 0.50f)
}

private fun DrawScope.drawRook(
    px: (Float) -> Float,
    py: (Float) -> Float,
    s: Float,
    fill: Color,
    stroke: Color,
    accent: Color,
    shadow: Color,
    shadowY: Float,
    sw: Float
) {
    val tower = Path().apply {
        moveTo(px(0.28f), py(0.77f))
        lineTo(px(0.33f), py(0.37f))
        lineTo(px(0.27f), py(0.31f))
        lineTo(px(0.27f), py(0.18f))
        lineTo(px(0.36f), py(0.18f))
        lineTo(px(0.36f), py(0.25f))
        lineTo(px(0.45f), py(0.25f))
        lineTo(px(0.45f), py(0.18f))
        lineTo(px(0.55f), py(0.18f))
        lineTo(px(0.55f), py(0.25f))
        lineTo(px(0.64f), py(0.25f))
        lineTo(px(0.64f), py(0.18f))
        lineTo(px(0.73f), py(0.18f))
        lineTo(px(0.73f), py(0.31f))
        lineTo(px(0.67f), py(0.37f))
        lineTo(px(0.72f), py(0.77f))
        close()
    }
    drawPath(tower, fill)
    drawPath(tower, stroke, style = Stroke(sw, join = StrokeJoin.Round))
    drawLine(accent, Offset(px(0.35f), py(0.37f)), Offset(px(0.65f), py(0.37f)), strokeWidth = sw)
    drawLine(accent, Offset(px(0.32f), py(0.70f)), Offset(px(0.68f), py(0.70f)), strokeWidth = sw)
    drawBasePedestal(px, py, s, fill, stroke, shadow, shadowY, sw, 0.56f)
}

private fun DrawScope.drawKnight(
    px: (Float) -> Float,
    py: (Float) -> Float,
    s: Float,
    fill: Color,
    stroke: Color,
    accent: Color,
    shadow: Color,
    shadowY: Float,
    sw: Float
) {
    val knight = Path().apply {
        moveTo(px(0.29f), py(0.77f))
        cubicTo(px(0.29f), py(0.63f), px(0.42f), py(0.53f), px(0.44f), py(0.45f))
        lineTo(px(0.31f), py(0.50f))
        cubicTo(px(0.24f), py(0.52f), px(0.20f), py(0.45f), px(0.24f), py(0.38f))
        lineTo(px(0.36f), py(0.24f))
        lineTo(px(0.38f), py(0.15f))
        lineTo(px(0.47f), py(0.20f))
        lineTo(px(0.52f), py(0.14f))
        cubicTo(px(0.69f), py(0.20f), px(0.76f), py(0.39f), px(0.71f), py(0.77f))
        close()
    }
    drawPath(knight, fill)
    drawPath(knight, stroke, style = Stroke(sw, join = StrokeJoin.Round))
    // Eye & mane detail
    drawCircle(color = stroke, radius = s * 0.025f, center = Offset(px(0.39f), py(0.31f)))
    drawLine(
        color = accent,
        start = Offset(px(0.57f), py(0.27f)),
        end = Offset(px(0.63f), py(0.60f)),
        strokeWidth = sw,
        cap = StrokeCap.Round
    )
    drawBasePedestal(px, py, s, fill, stroke, shadow, shadowY, sw, 0.56f)
}

private fun DrawScope.drawBishop(
    px: (Float) -> Float,
    py: (Float) -> Float,
    s: Float,
    fill: Color,
    stroke: Color,
    accent: Color,
    shadow: Color,
    shadowY: Float,
    sw: Float
) {
    val mitre = Path().apply {
        moveTo(px(0.30f), py(0.77f))
        cubicTo(px(0.32f), py(0.62f), px(0.37f), py(0.55f), px(0.38f), py(0.48f))
        cubicTo(px(0.31f), py(0.40f), px(0.34f), py(0.26f), px(0.50f), py(0.19f))
        cubicTo(px(0.66f), py(0.26f), px(0.69f), py(0.40f), px(0.62f), py(0.48f))
        cubicTo(px(0.63f), py(0.55f), px(0.68f), py(0.62f), px(0.70f), py(0.77f))
        close()
    }
    drawPath(mitre, fill)
    drawPath(mitre, stroke, style = Stroke(sw, join = StrokeJoin.Round))
    // Top finial
    drawCircle(color = fill, radius = s * 0.055f, center = Offset(px(0.50f), py(0.15f)))
    drawCircle(color = stroke, radius = s * 0.055f, center = Offset(px(0.50f), py(0.15f)), style = Stroke(sw))
    // Mitre slash & collar
    drawLine(stroke, Offset(px(0.44f), py(0.30f)), Offset(px(0.55f), py(0.41f)), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(accent, Offset(px(0.38f), py(0.50f)), Offset(px(0.62f), py(0.50f)), strokeWidth = sw, cap = StrokeCap.Round)
    drawBasePedestal(px, py, s, fill, stroke, shadow, shadowY, sw, 0.56f)
}

private fun DrawScope.drawQueen(
    px: (Float) -> Float,
    py: (Float) -> Float,
    s: Float,
    fill: Color,
    stroke: Color,
    accent: Color,
    shadow: Color,
    shadowY: Float,
    sw: Float
) {
    val crown = Path().apply {
        moveTo(px(0.29f), py(0.77f))
        lineTo(px(0.20f), py(0.30f))
        lineTo(px(0.36f), py(0.47f))
        lineTo(px(0.39f), py(0.22f))
        lineTo(px(0.50f), py(0.45f))
        lineTo(px(0.61f), py(0.22f))
        lineTo(px(0.64f), py(0.47f))
        lineTo(px(0.80f), py(0.30f))
        lineTo(px(0.71f), py(0.77f))
        close()
    }
    drawPath(crown, fill)
    drawPath(crown, stroke, style = Stroke(sw, join = StrokeJoin.Round))
    val tips = listOf(
        Offset(px(0.19f), py(0.27f)),
        Offset(px(0.39f), py(0.19f)),
        Offset(px(0.61f), py(0.19f)),
        Offset(px(0.81f), py(0.27f))
    )
    tips.forEach { pt ->
        drawCircle(color = fill, radius = s * 0.042f, center = pt)
        drawCircle(color = stroke, radius = s * 0.042f, center = pt, style = Stroke(sw))
    }
    drawLine(accent, Offset(px(0.30f), py(0.69f)), Offset(px(0.70f), py(0.69f)), strokeWidth = sw)
    drawBasePedestal(px, py, s, fill, stroke, shadow, shadowY, sw, 0.58f)
}

private fun DrawScope.drawKing(
    px: (Float) -> Float,
    py: (Float) -> Float,
    s: Float,
    fill: Color,
    stroke: Color,
    accent: Color,
    shadow: Color,
    shadowY: Float,
    sw: Float
) {
    // Cross finial
    drawLine(stroke, Offset(px(0.50f), py(0.09f)), Offset(px(0.50f), py(0.26f)), strokeWidth = sw * 1.3f, cap = StrokeCap.Round)
    drawLine(stroke, Offset(px(0.41f), py(0.16f)), Offset(px(0.59f), py(0.16f)), strokeWidth = sw * 1.3f, cap = StrokeCap.Round)

    val kingBody = Path().apply {
        moveTo(px(0.29f), py(0.77f))
        cubicTo(px(0.22f), py(0.56f), px(0.18f), py(0.36f), px(0.34f), py(0.31f))
        cubicTo(px(0.41f), py(0.29f), px(0.46f), py(0.36f), px(0.50f), py(0.36f))
        cubicTo(px(0.54f), py(0.36f), px(0.59f), py(0.29f), px(0.66f), py(0.31f))
        cubicTo(px(0.82f), py(0.36f), px(0.78f), py(0.56f), px(0.71f), py(0.77f))
        close()
    }
    drawPath(kingBody, fill)
    drawPath(kingBody, stroke, style = Stroke(sw, join = StrokeJoin.Round))

    // Center dome
    drawArc(
        color = accent,
        startAngle = 200f,
        sweepAngle = 140f,
        useCenter = false,
        topLeft = Offset(px(0.38f), py(0.23f)),
        size = Size(s * 0.24f, s * 0.22f),
        style = Stroke(sw)
    )
    drawLine(accent, Offset(px(0.31f), py(0.68f)), Offset(px(0.69f), py(0.68f)), strokeWidth = sw)
    drawBasePedestal(px, py, s, fill, stroke, shadow, shadowY, sw, 0.58f)
}
