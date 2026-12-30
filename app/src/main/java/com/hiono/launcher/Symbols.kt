package com.hiono.launcher

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Satu set ikon garis: tebal dan ujung seragam, warnanya mengikuti tint. */
object HionoIcons {
    private val paths = mapOf(
        "settings" to "M4 7h9M17 7h3M4 17h3M11 17h9M15 5a2 2 0 1 0 0 4a2 2 0 1 0 0-4M9 15a2 2 0 1 0 0 4a2 2 0 1 0 0-4",
        "search" to "M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0-14M16.2 16.2L20 20",
        "close" to "M7 7l10 10M17 7L7 17",
        "edit" to "M4 20l4-1L19 8a2.1 2.1 0 0 0-3-3L5 16zM14 7l3 3",
        "check" to "M5 12.5l4.5 4.5L19 7.5",
        "plus" to "M12 5v14M5 12h14",
        "minus" to "M6 12h12",
        "info" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 11v5M12 8v.01",
        "pin" to "M9 4h6M10 4v6l-3 4h10l-3-4V4M12 14v6",
        "folder" to "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z",
        "hide" to "M3 12s3.5-6 9-6s9 6 9 6s-3.5 6-9 6s-9-6-9-6zM12 9.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5M5 19L19 5",
        "hidden" to "M3 12s3.5-6 9-6s9 6 9 6s-3.5 6-9 6s-9-6-9-6zM12 9.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5",
        "trash" to "M4 7h16M9 7V4h6v3M6.5 7l1 13h9l1-13M10 11v5M14 11v5",
        "home" to "M4 11l8-7l8 7M6 10v10h12V10",
        "grid" to "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z",
        "dock" to "M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM7 15.5h10",
        "clock" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 7v5l3.5 2",
        "text" to "M5 6h14M12 6v13M9 19h6",
        "lock" to "M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3",
        "motion" to "M3 8h7M3 16h7M5 12h15M15 7l5 5l-5 5",
        "theme" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 3v18",
        "default" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M8 12.5l3 3l5-6",
        "order" to "M5 7h14M5 12h10M5 17h6",
        "about" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 11v5M12 8v.01",
        "wifi" to "M3 9a13 13 0 0 1 18 0M6 12.5a9 9 0 0 1 12 0M9 16a4.5 4.5 0 0 1 6 0M12 19v.01",
        "data" to "M5 19v-3M10 19v-7M15 19V8M20 19V4",
        "bluetooth" to "M7 8l10 8l-5 4V4l5 4L7 16",
        "plane" to "M12 3v18M12 9l-9 5M12 9l9 5M12 17l-4 3M12 17l4 3",
        "torch" to "M8 3h8v4l-2 3v11h-4V10L8 7zM12 13v2",
        "volume" to "M4 9h4l5-4v14l-5-4H4zM17 9a4 4 0 0 1 0 6",
        "display" to "M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8M12 2v2M12 20v2M2 12h2M20 12h2M5 5l1.5 1.5M17.5 17.5L19 19M19 5l-1.5 1.5M6.5 17.5L5 19",
        "phone" to "M22 16.92v3a2 2 0 0 1-2.18 2a19.79 19.79 0 0 1-8.63-3.07a19.5 19.5 0 0 1-6-6a19.79 19.79 0 0 1-3.07-8.67A2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72a12.84 12.84 0 0 0 .7 2.81a2 2 0 0 1-.45 2.11L8.09 9.91a16 16 0 0 0 6 6l1.27-1.27a2 2 0 0 1 2.11-.45a12.84 12.84 0 0 0 2.81.7A2 2 0 0 1 22 16.92z",
        "camera" to "M23 19a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4l2-3h6l2 3h4a2 2 0 0 1 2 2zM12 10a4 4 0 1 0 0 8a4 4 0 1 0 0-8",
        "finger" to "M12 11v4M8 18c0-4 .5-7 4-7s4 3 4 7M5 16c-.5-6 2-10 7-10s7.5 4 7 10M3 10c1-5 5-8 9-8s8 3 9 8M9.5 21c.7-1.5 1-3 1-5",
        "chevron" to "M9 5l7 7l-7 7",
        "resize" to "M8 8l9 9M17 10v7h-7",
        "more" to "M6 12v.01M12 12v.01M18 12v.01",
    )
    private val cache = HashMap<String, ImageVector>()

    fun of(kind: String): ImageVector = cache.getOrPut(kind) {
        ImageVector.Builder(kind, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = addPathNodes(paths[kind] ?: paths.getValue("more")),
            stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()
    }

    val Settings get() = of("settings")
    val Search get() = of("search")
    val Close get() = of("close")
    val Edit get() = of("edit")
    val Check get() = of("check")
    val Add get() = of("plus")
}
