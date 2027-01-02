package com.example.live

internal object LiveVoices {
    const val DEFAULT = "Charon"
    val options = linkedMapOf(
        "Charon" to "Bilgilendirici", "Puck" to "Enerjik", "Kore" to "Kararlı",
        "Fenrir" to "Canlı", "Aoede" to "Akıcı", "Leda" to "Genç",
        "Orus" to "Net", "Zephyr" to "Parlak"
    )
    fun resolve(value: String): String = options.keys.firstOrNull { it.equals(value, true) } ?: DEFAULT
}
