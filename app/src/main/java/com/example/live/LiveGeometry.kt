package com.example.live

internal object LiveGeometry {
    fun point(x: Int, y: Int, width: Int, height: Int): Pair<Float, Float>? {
        if (x !in 0..1000 || y !in 0..1000 || width <= 0 || height <= 0) return null
        return (x / 1000f * (width - 1)) to (y / 1000f * (height - 1))
    }
}
