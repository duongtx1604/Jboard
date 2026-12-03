package org.iosclone.keyboard.view

import android.graphics.Typeface

/**
 * Settings › Animation Speed and Key Font, read by every view that animates or draws keys.
 * speed 1 = iOS; 0 = no animation (things appear and go at once).
 */
object Motion {
    @Volatile var speed: Float = 1f

    fun speedFor(choice: String): Float = when (choice) {
        "off" -> 0f
        "slow" -> 0.6f
        "fast" -> 1.6f
        else -> 1f
    }

    /** Elapsed real time as animation time; past every animation's end when motion is off. */
    fun progressMs(realMs: Long): Long = if (speed <= 0f) Long.MAX_VALUE / 4 else (realMs * speed).toLong()

    /** A duration in real milliseconds (0 when motion is off). */
    fun durationMs(ms: Long): Long = if (speed <= 0f) 0L else (ms / speed).toLong()

    @Volatile var keyTypeface: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        private set
    private var fontChoice = "system"

    val FONTS = linkedMapOf(
        "system" to "Default", "light" to "Light", "medium" to "Medium", "bold" to "Bold",
        "condensed" to "Condensed", "serif" to "Serif", "mono" to "Monospace", "rounded" to "Casual"
    )

    /** Where imported key fonts live (set by the keyboard and Settings). */
    @Volatile var fontDir: java.io.File? = null
    private val customCache = HashMap<String, Typeface>()

    fun typefaceFor(choice: String): Typeface = when {
        choice.startsWith("custom:") -> custom(choice) ?: Typeface.create("sans-serif", Typeface.NORMAL)
        else -> builtIn(choice)
    }

    /** An imported font; null when its file is gone or unreadable (the default is used then). */
    private fun custom(choice: String): Typeface? = synchronized(customCache) {
        val f = fontDir?.let { java.io.File(it, java.io.File(choice.removePrefix("custom:")).name) }?.takeIf { it.isFile } ?: return null
        val key = f.absolutePath + ":" + f.length()
        customCache[key] ?: org.iosclone.keyboard.settings.CustomFonts.load(f)?.also { customCache[key] = it }
    }

    private fun builtIn(choice: String): Typeface = when (choice) {
        "light" -> Typeface.create("sans-serif-light", Typeface.NORMAL)
        "medium" -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        "bold" -> Typeface.create("sans-serif", Typeface.BOLD)
        "condensed" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        "serif" -> Typeface.create("serif", Typeface.NORMAL)
        "mono" -> Typeface.create("monospace", Typeface.NORMAL)
        "rounded" -> Typeface.create("casual", Typeface.NORMAL)
        else -> Typeface.create("sans-serif", Typeface.NORMAL)
    }

    fun apply(animation: String, font: String) {
        speed = speedFor(animation)
        // Custom fonts are looked up each time (the file may have been deleted).
        if (font != fontChoice || font.startsWith("custom:")) { fontChoice = font; keyTypeface = typefaceFor(font) }
    }
}
