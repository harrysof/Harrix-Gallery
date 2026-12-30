package com.harrix.gallery.helpers

import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Pure, reversible mapping from pinch distance to continuous grid columns.
 * Columns are inversely proportional to finger distance, so the cells scale one-to-one with
 * the fingers in both directions. Values outside 1..max are compressed elastically.
 */
object HxGridPinchMath {
    const val MAX_COLUMNS = MAX_COLUMN_COUNT
    private const val LOWER_RESIST_MAX = 0.24f
    private const val LOWER_RESIST_RANGE = 0.35f
    private const val UPPER_RESIST_MAX = 1.8f
    private const val UPPER_RESIST_RANGE = 2.2f
    private const val BASE_SNAP_EPSILON = 0.002f
    private const val VELOCITY_PROJECTION_SECONDS = 0.085f

    fun rawColumns(
        startColumns: Int,
        adjustedStartDistance: Float,
        distanceBias: Float,
        fingerDistance: Float,
        maxColumns: Int = MAX_COLUMNS,
    ): Float {
        val scale = ((fingerDistance + distanceBias) / adjustedStartDistance).coerceAtLeast(0.01f)
        return (startColumns.toFloat() / scale).coerceIn(0f, maxColumns * 8f)
    }

    fun applyElasticResistance(rawColumns: Float, maxColumns: Int = MAX_COLUMNS): Float = when {
        rawColumns < 1f -> {
            val excess = 1f - rawColumns
            1f - LOWER_RESIST_MAX * (1f - exp(-excess / LOWER_RESIST_RANGE))
        }

        rawColumns > maxColumns.toFloat() -> {
            val excess = rawColumns - maxColumns
            maxColumns + UPPER_RESIST_MAX * (1f - exp(-excess / UPPER_RESIST_RANGE))
        }

        else -> rawColumns
    }

    fun columns(
        startColumns: Int,
        adjustedStartDistance: Float,
        distanceBias: Float,
        fingerDistance: Float,
        maxColumns: Int = MAX_COLUMNS,
    ): Float = applyElasticResistance(
        rawColumns(startColumns, adjustedStartDistance, distanceBias, fingerDistance, maxColumns),
        maxColumns,
    )

    fun baseSpan(columns: Float, maxColumns: Int = MAX_COLUMNS): Int =
        ceil(columns - BASE_SNAP_EPSILON).toInt().coerceIn(1, maxColumns)

    fun nearestSpan(columns: Float, maxColumns: Int = MAX_COLUMNS): Int =
        columns.roundToInt().coerceIn(1, maxColumns)

    fun targetSpan(columns: Float, velocityColumnsPerSecond: Float, maxColumns: Int = MAX_COLUMNS): Int =
        (columns + velocityColumnsPerSecond * VELOCITY_PROJECTION_SECONDS)
            .roundToInt()
            .coerceIn(1, maxColumns)

    fun visualScale(baseSpan: Int, columns: Float): Float = baseSpan / columns.coerceAtLeast(0.01f)
}
