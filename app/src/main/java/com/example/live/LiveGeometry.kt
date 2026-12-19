package com.example.live

internal object LiveGeometry {
    fun normalize(pixel: Int, extent: Int): Int =
        if (extent <= 1) 0 else kotlin.math.round(pixel.coerceIn(0, extent - 1) * 1000.0 / (extent - 1)).toInt()

    fun matchesDisplay(width: Int, height: Int, displayWidth: Int, displayHeight: Int): Boolean =
        width > 0 && height > 0 && kotlin.math.abs(width - displayWidth) <= 2 &&
            kotlin.math.abs(height - displayHeight) <= 2

    fun point(x: Int, y: Int, width: Int, height: Int): Pair<Float, Float>? {
        if (x !in 0..1000 || y !in 0..1000 || width <= 0 || height <= 0) return null
        return (x / 1000f * (width - 1)) to (y / 1000f * (height - 1))
    }
}

