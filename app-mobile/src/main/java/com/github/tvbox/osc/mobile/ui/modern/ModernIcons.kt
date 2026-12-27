package com.github.tvbox.osc.mobile.ui.modern

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 现代界面的线性图标：24 网格、1.8 线宽、圆头圆角，与播放器影院样式的 CinemaIcons 同一套笔法，
 * 页面和播放器之间观感一致。颜色由 Icon 的 tint 决定。
 */
object ModernIcons {

    val Push: ImageVector by lazy {
        icon("Push") {
            line {
                moveTo(20.5f, 3.5f)
                lineTo(14.2f, 20.5f)
                lineTo(10.3f, 13.7f)
                lineTo(3.5f, 9.8f)
                close()
                moveTo(10.3f, 13.7f); lineTo(20.5f, 3.5f)
            }
        }
    }

    val Search: ImageVector by lazy {
        icon("Search") {
            line { circle(10.8f, 10.8f, 6.3f) }
            line(2.1f) { moveTo(15.5f, 15.5f); lineTo(20f, 20f) }
        }
    }

    val Back: ImageVector by lazy {
        icon("Back") { line(2.2f) { moveTo(14.8f, 4.8f); lineTo(7.6f, 12f); lineTo(14.8f, 19.2f) } }
    }

    val ChevronRight: ImageVector by lazy {
        icon("ChevronRight") { line(2f) { moveTo(9.5f, 6f); lineTo(15.5f, 12f); lineTo(9.5f, 18f) } }
    }

    val ChevronDown: ImageVector by lazy {
        icon("ChevronDown") { line(2f) { moveTo(6f, 9.5f); lineTo(12f, 15.5f); lineTo(18f, 9.5f) } }
    }

    val Close: ImageVector by lazy {
        icon("Close") {
            line(2f) { moveTo(6.6f, 6.6f); lineTo(17.4f, 17.4f); moveTo(17.4f, 6.6f); lineTo(6.6f, 17.4f) }
        }
    }

    val History: ImageVector by lazy {
        icon("History") {
            line { circle(12f, 12f, 8.4f) }
            line { moveTo(12f, 7.4f); lineTo(12f, 12f); lineTo(15.2f, 14f) }
        }
    }

    val Heart: ImageVector by lazy { icon("Heart") { line { heart() } } }

    val HeartFill: ImageVector by lazy { icon("HeartFill") { solid(round = 1.2f) { heart() } } }

    val Star: ImageVector by lazy { icon("Star") { solid(round = 1.2f) { star(12f, 12.4f, 9f, 4.1f) } } }

    val Filter: ImageVector by lazy {
        icon("Filter") {
            line(2f) {
                moveTo(4f, 7f); lineTo(20f, 7f)
                moveTo(7f, 12f); lineTo(17f, 12f)
                moveTo(10f, 17f); lineTo(14f, 17f)
            }
        }
    }

    val Grid: ImageVector by lazy {
        icon("Grid") {
            line {
                roundRect(4f, 4f, 10.6f, 10.6f, 2f)
                roundRect(13.4f, 4f, 20f, 10.6f, 2f)
                roundRect(4f, 13.4f, 10.6f, 20f, 2f)
                roundRect(13.4f, 13.4f, 20f, 20f, 2f)
            }
        }
    }

    val ListRows: ImageVector by lazy {
        icon("ListRows") {
            line { moveTo(9f, 7f); lineTo(20f, 7f); moveTo(9f, 12f); lineTo(20f, 12f); moveTo(9f, 17f); lineTo(20f, 17f) }
            solid { circle(5f, 7f, 1.3f); circle(5f, 12f, 1.3f); circle(5f, 17f, 1.3f) }
        }
    }

    /** 笔：编辑名称 */
    val Edit: ImageVector by lazy {
        icon("Edit") {
            line {
                moveTo(14.8f, 4.6f); lineTo(19.4f, 9.2f)
                moveTo(16.9f, 3.6f); lineTo(20.4f, 7.1f); lineTo(9.2f, 18.3f); lineTo(4.8f, 19.6f); lineTo(6.1f, 15.2f); close()
            }
        }
    }

    val Trash: ImageVector by lazy {
        icon("Trash") {
            line {
                moveTo(4.5f, 7f); lineTo(19.5f, 7f)
                moveTo(9.5f, 7f); lineTo(9.5f, 4.8f); lineTo(14.5f, 4.8f); lineTo(14.5f, 7f)
                moveTo(6.4f, 7f); lineTo(7.2f, 18.6f); quadTo(7.3f, 20f, 8.7f, 20f)
                lineTo(15.3f, 20f); quadTo(16.7f, 20f, 16.8f, 18.6f); lineTo(17.6f, 7f)
            }
        }
    }

    val Play: ImageVector by lazy {
        icon("Play") { solid(round = 2.4f) { moveTo(8f, 5.6f); lineTo(18.4f, 12f); lineTo(8f, 18.4f); close() } }
    }

    /** 正序/倒序：一上一下两支箭头 */
    val Sort: ImageVector by lazy {
        icon("Sort") {
            line {
                moveTo(8f, 5f); lineTo(8f, 19f); moveTo(4.6f, 8.4f); lineTo(8f, 5f); lineTo(11.4f, 8.4f)
                moveTo(16f, 19f); lineTo(16f, 5f); moveTo(12.6f, 15.6f); lineTo(16f, 19f); lineTo(19.4f, 15.6f)
            }
        }
    }

    val Locate: ImageVector by lazy {
        icon("Locate") {
            line {
                circle(12f, 12f, 6.5f)
                moveTo(12f, 2.8f); lineTo(12f, 5.5f); moveTo(12f, 18.5f); lineTo(12f, 21.2f)
                moveTo(2.8f, 12f); lineTo(5.5f, 12f); moveTo(18.5f, 12f); lineTo(21.2f, 12f)
            }
            solid { circle(12f, 12f, 2.2f) }
        }
    }

    /** 「全部」站源：三层叠放的菱形 */
    val Layers: ImageVector by lazy {
        icon("Layers") {
            line {
                moveTo(12f, 4f); lineTo(20f, 8.4f); lineTo(12f, 12.8f); lineTo(4f, 8.4f); close()
                moveTo(4f, 12.2f); lineTo(12f, 16.6f); lineTo(20f, 12.2f)
                moveTo(4f, 16f); lineTo(12f, 20.4f); lineTo(20f, 16f)
            }
        }
    }

    val Folder: ImageVector by lazy {
        icon("Folder") {
            line {
                moveTo(3.5f, 8f); lineTo(3.5f, 6.5f); quadTo(3.5f, 5f, 5f, 5f); lineTo(9.2f, 5f); lineTo(11.2f, 7f)
                lineTo(19f, 7f); quadTo(20.5f, 7f, 20.5f, 8.5f); lineTo(20.5f, 17.5f); quadTo(20.5f, 19f, 19f, 19f)
                lineTo(5f, 19f); quadTo(3.5f, 19f, 3.5f, 17.5f); close()
            }
        }
    }

    val Check: ImageVector by lazy {
        icon("Check") { line(2.2f) { moveTo(5f, 12.5f); lineTo(9.6f, 17f); lineTo(19f, 7.2f) } }
    }

    /** 重新加载：带箭头的圆弧 */
    val Refresh: ImageVector by lazy {
        icon("Refresh") {
            line { moveTo(19f, 12f); arcTo(7f, 7f, 0f, true, true, 16.95f, 7.05f) }
            line { moveTo(17.2f, 3.6f); lineTo(17.2f, 7.4f); lineTo(13.4f, 7.4f) }
        }
    }

    /** 热搜：火苗 */
    val Flame: ImageVector by lazy {
        icon("Flame") {
            solid(round = 1.2f) {
                moveTo(12f, 3f)
                curveTo(12.6f, 6.4f, 18f, 8.8f, 18f, 14f)
                curveTo(18f, 17.6f, 15.3f, 20.5f, 12f, 20.5f)
                curveTo(8.7f, 20.5f, 6f, 17.6f, 6f, 14.2f)
                curveTo(6f, 11.8f, 7.2f, 10.2f, 8.6f, 9f)
                curveTo(8.7f, 10.8f, 9.6f, 12f, 10.8f, 12.4f)
                curveTo(10.4f, 9f, 11f, 5.6f, 12f, 3f)
                close()
            }
        }
    }

    /** 接口：屏幕 + 底座 */
    val Tv: ImageVector by lazy {
        icon("Tv") {
            line { roundRect(3.5f, 5f, 20.5f, 16.5f, 2.6f); moveTo(9f, 20f); lineTo(15f, 20f) }
        }
    }

    /** 建议词：左上方向的箭头（点按把词填进输入框） */
    val ArrowUpLeft: ImageVector by lazy {
        icon("ArrowUpLeft") {
            line { moveTo(17f, 17f); lineTo(7f, 7f); moveTo(7f, 14f); lineTo(7f, 7f); lineTo(14f, 7f) }
        }
    }

    val Plus: ImageVector by lazy {
        icon("Plus") { line(2f) { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) } }
    }

    val Minus: ImageVector by lazy {
        icon("Minus") { line(2f) { moveTo(5f, 12f); lineTo(19f, 12f) } }
    }

    val Gear: ImageVector by lazy {
        icon("Gear") { line { gear(12f, 12f, 9.2f, 6.9f, 8); circle(12f, 12f, 3f) } }
    }

    /** 弹幕搜索：气泡 + 放大镜 */
    val DanmakuSearch: ImageVector by lazy {
        icon("DanmakuSearch") {
            line {
                moveTo(11f, 17.5f); lineTo(7f, 20.5f); lineTo(7f, 17.5f); lineTo(6f, 17.5f)
                arcTo(3f, 3f, 0f, false, true, 3f, 14.5f); lineTo(3f, 7.5f)
                arcTo(3f, 3f, 0f, false, true, 6f, 4.5f); lineTo(14.5f, 4.5f)
            }
            line { circle(17f, 11f, 3.3f) }
            line(2f) { moveTo(19.4f, 13.4f); lineTo(21.4f, 15.4f) }
        }
    }

    val Info: ImageVector by lazy {
        icon("Info") {
            line { circle(12f, 12f, 8.6f); moveTo(12f, 11f); lineTo(12f, 16.6f) }
            solid { circle(12f, 7.7f, 1.25f) }
        }
    }

    /** 置顶：顶线 + 向上箭头 */
    val PinTop: ImageVector by lazy {
        icon("PinTop") {
            line {
                moveTo(5.5f, 5.5f); lineTo(18.5f, 5.5f)
                moveTo(12f, 19f); lineTo(12f, 9f)
                moveTo(8f, 13f); lineTo(12f, 9f); lineTo(16f, 13f)
            }
        }
    }

    /** 拖动排序手柄：两条等宽横线 */
    val DragHandle: ImageVector by lazy {
        icon("DragHandle") {
            line(2f) {
                moveTo(6f, 9.5f); lineTo(18f, 9.5f)
                moveTo(6f, 14.5f); lineTo(18f, 14.5f)
            }
        }
    }
}

// ---------------------------------------------------------------- 绘制工具

private const val Stroke = 1.8f

private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(
        name = "Modern.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(block).build()

private fun ImageVector.Builder.line(width: Float = Stroke, block: PathBuilder.() -> Unit) {
    path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = block,
    )
}

/** 实心路径；[round] > 0 时同色描一圈圆角，把尖角磨圆 */
private fun ImageVector.Builder.solid(round: Float = 0f, block: PathBuilder.() -> Unit) {
    path(
        fill = SolidColor(Color.Black),
        stroke = if (round > 0f) SolidColor(Color.Black) else null,
        strokeLineWidth = round,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = block,
    )
}

private fun PathBuilder.roundRect(l: Float, t: Float, r: Float, b: Float, rad: Float) {
    moveTo(l + rad, t)
    lineTo(r - rad, t)
    arcTo(rad, rad, 0f, false, true, r, t + rad)
    lineTo(r, b - rad)
    arcTo(rad, rad, 0f, false, true, r - rad, b)
    lineTo(l + rad, b)
    arcTo(rad, rad, 0f, false, true, l, b - rad)
    lineTo(l, t + rad)
    arcTo(rad, rad, 0f, false, true, l + rad, t)
    close()
}

private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
    moveTo(cx - r, cy)
    arcTo(r, r, 0f, true, true, cx + r, cy)
    arcTo(r, r, 0f, true, true, cx - r, cy)
    close()
}

private fun PathBuilder.heart() {
    moveTo(12f, 20f)
    curveTo(12f, 20f, 3.5f, 14.8f, 3.5f, 9.2f)
    curveTo(3.5f, 6.6f, 5.5f, 4.6f, 8f, 4.6f)
    curveTo(9.7f, 4.6f, 11.1f, 5.5f, 12f, 6.9f)
    curveTo(12.9f, 5.5f, 14.3f, 4.6f, 16f, 4.6f)
    curveTo(18.5f, 4.6f, 20.5f, 6.6f, 20.5f, 9.2f)
    curveTo(20.5f, 14.8f, 12f, 20f, 12f, 20f)
    close()
}

/** 五角星：外圆/内圆交替取 10 个点 */
private fun PathBuilder.star(cx: Float, cy: Float, rOut: Float, rIn: Float) {
    for (i in 0 until 10) {
        val r = if (i % 2 == 0) rOut else rIn
        val a = Math.toRadians((-90.0 + i * 36.0))
        val x = cx + r * kotlin.math.cos(a).toFloat()
        val y = cy + r * kotlin.math.sin(a).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

private fun PathBuilder.gear(cx: Float, cy: Float, rOut: Float, rIn: Float, teeth: Int) {
    val step = 360f / teeth
    fun x(r: Float, deg: Float) = cx + r * kotlin.math.cos(Math.toRadians(deg.toDouble())).toFloat()
    fun y(r: Float, deg: Float) = cy + r * kotlin.math.sin(Math.toRadians(deg.toDouble())).toFloat()
    for (i in 0 until teeth) {
        val a = i * step - 90f
        if (i == 0) moveTo(x(rIn, a - step * 0.3f), y(rIn, a - step * 0.3f))
        lineTo(x(rOut, a - step * 0.17f), y(rOut, a - step * 0.17f))
        arcTo(rOut, rOut, 0f, false, true, x(rOut, a + step * 0.17f), y(rOut, a + step * 0.17f))
        lineTo(x(rIn, a + step * 0.3f), y(rIn, a + step * 0.3f))
        val next = (i + 1) * step - 90f - step * 0.3f
        arcTo(rIn, rIn, 0f, false, true, x(rIn, next), y(rIn, next))
    }
    close()
}
