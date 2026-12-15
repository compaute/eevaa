package fr.doubledammit.bulle.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import fr.doubledammit.bulle.BuildConfig
import fr.doubledammit.bulle.assistant.AssistantSession
import fr.doubledammit.bulle.assistant.Reply
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Palette
import fr.doubledammit.bulle.core.Posture
import fr.doubledammit.bulle.core.Visuals
import fr.doubledammit.bulle.fluid.BubbleView
import fr.doubledammit.bulle.fluid.ScanCornersView
import fr.doubledammit.bulle.core.Zone
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.Liveliness
import android.graphics.RectF
import fr.doubledammit.bulle.system.AppLauncher
import fr.doubledammit.bulle.system.Box
import fr.doubledammit.bulle.system.BubbleHost
import fr.doubledammit.bulle.system.CompanionController
import fr.doubledammit.bulle.system.ImageTools
import fr.doubledammit.bulle.system.OverlayService
import fr.doubledammit.bulle.system.UpdateInfo
import fr.doubledammit.bulle.system.Updater
import java.util.concurrent.Executors
import kotlin.math.sin

/**
 * Écran principal : version, mise à jour, autorisations, lancement de la
 * bulle flottante, galerie des états, et compagnon intégré (repli si
 * l'affichage par-dessus les autres applis est refusé).
 */
class MainActivity : Activity(), BubbleHost, AssistantSession.Ui {
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private lateinit var root: FrameLayout
    private lateinit var layer: FrameLayout
    private lateinit var panelBox: FrameLayout
    private lateinit var overlayStatus: TextView
    private lateinit var overlayButton: TextView
    private lateinit var updateCard: View
    private lateinit var updateText: TextView
    private lateinit var updateButton: TextView
    private lateinit var transcript: TextView
    private lateinit var bubble: BubbleView
    private lateinit var controller: CompanionController
    private lateinit var session: AssistantSession

    private var closeView: TextView? = null
    private var scanView: ScanCornersView? = null
    private var inAppVisible = true

    /** Page au premier plan : seule condition pour écouter depuis la page (jamais en arrière-plan). */
    private var resumed = false
    private var update: UpdateInfo? = null
    private var downloading = false
    private val galleryAnimators = ArrayList<(Double) -> Unit>()
    private var galleryTime = 0.0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Palette.VIOLET_DARK
        root = FrameLayout(this).apply { setBackgroundColor(Palette.BACKGROUND) }
        root.addView(ScrollView(this).apply { addView(content()) })
        layer = FrameLayout(this)
        root.addView(layer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panelBox = FrameLayout(this).apply { setPadding(dp(10), 0, dp(10), dp(16)) }
        root.addView(
            panelBox,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM),
        )
        setContentView(root)

        session = AssistantSession(this, this)
        bubble = BubbleView(this, dp(60).toFloat())
        layer.addView(bubble, FrameLayout.LayoutParams(dp(132), dp(132)))
        controller = CompanionController(this, bubble)
        // Le calque doit être mesuré avant de placer le compagnon.
        layer.post { controller.start() }
        handler.post(galleryTick)
        handleRequest(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleRequest(intent)
    }

    /** Bulle a besoin d'une autorisation pour une demande vocale (« appelle maman ») : on la demande ici. */
    private fun handleRequest(intent: Intent?) {
        if (intent?.action == ACTION_REQUEST_CONTACTS &&
            checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQ_PERMS)
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        session.reload()
        controller.setLiveliness(session.settings.liveliness)
        controller.showAnimationIds = session.settings.showAnimationIds
        controller.wanderingEnabled = session.settings.wanderingEnabled
        controller.wanderDelayMs = session.settings.wanderDelayMinutes * 60_000L
        refreshOverlayState()
        checkForUpdate()
        session.setWakeWordActive(!OverlayService.running && inAppVisible)
    }

    override fun onPause() {
        resumed = false
        session.setWakeWordActive(false)
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        controller.stop()
        session.destroy()
        io.shutdownNow()
        super.onDestroy()
    }

    // ------------------------------------------------------------- Contenu

    private fun content(): View = Ui.column(this, 12).apply {
        setPadding(dp(16), dp(20), dp(16), dp(140))
        addView(Ui.text(this@MainActivity, "Bulle de Pixel", 24f, Palette.NEON_GREEN, bold = true))
        // Version affichée en clair (et dans le menu de la bulle).
        addView(Ui.text(this@MainActivity, "Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})", 13f, Palette.TEXT_DIM))
        transcript = Ui.text(this@MainActivity, "", 13f, Palette.LIME).apply { visibility = View.GONE }
        addView(transcript)

        updateText = Ui.text(this@MainActivity, "", 14f)
        updateButton = Ui.button(this@MainActivity, "Mettre à jour") { startUpdate() }
        updateCard = Ui.card(this@MainActivity, "Mise à jour", updateText, updateButton).apply { visibility = View.GONE }
        addView(updateCard)

        overlayStatus = Ui.text(this@MainActivity, "", 14f)
        overlayButton = Ui.filledButton(this@MainActivity, "") { onOverlayButton() }
        addView(Ui.card(this@MainActivity, "Bulle flottante", overlayStatus, overlayButton))

        addView(
            Ui.card(
                this@MainActivity, "Autorisations",
                Ui.text(
                    this@MainActivity,
                    "Micro : pour lui parler. Contacts : « appelle maman », « envoie un message à Paul ». " +
                        "Notifications : pour voir celle du service.",
                    14f,
                ),
                Ui.row(this@MainActivity).apply {
                    addView(Ui.button(this@MainActivity, "Micro") { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_PERMS) })
                    addView(Ui.button(this@MainActivity, "Contacts") { requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQ_PERMS) })
                    if (Build.VERSION.SDK_INT >= 33) {
                        addView(Ui.button(this@MainActivity, "Notifications") {
                            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_PERMS)
                        })
                    }
                    addView(Ui.button(this@MainActivity, "Paramètres", Palette.ORANGE) {
                        startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                    })
                },
            ),
        )

        addView(
            Ui.card(
                this@MainActivity, "Commandes",
                Ui.text(
                    this@MainActivity,
                    "« reste statique en haut à droite », « écrase-toi en haut », « promène-toi », « cache-toi sur le bord », " +
                        "« reviens au centre », « analyse l'écran », « analyse une image ». Tout le reste part à l'IA.",
                    14f,
                ),
            ),
        )

        addView(Ui.card(this@MainActivity, "Galerie des états", gallery()))

        addView(
            Ui.card(
                this@MainActivity, "Batterie et capture d'écran",
                Ui.text(
                    this@MainActivity,
                    "La bulle flottante tourne dans un service au premier plan (notification « Bulle de Pixel active »). " +
                        "Si Android la coupe : Paramètres > Applications > Bulle de Pixel > Batterie > « Sans restriction ».\n\n" +
                        "Capture d'écran : Android demande ton accord à chaque capture (MediaProjection) et la bulle se cache " +
                        "pendant la prise. Dans le mode intégré à l'appli, seule l'import d'image est disponible.",
                    13f, Palette.TEXT_DIM,
                ),
            ),
        )
    }

    /** Les états côte à côte, animés, pour les tester visuellement. */
    private fun gallery(): View {
        val col = Ui.column(this, 10)
        val row = Ui.row(this, 8)
        fun tile(label: String, view: View, w: Int, h: Int) = Ui.column(this, 4).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = Ui.panelBackground(this@MainActivity, Palette.VIOLET_DARK, Palette.BACKGROUND)
            setPadding(dp(4), dp(6), dp(4), dp(6))
            addView(view, LinearLayout.LayoutParams(w, h))
            addView(Ui.text(this@MainActivity, label, 12f).apply { gravity = Gravity.CENTER })
        }
        for (mode in listOf(BubbleMode.IDLE, BubbleMode.WANDERING, BubbleMode.LISTENING, BubbleMode.THINKING, BubbleMode.SPEAKING)) {
            val v = BubbleView(this, dp(42).toFloat())
            galleryAnimators += { t ->
                v.visuals = when (mode) {
                    BubbleMode.LISTENING -> Visuals(mode, audioLevel = (0.5 + 0.45 * sin(t * 5) * sin(t * 1.7)).coerceIn(0.0, 1.0))
                    BubbleMode.THINKING -> Visuals(mode, heat = (t % 6) / 6)
                    BubbleMode.WANDERING -> Visuals(mode, motionX = dp(45) * sin(t * 1.2))
                    else -> Visuals(mode)
                }
            }
            row.addView(tile(mode.label, v, dp(96), dp(96)))
        }
        val dock = BubbleView(this, dp(42).toFloat()).apply { dockLeft = false }
        row.addView(tile(BubbleMode.DOCKED.label, dock, dp(24), dp(96)))
        col.addView(HorizontalScrollView(this).apply { addView(row) })

        val band = BubbleView(this, dp(42).toFloat()).apply { visuals = Visuals(BubbleMode.SQUASHED) }
        col.addView(tile(BubbleMode.SQUASHED.label, band, ViewGroup.LayoutParams.MATCH_PARENT, dp(64)))

        col.addView(
            Ui.row(this).apply {
                addView(Ui.button(this@MainActivity, "Rejouer le lancement") { recreate() })
                addView(Ui.button(this@MainActivity, "Tester le scan et l'agglutination") {
                    // Démo : scan, puis agglutination sur une zone fictive et retour vers la masse.
                    onScan(true)
                    handler.postDelayed({ onFocusZone(Zone(0.15, 0.3, 0.85, 0.42)) }, 2500)
                })
            },
        )
        return col
    }

    private val galleryTick = object : Runnable {
        override fun run() {
            galleryTime += 0.05
            galleryAnimators.forEach { it(galleryTime) }
            handler.postDelayed(this, 50)
        }
    }

    // ------------------------------------------------------- Bulle flottante

    private fun refreshOverlayState() {
        val granted = Settings.canDrawOverlays(this)
        val running = OverlayService.running
        overlayStatus.text = when {
            running -> "Bulle flottante active par-dessus les autres applis."
            granted -> "Autorisation accordée. La bulle est pour l'instant intégrée à cette page."
            else -> "Sans l'autorisation « Afficher par-dessus d'autres applis », la bulle reste utilisable dans cette page."
        }
        overlayButton.text = when {
            running -> "Arrêter la bulle flottante"
            granted -> "Lancer la bulle flottante"
            else -> "Autoriser l'affichage par-dessus"
        }
        layer.visibility = if (!running && inAppVisible) View.VISIBLE else View.GONE
        // Bulle flottante arrêtée depuis cette page : l'écoute revient ici.
        if (resumed) session.setWakeWordActive(!running && inAppVisible)
    }

    private fun onOverlayButton() {
        when {
            OverlayService.running -> OverlayService.stop(this)
            Settings.canDrawOverlays(this) -> {
                session.dismiss()
                // Une seule écoute à la fois : la bulle flottante prend le micro.
                session.setWakeWordActive(false)
                OverlayService.start(this)
                Toast.makeText(this, "Bulle flottante lancée.", Toast.LENGTH_SHORT).show()
            }
            else -> startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        handler.postDelayed({ refreshOverlayState() }, 400)
    }

    // ---------------------------------------------------------- Mise à jour

    private fun checkForUpdate() {
        if (downloading) return
        io.execute {
            val info = Updater.check(BuildConfig.VERSION_CODE)
            runOnUiThread {
                update = info
                if (info == null) {
                    updateCard.visibility = View.GONE
                } else {
                    updateCard.visibility = View.VISIBLE
                    updateText.text = "Nouvelle version ${info.tag} disponible (installée : ${BuildConfig.VERSION_NAME})."
                    updateButton.text = "Mettre à jour"
                    startUpdate()
                }
            }
        }
    }

    /** Télécharge l'APK puis ouvre l'installeur Android. */
    private fun startUpdate() {
        val info = update ?: return
        if (downloading) return
        if (!Updater.canInstall(this)) {
            updateText.text = "Autorise Bulle de Pixel à installer des applis, puis reviens ici."
            updateButton.text = "Autoriser l'installation"
            updateButton.setOnClickListener { Updater.openInstallPermission(this) }
            return
        }
        downloading = true
        updateButton.visibility = View.GONE
        io.execute {
            val result = runCatching {
                Updater.download(this, info) { p -> runOnUiThread { updateText.text = "Téléchargement de ${info.tag} : $p %" } }
            }
            runOnUiThread {
                downloading = false
                updateButton.visibility = View.VISIBLE
                result.onSuccess {
                    updateText.text = "Confirme l'installation de ${info.tag}."
                    updateButton.text = "Installer"
                    updateButton.setOnClickListener { _ -> Updater.install(this, it) }
                    Updater.install(this, it)
                }.onFailure { e ->
                    updateText.text = "Échec du téléchargement : ${e.message}"
                    updateButton.text = "Réessayer"
                    updateButton.setOnClickListener { startUpdate() }
                }
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val ok = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        Toast.makeText(this, if (ok) "Autorisation accordée." else "Autorisation refusée.", Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------- Compagnon intégré (repli)

    override val screenWidth get() = layer.width
    override val screenHeight get() = layer.height
    override val topInset = 0
    override val bottomInset = 0

    override fun moveBubble(box: Box) {
        val p = bubble.layoutParams as FrameLayout.LayoutParams
        p.leftMargin = box.x
        p.topMargin = box.y
        p.width = box.w
        p.height = box.h
        bubble.layoutParams = p
    }

    override fun showCloseTarget(show: Boolean, active: Boolean) {
        if (!show) {
            closeView?.let { layer.removeView(it) }
            closeView = null
            return
        }
        val v = closeView ?: TextView(this).apply {
            text = "✕"
            textSize = 22f
            gravity = Gravity.CENTER
            layer.addView(this, FrameLayout.LayoutParams(dp(64), dp(64), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(20) })
            closeView = this
        }
        val color = if (active) Palette.ALERT else Palette.TEXT
        v.setTextColor(color)
        v.background = Ui.panelBackground(this, color, Palette.withAlpha(Palette.METAL_DARK, 0.85)).apply { cornerRadius = dp(32).toFloat() }
    }

    override fun onTap() {
        if (session.reply != null || panelBox.childCount > 0) {
            panelBox.removeAllViews()
            session.dismiss()
        } else {
            session.toggleVoice()
        }
    }

    override fun onLongPress() {
        showPanel(
            Panels.menu(
                this, BuildConfig.VERSION_NAME, session.settings.wanderingEnabled, (root.height * 0.55).toInt(),
                MenuActions(
                    onSettings = {
                        panelBox.removeAllViews()
                        startActivity(Intent(this, SettingsActivity::class.java))
                    },
                    onToggleWandering = {
                        session.setWandering(it)
                        controller.wanderingEnabled = it
                        panelBox.removeAllViews()
                    },
                    onTextInput = { showInput() },
                    onCaptureScreen = {
                        panelBox.removeAllViews()
                        onCaptureRequested("")
                    },
                    onPickImage = {
                        panelBox.removeAllViews()
                        onPickRequested("")
                    },
                    onLastReply = {
                        panelBox.removeAllViews()
                        session.showLastReply()
                    },
                    liveliness = session.settings.liveliness,
                    onCycleIntensity = {
                        panelBox.removeAllViews()
                        session.setLiveliness(intensity = session.settings.intensity.next(), discreet = false)
                    },
                    onToggleDiscreet = {
                        panelBox.removeAllViews()
                        session.setLiveliness(discreet = !session.settings.discreet)
                    },
                    onDock = {
                        panelBox.removeAllViews()
                        controller.applyPosture(Posture.Docked(controller.box.centerX < layer.width / 2))
                    },
                    onSquash = {
                        panelBox.removeAllViews()
                        controller.applyPosture(Posture.SquashedTop)
                    },
                    onHide = { onCloseRequested() },
                    onQuit = { finishAndRemoveTask() },
                ),
            ),
        )
    }

    override fun onCloseRequested() {
        panelBox.removeAllViews()
        session.dismiss()
        inAppVisible = false
        refreshOverlayState()
        Toast.makeText(this, "Bulle masquée : elle reviendra au prochain lancement.", Toast.LENGTH_SHORT).show()
    }

    private fun showPanel(v: View) {
        panelBox.removeAllViews()
        panelBox.addView(v)
    }

    private fun showInput() {
        showPanel(
            Panels.input(
                this, session.keys.hasClaude,
                onSend = { text, toClaude ->
                    panelBox.removeAllViews()
                    session.submit(text, toClaude)
                },
                onCancel = { panelBox.removeAllViews() },
            ),
        )
    }

    // ------------------------------------------------------- Session.Ui

    override fun onMode(mode: BubbleMode, heavy: Boolean, error: Boolean) {
        controller.setSessionMode(mode, heavy, error)
        if (mode == BubbleMode.IDLE) transcript.visibility = View.GONE
    }

    override fun onAudioLevel(level: Double) = controller.setAudioLevel(level)

    override fun onTranscript(text: String) {
        transcript.text = "« $text »"
        transcript.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
    }

    override fun onReply(reply: Reply?) {
        if (reply == null) {
            panelBox.removeAllViews()
            return
        }
        showPanel(
            Panels.reply(
                this, reply, session.keys.hasClaude, (root.height * 0.55).toInt(),
                ReplyActions(
                    onClose = { session.dismiss() },
                    onReadAloud = { session.readAloud() },
                    onSendToClaude = { session.sendLastToClaude() },
                    onWebSearch = { q -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))) },
                    onShareImage = { Toast.makeText(this, "Recherche par image : disponible depuis la bulle flottante.", Toast.LENGTH_SHORT).show() },
                ),
            ),
        )
    }

    override fun onPosture(posture: Posture) = controller.applyPosture(posture)

    override fun onCaptureRequested(question: String) {
        Toast.makeText(this, "La capture d'écran passe par la bulle flottante : lance-la depuis cette page.", Toast.LENGTH_LONG).show()
        onMode(BubbleMode.IDLE, heavy = false, error = false)
    }

    private var pendingQuestion = ""

    override fun onPickRequested(question: String) {
        pendingQuestion = question
        @Suppress("DEPRECATION")
        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), REQ_PICK)
    }

    @Deprecated("API plateforme simple, sans dépendance AndroidX Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || uri == null) return
        io.execute {
            val file = runCatching { ImageTools.fromUri(this, uri) }.getOrNull()
            runOnUiThread {
                if (file != null) session.analyzeImage(file, pendingQuestion)
                else Toast.makeText(this, "Image illisible.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onScan(active: Boolean) {
        val existing = scanView
        if (active) {
            existing?.let { removeScan(it) }
            scanView = ScanCornersView(this).also {
                it.setSink(bubbleCenterInRoot()[0], bubbleCenterInRoot()[1])
                root.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        } else {
            existing?.release { removeScan(existing) }
        }
    }

    override fun onExpression(expression: Expression) = controller.setExpression(expression)

    override fun onScanFailed() {
        if (scanView == null) onScan(true)
        val v = scanView ?: return
        v.fail { removeScan(v) }
    }

    /** Dans l'appli, seules les images importées sont analysées : convergence vers la masse. */
    override fun onFocusZone(zone: Zone?) {
        val v = scanView ?: return
        v.setSink(bubbleCenterInRoot()[0], bubbleCenterInRoot()[1])
        val rect = zone?.let {
            RectF(
                (it.left * root.width).toFloat(), (it.top * root.height).toFloat(),
                (it.right * root.width).toFloat(), (it.bottom * root.height).toFloat(),
            )
        }
        v.focus(rect) { removeScan(v) }
    }

    private fun removeScan(v: ScanCornersView) {
        root.removeView(v)
        if (scanView === v) scanView = null
    }

    private fun bubbleCenterInRoot(): FloatArray {
        val b = IntArray(2)
        val r = IntArray(2)
        bubble.getLocationOnScreen(b)
        root.getLocationOnScreen(r)
        return floatArrayOf(b[0] - r[0] + bubble.width / 2f, b[1] - r[1] + bubble.height / 2f)
    }

    override fun onLiveliness(liveliness: Liveliness) = controller.setLiveliness(liveliness)

    override fun onAmbientLevel(level: Double) = controller.setAmbientLevel(level)

    override fun onIgnored() = controller.onIgnored()

    override fun onOpenUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    override fun onLaunchApp(name: String): String? {
        panelBox.removeAllViews()
        return AppLauncher(this).launch(name)
    }

    companion object {
        /** Ouvre l'appli pour demander l'accès aux contacts (depuis la bulle flottante). */
        const val ACTION_REQUEST_CONTACTS = "fr.doubledammit.bulle.DEMANDE_CONTACTS"
        private const val REQ_PERMS = 10
        private const val REQ_PICK = 11
    }
}
