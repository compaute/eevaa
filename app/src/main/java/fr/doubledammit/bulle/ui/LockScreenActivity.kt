package fr.doubledammit.bulle.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Palette
import fr.doubledammit.bulle.fluid.BubbleView
import fr.doubledammit.bulle.system.BubbleMirror

/**
 * Bulle en grand par-dessus l'écran verrouillé : quand on dit « Bulle » téléphone
 * verrouillé ou écran éteint, l'écran s'allume et elle apparaît au centre, écoute
 * et répond à voix haute. Le téléphone reste verrouillé (rien n'est déverrouillé
 * ni affiché d'autre). Se referme seule quelques secondes après la fin de l'échange,
 * ou d'un tap.
 */
class LockScreenActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var bubble: BubbleView
    private lateinit var status: TextView
    private var idleSince = 0L
    private var resumedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Palette.BACKGROUND
        window.navigationBarColor = Palette.BACKGROUND

        val size = (resources.displayMetrics.widthPixels * 0.42f)
        bubble = BubbleView(this, size, playIntro = true)
        status = TextView(this).apply {
            setTextColor(Palette.NEON_GREEN)
            textSize = 18f
            gravity = Gravity.CENTER
        }
        val hint = TextView(this).apply {
            text = "Touche l'écran pour la ranger"
            setTextColor(Palette.TEXT_DIM)
            textSize = 13f
            gravity = Gravity.CENTER
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val side = (size * 2.2f).toInt()
            addView(bubble, LinearLayout.LayoutParams(side, side))
            addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Palette.BACKGROUND)
            addView(col, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            setOnClickListener { finish() }
        })
    }

    override fun onStart() {
        super.onStart()
        BubbleMirror.view = bubble
        idleSince = 0L
        handler.post(watch)
    }

    override fun onResume() {
        super.onResume()
        resumedOnce = true
    }

    override fun onStop() {
        handler.removeCallbacks(watch)
        if (BubbleMirror.view === bubble) BubbleMirror.view = null
        super.onStop()
        // Plus visible après avoir été affichée (déverrouillage, bouton marche…) : elle se range.
        if (resumedOnce) finish()
    }

    /** Statut affiché et fermeture automatique après 5 s de repos. */
    private val watch = object : Runnable {
        override fun run() {
            val mode = bubble.visuals.mode
            status.text = when (mode) {
                BubbleMode.LISTENING -> "Je t'écoute…"
                BubbleMode.THINKING -> "Je réfléchis…"
                BubbleMode.SPEAKING -> ""
                else -> ""
            }
            val resting = mode != BubbleMode.LISTENING && mode != BubbleMode.THINKING && mode != BubbleMode.SPEAKING
            val now = SystemClock.uptimeMillis()
            if (!resting) idleSince = 0L else if (idleSince == 0L) idleSince = now
            if (idleSince != 0L && now - idleSince > CLOSE_AFTER_MS) {
                finish()
                return
            }
            handler.postDelayed(this, 300)
        }
    }

    companion object {
        private const val CLOSE_AFTER_MS = 5000L

        /** Téléphone verrouillé ou écran éteint. */
        fun isLockedOrOff(context: Context): Boolean {
            val km = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            val pm = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
            return km.isKeyguardLocked || !pm.isInteractive
        }

        fun intent(context: Context) = Intent(context, LockScreenActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
