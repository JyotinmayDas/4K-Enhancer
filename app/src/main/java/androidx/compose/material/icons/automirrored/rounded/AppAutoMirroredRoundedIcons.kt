package androidx.compose.material.icons.automirrored.rounded

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.vector.ImageVector

private var _playlistPlay: ImageVector? = null
val Icons.AutoMirrored.Rounded.PlaylistPlay: ImageVector
    get() {
        _playlistPlay?.let { return it }
        _playlistPlay = materialIcon(name = "AutoMirrored.Rounded.PlaylistPlay", autoMirror = true) {
            materialPath {
                moveTo(5.0f, 10.0f)
                horizontalLineToRelative(10.0f)
                curveToRelative(0.55f, 0f, 1f, 0.45f, 1f, 1f)
                reflectiveCurveToRelative(-0.45f, 1f, -1.0f, 1f)
                lineTo(5.0f, 12.0f)
                curveToRelative(-0.55f, 0f, -1.0f, -0.45f, -1.0f, -1.0f)
                reflectiveCurveToRelative(0.45f, -1.0f, 1f, -1.0f)
                close()
                moveTo(5.0f, 6.0f)
                horizontalLineToRelative(10.0f)
                curveToRelative(0.55f, 0f, 1f, 0.45f, 1f, 1f)
                reflectiveCurveToRelative(-0.45f, 1f, -1.0f, 1f)
                lineTo(5.0f, 8.0f)
                curveToRelative(-0.55f, 0f, -1.0f, -0.45f, -1.0f, -1.0f)
                reflectiveCurveToRelative(0.45f, -1.0f, 1f, -1.0f)
                close()
                moveTo(5.0f, 14.0f)
                horizontalLineToRelative(6.0f)
                curveToRelative(0.55f, 0f, 1f, 0.45f, 1f, 1f)
                reflectiveCurveToRelative(-0.45f, 1f, -1.0f, 1f)
                lineTo(5.0f, 16.0f)
                curveToRelative(-0.55f, 0f, -1.0f, -0.45f, -1.0f, -1.0f)
                reflectiveCurveToRelative(0.45f, -1.0f, 1f, -1.0f)
                close()
                moveTo(14.0f, 14.88f)
                verticalLineToRelative(4.23f)
                curveToRelative(0f, 0.39f, 0.42f, 0.63f, 0.76f, 0.43f)
                lineToRelative(3.53f, -2.12f)
                curveToRelative(0.32f, -0.19f, 0.32f, -0.66f, 0f, -0.86f)
                lineToRelative(-3.53f, -2.12f)
                curveToRelative(-0.34f, -0.19f, -0.76f, 0.05f, -0.76f, 0.44f)
                close()
            }
        }
        return _playlistPlay!!
    }

private var _rotateRight: ImageVector? = null
val Icons.AutoMirrored.Rounded.RotateRight: ImageVector
    get() {
        _rotateRight?.let { return it }
        _rotateRight = materialIcon(name = "AutoMirrored.Rounded.RotateRight", autoMirror = true) {
            materialPath {
                moveTo(14.83f, 4.83f)
                lineTo(12.7f, 2.7f)
                curveToRelative(-0.62f, -0.62f, -1.7f, -0.18f, -1.7f, 0.71f)
                verticalLineToRelative(0.66f)
                curveTo(7.06f, 4.56f, 4.0f, 7.92f, 4.0f, 12.0f)
                curveToRelative(0f, 3.64f, 2.43f, 6.71f, 5.77f, 7.68f)
                curveToRelative(0.62f, 0.18f, 1.23f, -0.32f, 1.23f, -0.96f)
                verticalLineToRelative(-0.03f)
                curveToRelative(0f, -0.43f, -0.27f, -0.82f, -0.68f, -0.94f)
                curveTo(7.82f, 17.03f, 6.0f, 14.73f, 6.0f, 12.0f)
                curveToRelative(0f, -2.97f, 2.16f, -5.43f, 5.0f, -5.91f)
                verticalLineToRelative(1.53f)
                curveToRelative(0f, 0.89f, 1.07f, 1.33f, 1.7f, 0.71f)
                lineToRelative(2.13f, -2.08f)
                curveToRelative(0.4f, -0.38f, 0.4f, -1.02f, 0f, -1.42f)
                close()
                moveTo(19.67f, 9.76f)
                curveToRelative(-0.16f, -0.55f, -0.38f, -1.08f, -0.66f, -1.59f)
                curveToRelative(-0.31f, -0.57f, -1.1f, -0.66f, -1.56f, -0.2f)
                lineToRelative(-0.01f, 0.01f)
                curveToRelative(-0.31f, 0.31f, -0.38f, 0.78f, -0.17f, 1.16f)
                curveToRelative(0.2f, 0.37f, 0.36f, 0.76f, 0.48f, 1.16f)
                curveToRelative(0.12f, 0.42f, 0.51f, 0.7f, 0.94f, 0.7f)
                horizontalLineToRelative(0.02f)
                curveToRelative(0.65f, 0f, 1.15f, -0.62f, 0.96f, -1.24f)
                close()
                moveTo(13.0f, 18.68f)
                verticalLineToRelative(0.02f)
                curveToRelative(0f, 0.65f, 0.62f, 1.14f, 1.24f, 0.96f)
                curveToRelative(0.55f, -0.16f, 1.08f, -0.38f, 1.59f, -0.66f)
                curveToRelative(0.57f, -0.31f, 0.66f, -1.1f, 0.2f, -1.56f)
                lineToRelative(-0.02f, -0.02f)
                curveToRelative(-0.31f, -0.31f, -0.78f, -0.38f, -1.16f, -0.17f)
                curveToRelative(-0.37f, 0.21f, -0.76f, 0.37f, -1.16f, 0.49f)
                curveToRelative(-0.41f, 0.12f, -0.69f, 0.51f, -0.69f, 0.94f)
                close()
                moveTo(17.44f, 16.03f)
                curveToRelative(0.46f, 0.46f, 1.25f, 0.37f, 1.56f, -0.2f)
                curveToRelative(0.28f, -0.51f, 0.5f, -1.04f, 0.67f, -1.59f)
                curveToRelative(0.18f, -0.62f, -0.31f, -1.24f, -0.96f, -1.24f)
                horizontalLineToRelative(-0.02f)
                curveToRelative(-0.44f, 0f, -0.82f, 0.28f, -0.94f, 0.7f)
                curveToRelative(-0.12f, 0.4f, -0.28f, 0.79f, -0.48f, 1.17f)
                curveToRelative(-0.21f, 0.38f, -0.13f, 0.86f, 0.17f, 1.16f)
                close()
            }
        }
        return _rotateRight!!
    }

private var _volumeOff: ImageVector? = null
val Icons.AutoMirrored.Rounded.VolumeOff: ImageVector
    get() {
        _volumeOff?.let { return it }
        _volumeOff = materialIcon(name = "AutoMirrored.Rounded.VolumeOff", autoMirror = true) {
            materialPath {
                moveTo(3.63f, 3.63f)
                curveToRelative(-0.39f, 0.39f, -0.39f, 1.02f, 0f, 1.41f)
                lineTo(7.29f, 8.7f)
                lineTo(7.0f, 9.0f)
                lineTo(4.0f, 9.0f)
                curveToRelative(-0.55f, 0f, -1.0f, 0.45f, -1.0f, 1f)
                verticalLineToRelative(4.0f)
                curveToRelative(0f, 0.55f, 0.45f, 1f, 1f, 1f)
                horizontalLineToRelative(3.0f)
                lineToRelative(3.29f, 3.29f)
                curveToRelative(0.63f, 0.63f, 1.71f, 0.18f, 1.71f, -0.71f)
                verticalLineToRelative(-4.17f)
                lineToRelative(4.18f, 4.18f)
                curveToRelative(-0.49f, 0.37f, -1.02f, 0.68f, -1.6f, 0.91f)
                curveToRelative(-0.36f, 0.15f, -0.58f, 0.53f, -0.58f, 0.92f)
                curveToRelative(0f, 0.72f, 0.73f, 1.18f, 1.39f, 0.91f)
                curveToRelative(0.8f, -0.33f, 1.55f, -0.77f, 2.22f, -1.31f)
                lineToRelative(1.34f, 1.34f)
                curveToRelative(0.39f, 0.39f, 1.02f, 0.39f, 1.41f, 0f)
                curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0f, -1.41f)
                lineTo(5.05f, 3.63f)
                curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.42f, 0f)
                close()
                moveTo(19.0f, 12.0f)
                curveToRelative(0f, 0.82f, -0.15f, 1.61f, -0.41f, 2.34f)
                lineToRelative(1.53f, 1.53f)
                curveToRelative(0.56f, -1.17f, 0.88f, -2.48f, 0.88f, -3.87f)
                curveToRelative(0f, -3.83f, -2.4f, -7.11f, -5.78f, -8.4f)
                curveToRelative(-0.59f, -0.23f, -1.22f, 0.23f, -1.22f, 0.86f)
                verticalLineToRelative(0.19f)
                curveToRelative(0f, 0.38f, 0.25f, 0.71f, 0.61f, 0.85f)
                curveTo(17.18f, 6.54f, 19.0f, 9.06f, 19.0f, 12.0f)
                close()
                moveTo(10.29f, 5.71f)
                lineToRelative(-0.17f, 0.17f)
                lineTo(12.0f, 7.76f)
                lineTo(12.0f, 6.41f)
                curveToRelative(0f, -0.89f, -1.08f, -1.33f, -1.71f, -0.7f)
                close()
                moveTo(16.5f, 12.0f)
                curveToRelative(0f, -1.77f, -1.02f, -3.29f, -2.5f, -4.03f)
                verticalLineToRelative(1.79f)
                lineToRelative(2.48f, 2.48f)
                curveToRelative(0.01f, -0.08f, 0.02f, -0.16f, 0.02f, -0.24f)
                close()
            }
        }
        return _volumeOff!!
    }

private var _volumeUp: ImageVector? = null
val Icons.AutoMirrored.Rounded.VolumeUp: ImageVector
    get() {
        _volumeUp?.let { return it }
        _volumeUp = materialIcon(name = "AutoMirrored.Rounded.VolumeUp", autoMirror = true) {
            materialPath {
                moveTo(3.0f, 10.0f)
                verticalLineToRelative(4.0f)
                curveToRelative(0f, 0.55f, 0.45f, 1f, 1f, 1f)
                horizontalLineToRelative(3.0f)
                lineToRelative(3.29f, 3.29f)
                curveToRelative(0.63f, 0.63f, 1.71f, 0.18f, 1.71f, -0.71f)
                lineTo(12.0f, 6.41f)
                curveToRelative(0f, -0.89f, -1.08f, -1.34f, -1.71f, -0.71f)
                lineTo(7.0f, 9.0f)
                lineTo(4.0f, 9.0f)
                curveToRelative(-0.55f, 0f, -1.0f, 0.45f, -1.0f, 1f)
                close()
                moveTo(16.5f, 12.0f)
                curveToRelative(0f, -1.77f, -1.02f, -3.29f, -2.5f, -4.03f)
                verticalLineToRelative(8.05f)
                curveToRelative(1.48f, -0.73f, 2.5f, -2.25f, 2.5f, -4.02f)
                close()
                moveTo(14.0f, 4.45f)
                verticalLineToRelative(0.2f)
                curveToRelative(0f, 0.38f, 0.25f, 0.71f, 0.6f, 0.85f)
                curveTo(17.18f, 6.53f, 19.0f, 9.06f, 19.0f, 12.0f)
                reflectiveCurveToRelative(-1.82f, 5.47f, -4.4f, 6.5f)
                curveToRelative(-0.36f, 0.14f, -0.6f, 0.47f, -0.6f, 0.85f)
                verticalLineToRelative(0.2f)
                curveToRelative(0f, 0.63f, 0.63f, 1.07f, 1.21f, 0.85f)
                curveTo(18.6f, 19.11f, 21.0f, 15.84f, 21.0f, 12.0f)
                reflectiveCurveToRelative(-2.4f, -7.11f, -5.79f, -8.4f)
                curveToRelative(-0.58f, -0.23f, -1.21f, 0.22f, -1.21f, 0.85f)
                close()
            }
        }
        return _volumeUp!!
    }
