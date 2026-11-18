package app.pensel.core.designsystem.icon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Pensel's own tool icons (24 dp grid, 1.7 dp rounded strokes). Generic UI glyphs (back, undo, …) come from
 * Material Symbols; drawing tools are custom so the app has its own recognisable identity.
 */
object PenselIcons {
    val InkPen: ImageVector by lazy {
        icon("InkPen") {
            stroke("M12 3C15.2 6 17 9 17 12L12 21L7 12C7 9 8.8 6 12 3Z")
            stroke("M12 13.2V20.5")
            fill("M12 10.2m-1.4 0a1.4 1.4 0 1 0 2.8 0a1.4 1.4 0 1 0 -2.8 0")
        }
    }

    val Pencil: ImageVector by lazy {
        icon("Pencil") {
            stroke("M4 20L5.4 14.6L15.4 4.6A2.1 2.1 0 0 1 18.4 4.6L19.4 5.6A2.1 2.1 0 0 1 19.4 8.6L9.4 18.6Z")
            stroke("M5.4 14.6L9.4 18.6")
            stroke("M13.4 6.6L17.4 10.6")
            fill("M4 20L4.6 17.6L6.4 19.4Z")
        }
    }

    val Fineliner: ImageVector by lazy {
        icon("Fineliner") {
            stroke("M18.2 2.8L21.2 5.8L11.2 15.8L8.2 12.8Z")
            stroke("M8.2 12.8L6.6 17.4L11.2 15.8")
            stroke("M6.6 17.4L3.4 20.6")
        }
    }

    val Marker: ImageVector by lazy {
        icon("Marker") {
            stroke("M13 3.8L20.2 11L14 17.2L6.8 10Z")
            stroke("M6.8 10L4.4 14.6L8.6 18.8L14 17.2")
            stroke("M3.5 21H13", width = 2.6f)
        }
    }

    val Sketch: ImageVector by lazy {
        icon("Sketch") {
            stroke("M21 3L13.4 10.6")
            stroke("M11.6 9.4L14.6 12.4L13.2 13.8L10.2 10.8Z")
            stroke("M10.2 10.8C7.8 11 6.2 12.6 6.2 15C6.2 17.4 4.8 19.4 3 20.6C7.2 21.2 12.6 19.6 13.2 13.8")
            fill("M7.6 16.2m-0.8 0a0.8 0.8 0 1 0 1.6 0a0.8 0.8 0 1 0 -1.6 0")
        }
    }

    val Eraser: ImageVector by lazy {
        icon("Eraser") {
            stroke("M8.6 20L3.9 15.3A1.6 1.6 0 0 1 3.9 13L13 3.9A1.6 1.6 0 0 1 15.3 3.9L20.1 8.7A1.6 1.6 0 0 1 20.1 11L11.1 20Z")
            stroke("M8.6 8.3L15.7 15.4")
            stroke("M8.6 20H20.5")
        }
    }

    val Lasso: ImageVector by lazy {
        icon("Lasso") {
            stroke("M12 4.5C16.8 4.5 20 6.8 20 9.8C20 12.8 16.8 15.1 12 15.1C7.2 15.1 4 12.8 4 9.8C4 6.8 7.2 4.5 12 4.5Z")
            stroke("M7.8 14.3C6.8 16.4 7.6 18.6 10 19.8")
            fill("M10.4 19.9m-1.3 0a1.3 1.3 0 1 0 2.6 0a1.3 1.3 0 1 0 -2.6 0")
        }
    }

    /** Recognisable "nothing here yet" mark used in empty states (a loose spiral scribble). */
    val Scribble: ImageVector by lazy {
        icon("Scribble") {
            stroke("M4 16C6 10 9 6 12 6C15 6 15.5 9.5 13 11C10.5 12.5 9 10 11 8.5C14 6.5 19 8 19.5 12.5C20 17 15 19.5 9.5 18.5")
        }
    }
}

private class IconScope(val builder: ImageVector.Builder) {
    fun stroke(d: String, width: Float = 1.7f) {
        builder.addPath(
            pathData = PathParser().parsePathString(d).toNodes(),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }

    fun fill(d: String) {
        builder.addPath(pathData = PathParser().parsePathString(d).toNodes(), fill = SolidColor(Color.Black))
    }
}

private fun icon(name: String, block: IconScope.() -> Unit): ImageVector {
    val builder = ImageVector.Builder(
        name = "Pensel.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )
    IconScope(builder).block()
    return builder.build()
}
