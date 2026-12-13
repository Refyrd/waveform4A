package dev.waveform4a.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object AppIcons {
    val AudioFile: ImageVector by lazy {
        materialIcon("AudioFile") {
            moveTo(14f, 2f)
            horizontalLineTo(6f)
            curveTo(4.9f, 2f, 4f, 2.9f, 4f, 4f)
            verticalLineTo(20f)
            curveTo(4f, 21.1f, 4.9f, 22f, 6f, 22f)
            horizontalLineTo(18f)
            curveTo(19.1f, 22f, 20f, 21.1f, 20f, 20f)
            verticalLineTo(8f)
            lineTo(14f, 2f)
            close()
            moveTo(16f, 13f)
            horizontalLineTo(13f)
            verticalLineTo(16.75f)
            curveTo(13f, 17.99f, 11.99f, 19f, 10.75f, 19f)
            reflectiveCurveTo(8.5f, 17.99f, 8.5f, 16.75f)
            reflectiveCurveTo(9.51f, 14.5f, 10.75f, 14.5f)
            curveTo(11.32f, 14.5f, 11.84f, 14.71f, 12.24f, 15.05f)
            verticalLineTo(11f)
            horizontalLineTo(16f)
            verticalLineTo(13f)
            close()
            moveTo(13f, 9f)
            verticalLineTo(3.5f)
            lineTo(18.5f, 9f)
            horizontalLineTo(13f)
            close()
        }
    }

    val Check: ImageVector by lazy {
        materialIcon("Check") {
            moveTo(9f, 16.17f)
            lineTo(4.83f, 12f)
            lineTo(3.41f, 13.41f)
            lineTo(9f, 19f)
            lineTo(21f, 7f)
            lineTo(19.59f, 5.59f)
            close()
        }
    }

    val GraphicEq: ImageVector by lazy {
        materialIcon("GraphicEq") {
            moveTo(7f, 18f)
            horizontalLineTo(9f)
            verticalLineTo(6f)
            horizontalLineTo(7f)
            verticalLineTo(18f)
            close()
            moveTo(11f, 22f)
            horizontalLineTo(13f)
            verticalLineTo(2f)
            horizontalLineTo(11f)
            verticalLineTo(22f)
            close()
            moveTo(3f, 14f)
            horizontalLineTo(5f)
            verticalLineTo(10f)
            horizontalLineTo(3f)
            verticalLineTo(14f)
            close()
            moveTo(15f, 18f)
            horizontalLineTo(17f)
            verticalLineTo(6f)
            horizontalLineTo(15f)
            verticalLineTo(18f)
            close()
            moveTo(19f, 10f)
            verticalLineTo(14f)
            horizontalLineTo(21f)
            verticalLineTo(10f)
            horizontalLineTo(19f)
            close()
        }
    }

    val Movie: ImageVector by lazy {
        materialIcon("Movie") {
            moveTo(18f, 4f)
            lineTo(20f, 8f)
            horizontalLineTo(17f)
            lineTo(15f, 4f)
            horizontalLineTo(13f)
            lineTo(15f, 8f)
            horizontalLineTo(12f)
            lineTo(10f, 4f)
            horizontalLineTo(8f)
            lineTo(10f, 8f)
            horizontalLineTo(7f)
            lineTo(5f, 4f)
            horizontalLineTo(4f)
            curveTo(2.9f, 4f, 2.01f, 4.9f, 2.01f, 6f)
            lineTo(2f, 18f)
            curveTo(2f, 19.1f, 2.9f, 20f, 4f, 20f)
            horizontalLineTo(20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f)
            verticalLineTo(4f)
            horizontalLineTo(18f)
            close()
        }
    }

    val Palette: ImageVector by lazy {
        materialIcon("Palette") {
            moveTo(12f, 3f)
            curveTo(7.03f, 3f, 3f, 7.03f, 3f, 12f)
            curveTo(3f, 16.97f, 7.03f, 21f, 12f, 21f)
            curveTo(12.83f, 21f, 13.5f, 20.33f, 13.5f, 19.5f)
            curveTo(13.5f, 19.11f, 13.35f, 18.76f, 13.11f, 18.49f)
            curveTo(12.88f, 18.23f, 12.73f, 17.88f, 12.73f, 17.5f)
            curveTo(12.73f, 16.67f, 13.4f, 16f, 14.23f, 16f)
            horizontalLineTo(16f)
            curveTo(19.31f, 16f, 22f, 13.31f, 22f, 10f)
            curveTo(22f, 6.14f, 17.52f, 3f, 12f, 3f)
            close()
            moveTo(6.5f, 12f)
            curveTo(5.67f, 12f, 5f, 11.33f, 5f, 10.5f)
            reflectiveCurveTo(5.67f, 9f, 6.5f, 9f)
            reflectiveCurveTo(8f, 9.67f, 8f, 10.5f)
            reflectiveCurveTo(7.33f, 12f, 6.5f, 12f)
            close()
            moveTo(9.5f, 8f)
            curveTo(8.67f, 8f, 8f, 7.33f, 8f, 6.5f)
            reflectiveCurveTo(8.67f, 5f, 9.5f, 5f)
            reflectiveCurveTo(11f, 5.67f, 11f, 6.5f)
            reflectiveCurveTo(10.33f, 8f, 9.5f, 8f)
            close()
            moveTo(14.5f, 8f)
            curveTo(13.67f, 8f, 13f, 7.33f, 13f, 6.5f)
            reflectiveCurveTo(13.67f, 5f, 14.5f, 5f)
            reflectiveCurveTo(16f, 5.67f, 16f, 6.5f)
            reflectiveCurveTo(15.33f, 8f, 14.5f, 8f)
            close()
            moveTo(17.5f, 12f)
            curveTo(16.67f, 12f, 16f, 11.33f, 16f, 10.5f)
            reflectiveCurveTo(16.67f, 9f, 17.5f, 9f)
            reflectiveCurveTo(19f, 9.67f, 19f, 10.5f)
            reflectiveCurveTo(18.33f, 12f, 17.5f, 12f)
            close()
        }
    }

    val Pause: ImageVector by lazy {
        materialIcon("Pause") {
            moveTo(6f, 19f)
            horizontalLineTo(10f)
            verticalLineTo(5f)
            horizontalLineTo(6f)
            verticalLineTo(19f)
            close()
            moveTo(14f, 5f)
            verticalLineTo(19f)
            horizontalLineTo(18f)
            verticalLineTo(5f)
            horizontalLineTo(14f)
            close()
        }
    }

    val PlayArrow: ImageVector by lazy {
        materialIcon("PlayArrow") {
            moveTo(8f, 5f)
            verticalLineTo(19f)
            lineTo(19f, 12f)
            close()
        }
    }

    private fun materialIcon(
        name: String,
        block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black), pathBuilder = block)
    }.build()
}
