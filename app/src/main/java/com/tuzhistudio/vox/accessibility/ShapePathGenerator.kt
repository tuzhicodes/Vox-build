package com.tuzhistudio.vox.accessibility

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object ShapePathGenerator {

    /**
     * Generates normalized (0..1000) multi-stroke polylines for common shapes/drawings
     * centered around (cx, cy) with given radius/size.
     */
    fun generateShapeStrokes(
        shapeName: String,
        cxNorm: Float = 500f,
        cyNorm: Float = 520f,
        sizeNorm: Float = 220f
    ): List<List<Pair<Float, Float>>> {
        val r = sizeNorm.coerceIn(40f, 420f)
        return when (shapeName.trim().uppercase()) {
            "CIRCLE" -> listOf(circlePoints(cxNorm, cyNorm, r, 36))
            "SQUARE" -> listOf(
                listOf(
                    cxNorm - r to cyNorm - r,
                    cxNorm + r to cyNorm - r,
                    cxNorm + r to cyNorm + r,
                    cxNorm - r to cyNorm + r,
                    cxNorm - r to cyNorm - r
                )
            )
            "RECTANGLE" -> listOf(
                listOf(
                    cxNorm - r * 1.25f to cyNorm - r * 0.75f,
                    cxNorm + r * 1.25f to cyNorm - r * 0.75f,
                    cxNorm + r * 1.25f to cyNorm + r * 0.75f,
                    cxNorm - r * 1.25f to cyNorm + r * 0.75f,
                    cxNorm - r * 1.25f to cyNorm - r * 0.75f
                )
            )
            "TRIANGLE" -> listOf(
                listOf(
                    cxNorm to cyNorm - r,
                    cxNorm + r to cyNorm + r * 0.8f,
                    cxNorm - r to cyNorm + r * 0.8f,
                    cxNorm to cyNorm - r
                )
            )
            "STAR" -> {
                val pts = mutableListOf<Pair<Float, Float>>()
                val innerR = r * 0.42f
                for (i in 0..10) {
                    val angle = -PI / 2.0 + i * (PI / 5.0)
                    val rad = if (i % 2 == 0) r else innerR
                    pts.add(
                        (cxNorm + rad * cos(angle)).toFloat() to
                            (cyNorm + rad * sin(angle)).toFloat()
                    )
                }
                listOf(pts)
            }
            "HEART" -> {
                val pts = mutableListOf<Pair<Float, Float>>()
                val scale = r / 16f
                for (deg in 0..360 step 10) {
                    val t = deg * PI / 180.0
                    val x = 16.0 * Math.pow(sin(t), 3.0)
                    val y = -(13.0 * cos(t) - 5.0 * cos(2 * t) - 2.0 * cos(3 * t) - cos(4 * t))
                    pts.add((cxNorm + x * scale).toFloat() to (cyNorm + y * scale).toFloat())
                }
                listOf(pts)
            }
            "HOUSE" -> {
                val wallTop = cyNorm - r * 0.2f
                val wallBottom = cyNorm + r * 0.9f
                val left = cxNorm - r * 0.85f
                val right = cxNorm + r * 0.85f
                val roofPeak = cyNorm - r
                listOf(
                    // Base box
                    listOf(
                        left to wallTop,
                        right to wallTop,
                        right to wallBottom,
                        left to wallBottom,
                        left to wallTop
                    ),
                    // Roof
                    listOf(
                        left - r * 0.1f to wallTop,
                        cxNorm to roofPeak,
                        right + r * 0.1f to wallTop
                    ),
                    // Door
                    listOf(
                        cxNorm - r * 0.22f to wallBottom,
                        cxNorm - r * 0.22f to wallBottom - r * 0.55f,
                        cxNorm + r * 0.22f to wallBottom - r * 0.55f,
                        cxNorm + r * 0.22f to wallBottom
                    )
                )
            }
            "SMILEY" -> {
                val face = circlePoints(cxNorm, cyNorm, r, 32)
                val leftEye = circlePoints(cxNorm - r * 0.36f, cyNorm - r * 0.28f, r * 0.1f, 12)
                val rightEye = circlePoints(cxNorm + r * 0.36f, cyNorm - r * 0.28f, r * 0.1f, 12)
                val smile = (25..155 step 10).map { deg ->
                    val rad = deg * PI / 180.0
                    (cxNorm + r * 0.52f * cos(rad)).toFloat() to
                        (cyNorm + r * 0.1f + r * 0.45f * sin(rad)).toFloat()
                }
                listOf(face, leftEye, rightEye, smile)
            }
            "ARROW" -> listOf(
                listOf(cxNorm - r to cyNorm, cxNorm + r to cyNorm),
                listOf(
                    cxNorm + r * 0.45f to cyNorm - r * 0.45f,
                    cxNorm + r to cyNorm,
                    cxNorm + r * 0.45f to cyNorm + r * 0.45f
                )
            )
            else -> listOf(
                listOf(cxNorm - r to cyNorm, cxNorm + r to cyNorm)
            )
        }
    }

    private fun circlePoints(cx: Float, cy: Float, radius: Float, steps: Int): List<Pair<Float, Float>> {
        return (0..steps).map { i ->
            val angle = 2.0 * PI * i / steps
            (cx + radius * cos(angle)).toFloat() to (cy + radius * sin(angle)).toFloat()
        }
    }
}
