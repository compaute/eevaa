package fr.doubledammit.bulle.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import fr.doubledammit.bulle.ai.MessageParser
import fr.doubledammit.bulle.ai.Segment
import fr.doubledammit.bulle.assistant.Reply
import fr.doubledammit.bulle.core.Liveliness
import fr.doubledammit.bulle.core.Palette

/** Actions de la fenêtre de réponse. */
class ReplyActions(
    val onClose: () -> Unit,
    val onReadAloud: () -> Unit,
    val onSendToClaude: () -> Unit,
    val onWebSearch: (String) -> Unit,
    val onShareImage: (String) -> Unit,
)

/** Actions du menu (appui long). */
class MenuActions(
    val onSettings: () -> Unit,
    val onToggleWandering: (Boolean) -> Unit,
    val onTextInput: () -> Unit,
    val onCaptureScreen: () -> Unit,
    val onPickImage: () -> Unit,
    val onDock: () -> Unit,
    val onLastReply: () -> Unit,
    /** Expressivité : intensité actuelle, mode discret (menu rapide). */
    val liveliness: Liveliness,
    val onCycleIntensity: () -> Unit,
    val onToggleDiscreet: () -> Unit,
    /** Plein écran (bulle flottante seulement). */
    val onFullScreen: (() -> Unit)? = null,
    val fullScreen: Boolean = false,
    val onSquash: () -> Unit,
    val onHide: () -> Unit,
    val onQuit: () -> Unit,
)

object Panels {
    private fun frame(ctx: Context, border: Int, inner: View, maxHeightPx: Int): View {
        val scroll = object : ScrollView(ctx) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST))
            }
        }
        scroll.background = Ui.panelBackground(ctx, border)
        scroll.setPadding(ctx.dp(14), ctx.dp(10), ctx.dp(14), ctx.dp(10))
        scroll.addView(inner)
        return scroll
    }

    /** Fenêtre de réponse sombre à bordure vert néon (rouge si erreur), code copiable. */
    fun reply(ctx: Context, r: Reply, canSendToClaude: Boolean, maxHeightPx: Int, a: ReplyActions): View {
        val border = if (r.isError) Palette.ALERT else Palette.NEON_GREEN
        val col = Ui.column(ctx, 6)

        val header = Ui.row(ctx).apply {
            val src = Ui.text(ctx, r.source, 12f, if (r.fromClaude) Palette.ORANGE else border).apply {
                setPadding(ctx.dp(8), ctx.dp(2), ctx.dp(8), ctx.dp(2))
                background = GradientDrawable().apply {
                    cornerRadius = ctx.dp(6).toFloat()
                    setStroke(ctx.dp(1), if (r.fromClaude) Palette.ORANGE else border)
                }
            }
            addView(src)
            addView(
                Ui.text(ctx, r.question, 12f, Palette.TEXT_DIM).apply { maxLines = 1 },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(Ui.button(ctx, "✕", Palette.TEXT) { a.onClose() })
        }
        col.addView(header)

        for (s in MessageParser.parse(r.display)) {
            when (s) {
                is Segment.Text -> col.addView(
                    Ui.text(ctx, s.text, 15f, if (r.isError) Palette.ALERT else Palette.TEXT).apply { setTextIsSelectable(true) },
                )
                is Segment.Code -> col.addView(codeBlock(ctx, s))
            }
        }

        val actions = Ui.row(ctx, 6)
        if (!r.isError) actions.addView(Ui.button(ctx, "Lire", Palette.LIME) { a.onReadAloud() })
        actions.addView(Ui.button(ctx, "Copier tout") { Ui.copy(ctx, r.display) })
        if (canSendToClaude && !r.fromClaude && r.question.isNotBlank()) {
            actions.addView(Ui.button(ctx, "Envoyer à Claude", Palette.ORANGE) { a.onSendToClaude() })
        }
        r.searchQuery?.let { q -> actions.addView(Ui.button(ctx, "Rechercher : $q") { a.onWebSearch(q) }) }
        r.imagePath?.let { p -> actions.addView(Ui.button(ctx, "Recherche par image") { a.onShareImage(p) }) }
        col.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(actions) })
        return frame(ctx, border, col, maxHeightPx)
    }

    private fun codeBlock(ctx: Context, s: Segment.Code): View {
        val box = Ui.column(ctx, 4).apply {
            background = GradientDrawable().apply {
                setColor(Palette.METAL_DARK)
                cornerRadius = ctx.dp(8).toFloat()
                setStroke(ctx.dp(1), Palette.VIOLET_DEEP)
            }
            setPadding(ctx.dp(10), ctx.dp(6), ctx.dp(10), ctx.dp(10))
        }
        box.addView(
            Ui.row(ctx).apply {
                addView(
                    Ui.text(ctx, s.language.ifBlank { "code" }, 12f, Palette.LIME).apply { typeface = Typeface.MONOSPACE },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(Ui.button(ctx, "Copier") { Ui.copy(ctx, s.code) })
            },
        )
        box.addView(
            HorizontalScrollView(ctx).apply {
                addView(Ui.text(ctx, s.code, 13f).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) })
            },
        )
        return box
    }

    /** Menu des options, avec la version de l'appli. */
    fun menu(ctx: Context, version: String, wanderingEnabled: Boolean, maxHeightPx: Int, a: MenuActions): View {
        val col = Ui.column(ctx, 6)
        col.addView(Ui.text(ctx, "Bulle de Pixel · version $version", 12f, Palette.TEXT_DIM))
        fun item(label: String, color: Int = Palette.TEXT, action: () -> Unit) =
            col.addView(Ui.button(ctx, label, color, action).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL })
        item("Paramètres", action = a.onSettings)
        item(if (wanderingEnabled) "Mode Promenade : activé" else "Mode Promenade : désactivé") { a.onToggleWandering(!wanderingEnabled) }
        item("Saisie texte", action = a.onTextInput)
        item("Dernière réponse", action = a.onLastReply)
        item("Animation : ${a.liveliness.intensity.label} (changer)", action = a.onCycleIntensity)
        item(
            if (a.liveliness.discreet) "Mode discret : activé" else "Mode discret : désactivé",
            if (a.liveliness.discreet) Palette.NEON_GREEN else Palette.TEXT, a.onToggleDiscreet,
        )
        item("Capture d'écran et analyse", Palette.NEON_GREEN, a.onCaptureScreen)
        item("Importer une image", Palette.NEON_GREEN, a.onPickImage)
        a.onFullScreen?.let { item(if (a.fullScreen) "Quitter le plein écran" else "Plein écran", Palette.NEON_GREEN, it) }
        item("Replier sur le bord", action = a.onDock)
        item("S'écraser en haut", action = a.onSquash)
        item("Masquer 5 minutes", action = a.onHide)
        item("Quitter", Palette.ALERT, a.onQuit)
        return frame(ctx, Palette.NEON_GREEN, col, maxHeightPx)
    }

    /** Saisie clavier, avec envoi direct à Claude en option. */
    fun input(ctx: Context, claudeAvailable: Boolean, onSend: (String, Boolean) -> Unit, onCancel: () -> Unit): View {
        val col = Ui.column(ctx, 8)
        val field = EditText(ctx).apply {
            hint = "Pose ta question, ou « écrase-toi en haut »…"
            setHintTextColor(Palette.TEXT_DIM)
            setTextColor(Palette.TEXT)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 1
            maxLines = 6
            background = GradientDrawable().apply {
                cornerRadius = ctx.dp(8).toFloat()
                setStroke(ctx.dp(1), Palette.VIOLET_DEEP)
            }
            setPadding(ctx.dp(10), ctx.dp(8), ctx.dp(10), ctx.dp(8))
        }
        col.addView(field)
        val claude = CheckBox(ctx).apply {
            text = "Envoyer à Claude"
            setTextColor(Palette.ORANGE)
            visibility = if (claudeAvailable) View.VISIBLE else View.GONE
        }
        col.addView(
            Ui.row(ctx).apply {
                addView(claude, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(Ui.button(ctx, "Annuler", Palette.TEXT) { onCancel() })
                addView(Ui.filledButton(ctx, "Envoyer") {
                    val t = field.text.toString().trim()
                    if (t.isNotEmpty()) onSend(t, claude.isChecked && claudeAvailable)
                })
            },
        )
        field.requestFocus()
        return FrameLayout(ctx).apply {
            background = Ui.panelBackground(ctx)
            setPadding(ctx.dp(12), ctx.dp(12), ctx.dp(12), ctx.dp(12))
            addView(col)
        }
    }
}
