package fr.doubledammit.bulle.system

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.app.ServiceCompat
import androidx.core.content.FileProvider
import fr.doubledammit.bulle.BuildConfig
import fr.doubledammit.bulle.R
import fr.doubledammit.bulle.assistant.AssistantSession
import fr.doubledammit.bulle.assistant.Reply
import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Palette
import fr.doubledammit.bulle.core.Posture
import fr.doubledammit.bulle.fluid.BubbleView
import fr.doubledammit.bulle.fluid.ScanCornersView
import fr.doubledammit.bulle.ai.Segment
import fr.doubledammit.bulle.ai.MessageParser
import fr.doubledammit.bulle.fluid.ScanStage
import fr.doubledammit.bulle.fluid.FullScreenView
import fr.doubledammit.bulle.core.Zone
import fr.doubledammit.bulle.core.Expression
import fr.doubledammit.bulle.core.Liveliness
import android.graphics.Bitmap
import android.graphics.RectF
import fr.doubledammit.bulle.ui.LockScreenActivity
import fr.doubledammit.bulle.ui.MainActivity
import fr.doubledammit.bulle.ui.MenuActions
import fr.doubledammit.bulle.ui.Panels
import fr.doubledammit.bulle.ui.ReplyActions
import fr.doubledammit.bulle.ui.SettingsActivity
import fr.doubledammit.bulle.ui.Ui
import fr.doubledammit.bulle.ui.dp
import java.io.File

/**
 * Service au premier plan qui affiche le compagnon par-dessus les autres
 * applis (SYSTEM_ALERT_WINDOW) : fenêtre de la masse liquide, fenêtre de
 * panneau (réponse, menu, saisie), effet de scan et cible de fermeture.
 */
class OverlayService : Service(), BubbleHost, AssistantSession.Ui {
    private lateinit var wm: WindowManager
    private lateinit var bubble: BubbleView
    private lateinit var bubbleParams: WindowManager.LayoutParams

    /** Fenêtre tactile transparente, limitée à la masse : le reste laisse passer les gestes. */
    private lateinit var touchView: View
    private lateinit var touchParams: WindowManager.LayoutParams
    private lateinit var controller: CompanionController
    private lateinit var session: AssistantSession
    private val handler = Handler(Looper.getMainLooper())

    private var panel: View? = null
    private var panelIsReply = false

    /** Calque plein écran (film liquide des bords, comètes, ambiance), null hors plein écran. */
    private var fullView: FullScreenView? = null
    private var scanView: ScanCornersView? = null
    private var closeView: TextView? = null
    private var pendingQuestion = ""

    /** Partage d'écran gardé ouvert : la fenêtre d'accord Android n'apparaît qu'une fois. */
    private val screen by lazy { ScreenCapturer(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        goForeground(withProjection = false)

        bubble = BubbleView(this, dp(60).toFloat())
        bubbleParams = WindowManager.LayoutParams(
            dp(132), dp(132), OVERLAY_TYPE,
            // LAYOUT_IN_SCREEN : coordonnées depuis le haut réel de l'écran (la nappe peut monter tout en haut).
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        // La fenêtre visible ne capte aucun toucher (gouttelettes qui débordent, coins vides) ;
        // une fenêtre transparente au-dessus du noyau reçoit les gestes.
        bubbleParams.flags = bubbleParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        wm.addView(bubble, bubbleParams)
        touchView = View(this)
        touchParams = WindowManager.LayoutParams(
            dp(80), dp(80), OVERLAY_TYPE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        wm.addView(touchView, touchParams)

        session = AssistantSession(this, this)
        session.reload()
        controller = CompanionController(this, bubble, touchView)
        applySettings()
        controller.start()
        androidx.core.content.ContextCompat.registerReceiver(
            this, screenReceiver,
            android.content.IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            },
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        session.setWakeWordActive(true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopSelf()
            ACTION_RELOAD -> {
                session.reload()
                applySettings()
            }
            ACTION_CAPTURE_GRANTED -> onCaptureGranted(intent)
            ACTION_IMAGE_READY -> {
                setBubbleVisibility(View.VISIBLE)
                val path = intent.getStringExtra(EXTRA_IMAGE_PATH)
                if (path != null) session.analyzeImage(File(path), intent.getStringExtra(CaptureActivity.EXTRA_QUESTION).orEmpty())
            }
            ACTION_CAPTURE_CANCELLED -> {
                setBubbleVisibility(View.VISIBLE)
                onMode(BubbleMode.IDLE, heavy = false, error = false)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        controller.stop()
        screen.stop()
        session.destroy()
        handler.removeCallbacksAndMessages(null)
        hidePanel()
        scanView?.let { removeScanWindow(it) }
        showCloseTarget(false, false)
        runCatching { wm.removeView(bubble) }
        runCatching { wm.removeView(touchView) }
        fullView?.let { removeFullView(it) }
        runCatching { unregisterReceiver(screenReceiver) }
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        handler.postDelayed({ controller.applyPosture(controller.posture) }, 300)
    }

    private fun applySettings() {
        controller.setLiveliness(session.settings.liveliness)
        controller.showAnimationIds = session.settings.showAnimationIds
        controller.wanderingEnabled = session.settings.wanderingEnabled
        controller.wanderDelayMs = session.settings.wanderDelayMinutes * 60_000L
    }

    private fun setBubbleVisibility(v: Int) {
        bubble.visibility = v
        touchView.visibility = v
    }

    /** Écran éteint : animation en pause (économie) ; l'écoute du mot « Bulle » continue. */
    private val screenReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> controller.pause()
                Intent.ACTION_SCREEN_ON -> controller.resume()
            }
        }
    }

    // --------------------------------------------------------- Premier plan

    private fun goForeground(withProjection: Boolean) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Bulle flottante", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, OverlayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Bulle de Pixel active")
            .setContentText("Touchez la bulle pour parler. Version ${BuildConfig.VERSION_NAME}")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Arrêter", stop).build())
            .setOngoing(true)
            .build()
        var types = 0
        if (Build.VERSION.SDK_INT >= 34) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        if (Build.VERSION.SDK_INT >= 30 &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        if ((withProjection || screen.isActive) && Build.VERSION.SDK_INT >= 29) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, types)
    }

    // ------------------------------------------------------- BubbleHost

    override val screenWidth: Int
        get() = if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.width() else resources.displayMetrics.widthPixels
    override val screenHeight: Int
        get() = if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.height() else resources.displayMetrics.heightPixels
    override val topInset: Int get() = systemDimen("status_bar_height")
    override val bottomInset: Int get() = systemDimen("navigation_bar_height")

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun systemDimen(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(24)
    }

    override fun moveBubble(box: Box) {
        bubbleParams.x = box.x
        bubbleParams.y = box.y
        bubbleParams.width = box.w
        bubbleParams.height = box.h
        if (bubble.isAttachedToWindow) wm.updateViewLayout(bubble, bubbleParams)
        val t = touchBox(box, controller.size)
        touchParams.x = t.x
        touchParams.y = t.y
        touchParams.width = t.w
        touchParams.height = t.h
        if (touchView.isAttachedToWindow) wm.updateViewLayout(touchView, touchParams)
    }

    override fun showCloseTarget(show: Boolean, active: Boolean) {
        val existing = closeView
        if (!show) {
            existing?.let { runCatching { wm.removeView(it) } }
            closeView = null
            return
        }
        val v = existing ?: TextView(this).apply {
            text = "✕"
            textSize = 22f
            gravity = Gravity.CENTER
            val size = dp(64)
            val p = WindowManager.LayoutParams(
                size, size, OVERLAY_TYPE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = bottomInset + dp(56)
            }
            wm.addView(this, p)
            closeView = this
        }
        val color = if (active) Palette.ALERT else Palette.TEXT
        v.setTextColor(color)
        v.background = Ui.panelBackground(this, color, Palette.withAlpha(Palette.METAL_DARK, 0.85)).apply { cornerRadius = dp(32).toFloat() }
        v.scaleX = if (active) 1.2f else 1f
        v.scaleY = v.scaleX
    }

    override fun onTap() {
        if (session.reply != null || panel != null) {
            hidePanel()
            session.dismiss()
        } else {
            session.toggleVoice()
        }
    }

    override fun onLongPress() = showMenu()

    override fun onCloseRequested() = closeWithAnimation()

    /** Fermeture : la bulle s'écrase en un trait et s'éteint (#50), puis le service s'arrête. */
    private fun closeWithAnimation() {
        hidePanel()
        controller.collapse { stopSelf() }
    }

    /** Ouverture / fermeture du calque plein écran (#36, #46, #47). */
    override fun onFullScreen(active: Boolean, x: Int, y: Int, toEdge: Boolean) {
        if (active) {
            fullView?.let { removeFullView(it) }
            val v = FullScreenView(this)
            val p = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, OVERLAY_TYPE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            )
            wm.addView(v, p)
            fullView = v
            v.openFrom(x.toFloat(), y.toFloat())
            controller.fullScreenSink = { vis -> v.visuals = vis; v.replyShown = controller.replyShown }
        } else {
            val v = fullView ?: return
            controller.fullScreenSink = null
            // Vers le bord caché : le point d'arrivée est collé à la tranche.
            val tx = if (toEdge) (if (x < screenWidth / 2) 0f else screenWidth.toFloat()) else x.toFloat()
            v.closeTo(tx, y.toFloat()) { removeFullView(v) }
        }
    }

    private fun removeFullView(v: FullScreenView) {
        runCatching { wm.removeView(v) }
        if (fullView === v) fullView = null
    }

    // --------------------------------------------------------- Panneaux

    private fun showPanel(view: View, focusable: Boolean, isReply: Boolean) {
        hidePanel()
        val container = FrameLayout(this).apply {
            setPadding(dp(10), 0, dp(10), 0)
            addView(view)
            // Toucher en dehors d'un menu le ferme.
            setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_OUTSIDE && !isReply) hidePanel()
                false
            }
        }
        var flags = WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT, OVERLAY_TYPE, flags, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM
            y = bottomInset + dp(16)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        }
        wm.addView(container, p)
        panel = container
        panelIsReply = isReply
        controller.replyShown = isReply
        if (isReply) container.post { highlightCodeIfAny(container) }
    }

    /** Plein écran : met en avant le panneau de réponse s'il contient du code (#44). */
    private fun highlightCodeIfAny(container: View) {
        val fv = fullView ?: return
        if (!controller.codeShown) {
            fv.highlight = null
            return
        }
        val loc = IntArray(2)
        container.getLocationOnScreen(loc)
        fv.highlight = RectF(loc[0].toFloat(), loc[1].toFloat(), (loc[0] + container.width).toFloat(), (loc[1] + container.height).toFloat())
    }

    private fun hidePanel() {
        panel?.let { runCatching { wm.removeView(it) } }
        panel = null
        panelIsReply = false
        controller.replyShown = false
        fullView?.highlight = null
    }

    private val panelMaxHeight get() = (screenHeight * 0.55).toInt()

    private fun showMenu() {
        showPanel(
            Panels.menu(
                this, BuildConfig.VERSION_NAME, session.settings.wanderingEnabled, panelMaxHeight,
                MenuActions(
                    onSettings = {
                        hidePanel()
                        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    },
                    onToggleWandering = { enabled ->
                        session.setWandering(enabled)
                        applySettings()
                        if (enabled) controller.applyPosture(Posture.Free)
                        hidePanel()
                    },
                    onTextInput = { showInput() },
                    onCaptureScreen = {
                        hidePanel()
                        onCaptureRequested("")
                    },
                    onPickImage = {
                        hidePanel()
                        onPickRequested("")
                    },
                    onLastReply = {
                        hidePanel()
                        session.showLastReply()
                    },
                    liveliness = session.settings.liveliness,
                    onCycleIntensity = {
                        hidePanel()
                        session.setLiveliness(intensity = session.settings.intensity.next(), discreet = false)
                    },
                    onToggleDiscreet = {
                        hidePanel()
                        session.setLiveliness(discreet = !session.settings.discreet)
                    },
                    onDock = {
                        hidePanel()
                        controller.applyPosture(Posture.Docked(controller.box.centerX < screenWidth / 2))
                    },
                    onSquash = {
                        hidePanel()
                        controller.applyPosture(Posture.SquashedTop)
                    },
                    onHide = {
                        hidePanel()
                        session.dismiss()
                        setBubbleVisibility(View.GONE)
                        handler.postDelayed({ setBubbleVisibility(View.VISIBLE) }, 5 * 60_000L)
                    },
                    onQuit = { closeWithAnimation() },
                    onFullScreen = {
                        hidePanel()
                        controller.applyPosture(if (controller.posture == Posture.FullScreen) Posture.Free else Posture.FullScreen)
                    },
                    fullScreen = controller.posture == Posture.FullScreen,
                ),
            ),
            focusable = false, isReply = false,
        )
    }

    private fun showInput() {
        showPanel(
            Panels.input(
                this, session.keys.hasClaude,
                onSend = { text, toClaude ->
                    hidePanel()
                    session.submit(text, toClaude)
                },
                onCancel = { hidePanel() },
            ),
            focusable = true, isReply = false,
        )
    }

    private fun showReply(r: Reply) {
        controller.codeShown = MessageParser.parse(r.display).any { it is Segment.Code }
        showPanel(
            Panels.reply(
                this, r, session.keys.hasClaude, panelMaxHeight,
                ReplyActions(
                    onClose = { session.dismiss() },
                    onReadAloud = { session.readAloud() },
                    onSendToClaude = { session.sendLastToClaude() },
                    onWebSearch = { q -> openWebSearch(q) },
                    onShareImage = { path -> shareImage(path) },
                ),
            ),
            focusable = false, isReply = true,
        )
    }

    private fun openWebSearch(q: String) {
        startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** Recherche par image : partage vers Google Lens / l'appli Google (ou une autre au choix). */
    private fun shareImage(path: String) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", File(path))
        val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, "Rechercher avec…").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ---------------------------------------------------- Capture d'écran

    private fun showScanWindow(show: Boolean) {
        val existing = scanView
        if (!show) {
            // Fin sans zone : les gouttelettes refluent vers la masse, puis la fenêtre disparaît.
            existing?.release { removeScanWindow(existing) }
            return
        }
        // Nouvelle analyse pendant que l'effet précédent reflue : on repart d'un effet neuf.
        existing?.let { removeScanWindow(it) }
        val v = ScanCornersView(this)
        // Les gouttelettes sont aspirées vers la masse (fenêtre plein écran : px écran ≈ px de la vue).
        val b = controller.box
        v.setSink(b.centerX.toFloat(), b.centerY.toFloat())
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, OVERLAY_TYPE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        wm.addView(v, p)
        scanView = v
        controller.scanning = true
        controller.scanStage = ScanStage.SCANNING
    }

    private fun removeScanWindow(v: ScanCornersView) {
        runCatching { wm.removeView(v) }
        if (scanView === v) {
            scanView = null
            controller.scanning = false
            controller.scanStage = ScanStage.NONE
        }
    }

    private fun onCaptureGranted(intent: Intent) {
        val code = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        @Suppress("DEPRECATION")
        val data = intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
        val question = intent.getStringExtra(CaptureActivity.EXTRA_QUESTION).orEmpty()
        if (data == null) {
            setBubbleVisibility(View.VISIBLE)
            return
        }
        // Android 14+ : le service doit être de type « mediaProjection » avant d'ouvrir la projection.
        goForeground(withProjection = true)
        val projection = (getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager).getMediaProjection(code, data)
        if (projection == null) {
            setBubbleVisibility(View.VISIBLE)
            return
        }
        screen.start(projection) {
            // Partage coupé (puce système, verrouillage…) : le prochain « capture » redemandera l'accord.
            goForeground(withProjection = false)
        }
        // Laisse disparaître la boîte de dialogue d'accord avant de capturer.
        handler.postDelayed({ screen.capture { bitmap -> onCaptured(bitmap, question) } }, 450)
    }

    private fun onCaptured(bitmap: Bitmap?, question: String) {
        setBubbleVisibility(View.VISIBLE)
        // Réglage « garder le partage ouvert » désactivé : on referme (accord redemandé la prochaine fois).
        if (!session.settings.keepScreenShare && screen.isActive) {
            screen.stop()
            goForeground(withProjection = false)
        }
        if (bitmap == null) {
            onScanFailed()
            onReply(Reply("La capture d'écran a échoué.", question, "Bulle", isError = true))
            onMode(BubbleMode.SPEAKING, heavy = false, error = true)
        } else {
            val file = ImageTools.saveJpeg(this, bitmap, "capture_${System.currentTimeMillis()}.jpg")
            session.analyzeImage(file, question.ifBlank { "Analyse cette capture d'écran." }, fromScreen = true)
        }
    }

    // ---------------------------------------------------- Session.Ui

    override fun onMode(mode: BubbleMode, heavy: Boolean, error: Boolean) {
        controller.setSessionMode(mode, heavy, error)
        // Appelée téléphone verrouillé ou écran éteint : elle apparaît en grand sur l'écran.
        if (mode == BubbleMode.LISTENING && session.settings.lockScreenWake && !BubbleMirror.isShowing &&
            LockScreenActivity.isLockedOrOff(this)
        ) {
            showOnLockScreen()
        }
    }

    /**
     * Ouvre la grande bulle par-dessus le verrouillage. Lancement direct (permis grâce à
     * « Afficher par-dessus d'autres applis ») et, en secours, notification plein écran
     * (Android 14+ : autorisation « Notifications plein écran » à accorder dans les paramètres).
     */
    private fun showOnLockScreen() {
        runCatching { startActivity(LockScreenActivity.intent(this)) }
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_WAKE, "Bulle sur l'écran verrouillé", NotificationManager.IMPORTANCE_HIGH),
        )
        val full = PendingIntent.getActivity(
            this, 2, LockScreenActivity.intent(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(this, CHANNEL_WAKE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Bulle t'écoute")
            .setCategory(Notification.CATEGORY_CALL)
            .setFullScreenIntent(full, true)
            .setAutoCancel(true)
            .setTimeoutAfter(15_000)
            .build()
        runCatching { nm.notify(WAKE_NOTIFICATION_ID, n) }
        handler.postDelayed({ nm.cancel(WAKE_NOTIFICATION_ID) }, 15_000)
    }

    override fun onAudioLevel(level: Double) = controller.setAudioLevel(level)

    override fun onTranscript(text: String) = Unit

    override fun onReply(reply: Reply?) {
        if (reply != null) showReply(reply) else if (panelIsReply) hidePanel()
    }

    override fun onPosture(posture: Posture) = controller.applyPosture(posture)

    override fun onCaptureRequested(question: String) {
        pendingQuestion = question
        hidePanel()
        // La bulle se cache pour ne pas apparaître sur la capture.
        setBubbleVisibility(View.INVISIBLE)
        scanView?.let { removeScanWindow(it) }
        when {
            // 1. Service d'accessibilité activé : aucune fenêtre de confirmation, jamais.
            ScreenshotService.isAvailable -> handler.postDelayed({
                ScreenshotService.capture { bitmap ->
                    if (bitmap != null) onCaptured(bitmap, question) else captureWithProjection(question)
                }
            }, 250)
            else -> captureWithProjection(question)
        }
    }

    /** 2. Partage d'écran déjà accordé : capture immédiate ; 3. sinon, accord Android (une fois). */
    private fun captureWithProjection(question: String) {
        setBubbleVisibility(View.INVISIBLE)
        if (screen.isActive) screen.capture { bitmap -> onCaptured(bitmap, question) }
        else CaptureActivity.start(this, CaptureActivity.MODE_SCREEN, question)
    }

    override fun onPickRequested(question: String) {
        pendingQuestion = question
        hidePanel()
        CaptureActivity.start(this, CaptureActivity.MODE_PICK, question)
    }

    override fun onScan(active: Boolean) = showScanWindow(active)

    override fun onExpression(expression: Expression) = controller.setExpression(expression)

    override fun onScanFailed() {
        if (scanView == null) showScanWindow(true)
        val v = scanView ?: return
        controller.scanStage = ScanStage.FAILED
        fullView?.fx?.alarm()
        v.fail { removeScanWindow(v) }
    }

    override fun onAmbientLevel(level: Double) = controller.setAmbientLevel(level)

    override fun onIgnored() = controller.onIgnored()

    override fun onFocusZone(zone: Zone?) {
        controller.scanStage = ScanStage.CONVERGING
        val v = scanView ?: return
        // La capture couvre tout l'écran : fractions de l'image → px écran (estimation de l'IA).
        val rect = zone?.let {
            RectF(
                (it.left * screenWidth).toFloat(), (it.top * screenHeight).toFloat(),
                (it.right * screenWidth).toFloat(), (it.bottom * screenHeight).toFloat(),
            )
        }
        val b = controller.box
        v.setSink(b.centerX.toFloat(), b.centerY.toFloat())
        v.focus(rect) { removeScanWindow(v) }
        // La bulle vient se placer à côté de ce qu'elle regarde (et y revient ensuite à sa place).
        rect?.let { controller.visit(Box(it.left.toInt(), it.top.toInt(), it.width().toInt(), it.height().toInt())) }
    }

    override fun onLiveliness(liveliness: Liveliness) = controller.setLiveliness(liveliness)

    override fun onOpenUrl(url: String) {
        hidePanel()
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun onLaunchApp(name: String): String? {
        hidePanel()
        return AppLauncher(this).launch(name)
    }

    companion object {
        const val ACTION_STOP = "fr.doubledammit.bulle.STOP"
        const val ACTION_RELOAD = "fr.doubledammit.bulle.RELOAD"
        const val ACTION_CAPTURE_GRANTED = "fr.doubledammit.bulle.CAPTURE_GRANTED"
        const val ACTION_CAPTURE_CANCELLED = "fr.doubledammit.bulle.CAPTURE_CANCELLED"
        const val ACTION_IMAGE_READY = "fr.doubledammit.bulle.IMAGE_READY"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_RESULT_DATA = "resultData"
        const val EXTRA_IMAGE_PATH = "imagePath"
        private const val CHANNEL = "bulle"
        private const val CHANNEL_WAKE = "bulle_reveil"
        private const val WAKE_NOTIFICATION_ID = 7
        private const val NOTIFICATION_ID = 42
        private const val OVERLAY_TYPE = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

        /** Vrai tant que la bulle flottante tourne. */
        @Volatile
        var running = false
            private set

        fun start(context: Context) = context.startForegroundService(Intent(context, OverlayService::class.java))

        fun stop(context: Context) = context.stopService(Intent(context, OverlayService::class.java))

        fun reload(context: Context) {
            if (running) context.startService(Intent(context, OverlayService::class.java).setAction(ACTION_RELOAD))
        }
    }
}
