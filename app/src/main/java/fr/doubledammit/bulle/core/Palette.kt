package fr.doubledammit.bulle.core

/** Palette violet / vert néon / orange (ARGB). */
object Palette {
    val VIOLET_DEEP = 0xFF4B2E83.toInt()
    val VIOLET_DARK = 0xFF2A154B.toInt()
    val METAL_DARK = 0xFF1A1A24.toInt()
    val NEON_GREEN = 0xFF39FF14.toInt()
    val LIME = 0xFF8CE000.toInt()
    val ORANGE = 0xFFFF6B00.toInt()
    val ALERT = 0xFFFF003C.toInt()
    val PANEL = 0xFF12121A.toInt()
    val BACKGROUND = 0xFF0E0B16.toInt()
    val TEXT = 0xFFE8E6F0.toInt()
    val TEXT_DIM = 0x99E8E6F0.toInt()

    /** Couleur avec une opacité 0..1. */
    fun withAlpha(color: Int, alpha: Double): Int {
        val a = (alpha.coerceIn(0.0, 1.0) * 255).toInt()
        return (color and 0x00FFFFFF) or (a shl 24)
    }
}
