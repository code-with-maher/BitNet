package com.bitnet.mobile.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Lightweight, crisp 24dp Material-style icons built inline to eliminate the large
 * `material-icons-extended` dependency and keep the APK as small as possible.
 */
object AppIcons {

    private fun strokedIcon(
        name: String,
        autoMirror: Boolean = false,
        block: androidx.compose.ui.graphics.vector.ImageVector.Builder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror
    ).apply(block).build()

    private val stroke = SolidColor(Color.Black)

    val Memory: ImageVector by lazy {
        strokedIcon("Memory") {
            path(stroke = stroke, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(7f, 7f); lineTo(17f, 7f); lineTo(17f, 17f); lineTo(7f, 17f); close()
                moveTo(10f, 10f); lineTo(14f, 10f); lineTo(14f, 14f); lineTo(10f, 14f); close()
                moveTo(10f, 3.5f); lineTo(10f, 7f); moveTo(14f, 3.5f); lineTo(14f, 7f)
                moveTo(10f, 17f); lineTo(10f, 20.5f); moveTo(14f, 17f); lineTo(14f, 20.5f)
                moveTo(3.5f, 10f); lineTo(7f, 10f); moveTo(3.5f, 14f); lineTo(7f, 14f)
                moveTo(17f, 10f); lineTo(20.5f, 10f); moveTo(17f, 14f); lineTo(20.5f, 14f)
            }
        }
    }

    val ChatBubbleOutline: ImageVector by lazy {
        strokedIcon("ChatBubbleOutline") {
            path(stroke = stroke, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(20f, 12f)
                curveTo(20f, 15.87f, 16.42f, 19f, 12f, 19f)
                curveTo(10.62f, 19f, 9.32f, 18.69f, 8.18f, 18.14f)
                lineTo(4f, 19.5f)
                lineTo(5.15f, 15.9f)
                curveTo(4.42f, 14.74f, 4f, 13.41f, 4f, 12f)
                curveTo(4f, 8.13f, 7.58f, 5f, 12f, 5f)
                curveTo(16.42f, 5f, 20f, 8.13f, 20f, 12f)
                close()
            }
        }
    }

    val ChatBubbleFilled: ImageVector by lazy {
        strokedIcon("ChatBubbleFilled") {
            path(fill = stroke) {
                moveTo(20f, 12f)
                curveTo(20f, 15.87f, 16.42f, 19f, 12f, 19f)
                curveTo(10.62f, 19f, 9.32f, 18.69f, 8.18f, 18.14f)
                lineTo(4f, 19.5f)
                lineTo(5.15f, 15.9f)
                curveTo(4.42f, 14.74f, 4f, 13.41f, 4f, 12f)
                curveTo(4f, 8.13f, 7.58f, 5f, 12f, 5f)
                curveTo(16.42f, 5f, 20f, 8.13f, 20f, 12f)
                close()
            }
        }
    }

    val Settings: ImageVector by lazy {
        strokedIcon("Settings") {
            path(stroke = stroke, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 15f)
                arcTo(3f, 3f, 0f, true, true, 12f, 9f)
                arcTo(3f, 3f, 0f, true, true, 12f, 15f)
                close()
                moveTo(19.4f, 15f)
                lineTo(20.9f, 16.2f); lineTo(19.1f, 19.3f); lineTo(17.2f, 18.6f)
                lineTo(15.6f, 19.5f); lineTo(15.2f, 21.4f); lineTo(11.6f, 21.4f)
                lineTo(11.2f, 19.5f); lineTo(9.6f, 18.6f); lineTo(7.7f, 19.3f)
                lineTo(5.9f, 16.2f); lineTo(7.4f, 15f); lineTo(7.4f, 13.1f)
                lineTo(5.9f, 11.9f); lineTo(7.7f, 8.8f); lineTo(9.6f, 9.5f)
                lineTo(11.2f, 8.6f); lineTo(11.6f, 6.7f); lineTo(15.2f, 6.7f)
                lineTo(15.6f, 8.6f); lineTo(17.2f, 9.5f); lineTo(19.1f, 8.8f)
                lineTo(20.9f, 11.9f); lineTo(19.4f, 13.1f); close()
            }
        }
    }

    val Send: ImageVector by lazy {
        strokedIcon("Send", autoMirror = true) {
            path(fill = stroke) {
                moveTo(3.5f, 20.5f)
                lineTo(21f, 12f)
                lineTo(3.5f, 3.5f)
                lineTo(3.5f, 10.1f)
                lineTo(15.5f, 12f)
                lineTo(3.5f, 13.9f)
                close()
            }
        }
    }

    val Stop: ImageVector by lazy {
        strokedIcon("Stop") {
            path(fill = stroke) {
                moveTo(7f, 7f); lineTo(17f, 7f); lineTo(17f, 17f); lineTo(7f, 17f); close()
            }
        }
    }

    val Download: ImageVector by lazy {
        strokedIcon("Download") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 4f); lineTo(12f, 15f)
                moveTo(7.5f, 11f); lineTo(12f, 15.5f); lineTo(16.5f, 11f)
                moveTo(5f, 19.5f); lineTo(19f, 19.5f)
            }
        }
    }

    val Pause: ImageVector by lazy {
        strokedIcon("Pause") {
            path(fill = stroke) {
                moveTo(6.5f, 5f); lineTo(10.5f, 5f); lineTo(10.5f, 19f); lineTo(6.5f, 19f); close()
                moveTo(13.5f, 5f); lineTo(17.5f, 5f); lineTo(17.5f, 19f); lineTo(13.5f, 19f); close()
            }
        }
    }

    val PlayArrow: ImageVector by lazy {
        strokedIcon("PlayArrow") {
            path(fill = stroke) {
                moveTo(8f, 5.5f); lineTo(19f, 12f); lineTo(8f, 18.5f); close()
            }
        }
    }

    val Close: ImageVector by lazy {
        strokedIcon("Close") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
                moveTo(6f, 6f); lineTo(18f, 18f)
                moveTo(18f, 6f); lineTo(6f, 18f)
            }
        }
    }

    val CheckCircle: ImageVector by lazy {
        strokedIcon("CheckCircle") {
            path(stroke = stroke, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 21f); arcTo(9f, 9f, 0f, true, true, 12f, 3f); arcTo(9f, 9f, 0f, true, true, 12f, 21f); close()
                moveTo(8.5f, 12.2f); lineTo(11f, 14.7f); lineTo(15.8f, 9.5f)
            }
        }
    }

    val Warning: ImageVector by lazy {
        strokedIcon("Warning") {
            path(stroke = stroke, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 4f); lineTo(20.5f, 19f); lineTo(3.5f, 19f); close()
                moveTo(12f, 10f); lineTo(12f, 14f)
                moveTo(12f, 16.5f); lineTo(12.01f, 16.5f)
            }
        }
    }

    val Info: ImageVector by lazy {
        strokedIcon("Info") {
            path(stroke = stroke, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round) {
                moveTo(12f, 21f); arcTo(9f, 9f, 0f, true, true, 12f, 3f); arcTo(9f, 9f, 0f, true, true, 12f, 21f); close()
                moveTo(12f, 11f); lineTo(12f, 16f)
                moveTo(12f, 8f); lineTo(12.01f, 8f)
            }
        }
    }

    val Delete: ImageVector by lazy {
        strokedIcon("Delete") {
            path(stroke = stroke, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(5f, 7f); lineTo(19f, 7f)
                moveTo(9.5f, 4.5f); lineTo(14.5f, 4.5f)
                moveTo(7f, 7f); lineTo(8f, 19.5f); lineTo(16f, 19.5f); lineTo(17f, 7f)
                moveTo(10.5f, 11f); lineTo(10.5f, 16f)
                moveTo(13.5f, 11f); lineTo(13.5f, 16f)
            }
        }
    }

    val Copy: ImageVector by lazy {
        strokedIcon("Copy") {
            path(stroke = stroke, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(9f, 9f); lineTo(19f, 9f); lineTo(19f, 20f); lineTo(9f, 20f); close()
                moveTo(15f, 9f); lineTo(15f, 5f); lineTo(5f, 5f); lineTo(5f, 16f); lineTo(9f, 16f)
            }
        }
    }

    val FolderOpen: ImageVector by lazy {
        strokedIcon("FolderOpen") {
            path(stroke = stroke, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 6.5f); lineTo(9.5f, 6.5f); lineTo(11.5f, 9f); lineTo(20f, 9f)
                lineTo(20f, 18.5f); lineTo(4f, 18.5f); close()
            }
        }
    }

    val Refresh: ImageVector by lazy {
        strokedIcon("Refresh") {
            path(stroke = stroke, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(19f, 12f)
                arcTo(7f, 7f, 0f, true, true, 16.95f, 7.05f)
                lineTo(19.5f, 9.5f)
                moveTo(19.5f, 5f); lineTo(19.5f, 9.5f); lineTo(15f, 9.5f)
            }
        }
    }

    val Sparkle: ImageVector by lazy {
        strokedIcon("Sparkle") {
            path(stroke = stroke, strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3.5f)
                lineTo(14.3f, 9.7f); lineTo(20.5f, 12f); lineTo(14.3f, 14.3f)
                lineTo(12f, 20.5f); lineTo(9.7f, 14.3f); lineTo(3.5f, 12f); lineTo(9.7f, 9.7f); close()
            }
        }
    }

    val Add: ImageVector by lazy {
        strokedIcon("Add") {
            path(stroke = stroke, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
                moveTo(12f, 5f); lineTo(12f, 19f)
                moveTo(5f, 12f); lineTo(19f, 12f)
            }
        }
    }

    val Speed: ImageVector by lazy {
        strokedIcon("Speed") {
            path(stroke = stroke, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4.5f, 16.5f)
                arcTo(8.5f, 8.5f, 0f, true, true, 19.5f, 16.5f)
                moveTo(12f, 14f); lineTo(16f, 9.5f)
            }
        }
    }

    val Tune: ImageVector by lazy {
        strokedIcon("Tune") {
            path(stroke = stroke, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round) {
                moveTo(4f, 7f); lineTo(13f, 7f); moveTo(17f, 7f); lineTo(20f, 7f)
                moveTo(4f, 17f); lineTo(7f, 17f); moveTo(11f, 17f); lineTo(20f, 17f)
                moveTo(15f, 5f); lineTo(15f, 9f)
                moveTo(9f, 15f); lineTo(9f, 19f)
            }
        }
    }
}
