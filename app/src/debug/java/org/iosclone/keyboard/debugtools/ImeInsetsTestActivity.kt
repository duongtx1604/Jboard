package org.iosclone.keyboard.debugtools

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** Debug only: shows the keyboard height apps read (WindowInsets.ime) and keeps a text box on top of it. */
class ImeInsetsTestActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        val info = TextView(this).apply { textSize = 16f; setPadding(40, 160, 40, 0) }
        val box = EditText(this).apply { hint = "Type a note"; textSize = 20f; setBackgroundColor(0xFFFFE08A.toInt()) }
        root.addView(info, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        root.addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        // Moves only while the keyboard animates in or out (like Instagram's composer).
        val anim = TextView(this).apply { text = "moves with the animation"; textSize = 20f; setBackgroundColor(0xFF9AD0FF.toInt()) }
        root.addView(anim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { bottomMargin = 140 })
        var log = ""
        ViewCompat.setWindowInsetsAnimationCallback(anim, object : androidx.core.view.WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_STOP) {
            override fun onStart(a: androidx.core.view.WindowInsetsAnimationCompat, b: androidx.core.view.WindowInsetsAnimationCompat.BoundsCompat): androidx.core.view.WindowInsetsAnimationCompat.BoundsCompat {
                log = "anim upper=" + b.upperBound.bottom; return b
            }
            override fun onProgress(insets: WindowInsetsCompat, running: MutableList<androidx.core.view.WindowInsetsAnimationCompat>): WindowInsetsCompat {
                anim.translationY = -insets.getInsets(WindowInsetsCompat.Type.ime()).bottom.toFloat(); return insets
            }
        })
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            box.translationY = -maxOf(ime, nav).toFloat()
            info.text = "$log\nime=$ime nav=$nav screen=${root.height} visible=${insets.isVisible(WindowInsetsCompat.Type.ime())}"
            insets
        }
        box.requestFocus()
    }
}
