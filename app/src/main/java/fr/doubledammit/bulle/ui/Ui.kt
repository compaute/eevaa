package fr.doubledammit.bulle.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import fr.doubledammit.bulle.core.Palette

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).toInt()

/** Petits constructeurs de vues (interface en code, sans XML). */
object Ui {
    fun panelBackground(ctx: Context, border: Int = Palette.NEON_GREEN, fill: Int = Palette.PANEL) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = ctx.dp(14).toFloat()
        setStroke(ctx.dp(1.5f), border)
    }

    fun text(ctx: Context, s: CharSequence, size: Float = 15f, color: Int = Palette.TEXT, bold: Boolean = false) =
        TextView(ctx).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setLineSpacing(0f, 1.2f)
        }

    fun title(ctx: Context, s: String) = text(ctx, s, 16f, Palette.NEON_GREEN, bold = true)

    fun button(ctx: Context, label: String, color: Int = Palette.NEON_GREEN, onClick: () -> Unit) = TextView(ctx).apply {
        text = label
        textSize = 14f
        setTextColor(color)
        gravity = Gravity.CENTER
        setPadding(ctx.dp(12), ctx.dp(8), ctx.dp(12), ctx.dp(8))
        background = GradientDrawable().apply {
            cornerRadius = ctx.dp(10).toFloat()
            setStroke(ctx.dp(1), color)
        }
        isClickable = true
        setOnClickListener { onClick() }
    }

    fun filledButton(ctx: Context, label: String, onClick: () -> Unit) = button(ctx, label, Palette.METAL_DARK, onClick).apply {
        background = GradientDrawable().apply {
            cornerRadius = ctx.dp(10).toFloat()
            setColor(Palette.NEON_GREEN)
        }
        setTypeface(typeface, Typeface.BOLD)
    }

    fun column(ctx: Context, spacingDp: Int = 8) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        dividerDrawable = GradientDrawable().apply { setSize(1, ctx.dp(spacingDp)) }
    }

    fun row(ctx: Context, spacingDp: Int = 8) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        dividerDrawable = GradientDrawable().apply { setSize(ctx.dp(spacingDp), 1) }
    }

    fun card(ctx: Context, title: String, vararg content: View) = column(ctx).apply {
        background = panelBackground(ctx, Palette.VIOLET_DARK, Palette.METAL_DARK)
        setPadding(ctx.dp(14), ctx.dp(14), ctx.dp(14), ctx.dp(14))
        addView(Ui.title(ctx, title))
        content.forEach { addView(it) }
    }

    fun copy(ctx: Context, text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Bulle de Pixel", text))
        Toast.makeText(ctx, "Copié", Toast.LENGTH_SHORT).show()
    }
}
