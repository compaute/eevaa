package fr.doubledammit.bulle.fluid

import fr.doubledammit.bulle.core.BubbleMode
import fr.doubledammit.bulle.core.Expression

/** Les 3 modes d'affichage de la spécification. */
enum class DisplayMode { BUBBLE, EDGE, FULLSCREEN }

/**
 * Catalogue des 50 animations de la spécification (numéros identiques), avec le mode où elles
 * jouent et l'endroit du code qui les réalise. [AnimationDirector] dit lesquelles sont actives.
 */
enum class Anim(val id: Int, val mode: DisplayMode, val label: String, val where: String) {
    BREATH(1, DisplayMode.BUBBLE, "Respiration liquide", "MicroLife.breath + frémissements de surface (FluidSwarm.selectMerging)"),
    ORBIT(2, DisplayMode.BUBBLE, "Orbite de gouttelettes", "FluidSwarm.orbiters + LiquidRenderer.drawOrbiters"),
    LAUNCH(3, DisplayMode.BUBBLE, "Déploiement au lancement", "FluidSwarm.updateIntro"),
    VOICE_BURST(4, DisplayMode.BUBBLE, "Détection vocale immédiate", "FluidSwarm.ring (ondes concentriques d'écoute)"),
    VU_METER(5, DisplayMode.BUBBLE, "Réaction au volume", "FluidSwarm.updateLevel"),
    VORTEX(6, DisplayMode.BUBBLE, "Vortex de réflexion", "FluidSwarm.vortex + LiquidRenderer.drawFilaments"),
    HEAT(7, DisplayMode.BUBBLE, "Montée en charge orange", "CompanionController.heat"),
    GAZE_LOCK(8, DisplayMode.BUBBLE, "Je te regarde", "FluidSwarm.lock"),
    EYE_PURSUIT(9, DisplayMode.BUBBLE, "Poursuite oculaire", "FluidSwarm.updateEyes (mouvement / regard imposé)"),
    BLINK(10, DisplayMode.BUBBLE, "Clignement naturel et asymétrique", "MicroLife"),
    TEASING(11, DisplayMode.BUBBLE, "Air taquin", "FluidSwarm.updateTease, EyeStyle.SIDE/SMIRK"),
    ENTHUSIASM(12, DisplayMode.BUBBLE, "Impulsion enthousiaste", "FluidSwarm (bounce + anneaux orange)"),
    PERPLEXED(13, DisplayMode.BUBBLE, "Air perplexe", "FluidSwarm (sag + gouttes qui coulent), EyeStyle.SAD"),
    FOCUS_CODE(14, DisplayMode.BUBBLE, "Mode concentré / code (Claude)", "FluidSwarm.squarePulse (impulsions structurées vert/orange)"),
    CURIOUS_WALK(15, DisplayMode.BUBBLE, "Promenade curieuse avec traînée", "WanderBrain + FluidSwarm (traînée)"),
    OBSERVE_PAUSE(16, DisplayMode.BUBBLE, "Pause d'observation", "WanderBrain (pauses, regard)"),
    ANCHORED(17, DisplayMode.BUBBLE, "Statique dans un coin", "Visuals.anchored"),
    SQUASHED(18, DisplayMode.BUBBLE, "Écrasée en haut avec reflet", "FluidSwarm (nappe) + LiquidRenderer (crête et reflet)"),
    AGGLUTINATE(19, DisplayMode.BUBBLE, "Agglutination sur cible", "Agglutination + CompanionController.visit (pseudopode)"),
    ALERT(20, DisplayMode.BUBBLE, "Alerte critique + vibration", "heat rouge + vibration courte"),
    EDGE_HALO(21, DisplayMode.EDGE, "Halo pulsant discret", "DockSliver + LiquidRenderer.drawDock"),
    PEEK_WAKE(22, DisplayMode.EDGE, "Sortie de tête à l'appel", "CompanionController.enterPeek"),
    SNEAK_PEEK(23, DisplayMode.EDGE, "Coup d'œil en douce", "EdgeLife (peekLeft)"),
    CORNER_GLANCE(24, DisplayMode.EDGE, "Regard de coin", "EdgeLife.peekGazeX"),
    TOUCH_WAKE(25, DisplayMode.EDGE, "Réveil au toucher", "EdgeLife.touchGlow"),
    HIDDEN_VOICE(26, DisplayMode.EDGE, "Voix perçue en mode caché", "EdgeLife.voice"),
    EDGE_CURIOSITY(27, DisplayMode.EDGE, "Curiosité le long d'un bord", "Visuals.lean (pause près d'un bord)"),
    WATCH_BLINK(28, DisplayMode.EDGE, "Clignement de surveillance", "EdgeLife.watchBlink"),
    IMPATIENCE(29, DisplayMode.EDGE, "Impatience / frisson", "EdgeLife.shiver"),
    SULK(30, DisplayMode.EDGE, "Air boudeur", "EdgeLife.sulk"),
    MAGNET(31, DisplayMode.EDGE, "Glissade d'aimantation", "EdgeLife.enter"),
    EXTRACT(32, DisplayMode.EDGE, "Extraction progressive", "glisser depuis le bord (étirement)"),
    NOTIFY(33, DisplayMode.EDGE, "Notification silencieuse", "EdgeLife.notify"),
    EDGE_ALERT(34, DisplayMode.EDGE, "Alerte bordure rouge", "EdgeLife.alert"),
    DEEP_SLEEP(35, DisplayMode.EDGE, "Sommeil profond", "EdgeLife.sleep"),
    FS_OPEN(36, DisplayMode.FULLSCREEN, "Ouverture plein écran en essaim", "FullScreenFx.open"),
    SCAN_CORNERS(37, DisplayMode.FULLSCREEN, "Coins de scan", "ScanCornersView"),
    SCAN_SWEEP(38, DisplayMode.FULLSCREEN, "Balayage vert néon", "ScanCornersView"),
    SCAN_CONVERGE(39, DisplayMode.FULLSCREEN, "Convergence vers la zone analysée", "Agglutination (GATHER/HOLD)"),
    FS_LISTEN(40, DisplayMode.FULLSCREEN, "Cadre d'écoute plein écran", "FullScreenFx (LISTENING)"),
    FS_THINK(41, DisplayMode.FULLSCREEN, "Champ de réflexion ambiant", "FullScreenFx.flow"),
    FS_FOCUS(42, DisplayMode.FULLSCREEN, "Focus central « je te regarde »", "CompanionController (plein écran)"),
    FS_TONE(43, DisplayMode.FULLSCREEN, "Ambiance selon le ton", "FullScreenFx.tint"),
    FS_CODE(44, DisplayMode.FULLSCREEN, "Mise en avant du code", "FullScreenView.highlight"),
    FS_RADAR(45, DisplayMode.FULLSCREEN, "Onde radar de recherche visuelle", "Agglutination.radar"),
    FS_TO_CORNER(46, DisplayMode.FULLSCREEN, "Rétraction vers un coin", "FullScreenFx.close (coin)"),
    FS_TO_EDGE(47, DisplayMode.FULLSCREEN, "Rétraction vers le bord", "FullScreenFx.close (bord)"),
    FS_ALERT(48, DisplayMode.FULLSCREEN, "Onde d'alerte plein écran", "FullScreenFx.alarm / Agglutination.fail"),
    FS_READING(49, DisplayMode.FULLSCREEN, "Mode calme / lecture", "FullScreenFx.reading"),
    SHUTDOWN(50, DisplayMode.FULLSCREEN, "Fermeture / mise en veille", "collapseScale (BubbleView.collapse)"),
}

/** Où en est la posture vis-à-vis des modes de la spécification. */
enum class PostureKind { FREE, WANDER, PINNED, CENTER, SQUASHED, DOCKED, FULLSCREEN }

/** Phase de l'effet de scan, s'il y en a un. */
enum class ScanStage { NONE, SCANNING, CONVERGING, FAILED }

/** Plein écran : ouverture, actif, rétraction vers un coin / un bord, ou absent. */
enum class FullStage { NONE, OPENING, ACTIVE, TO_CORNER, TO_EDGE }

/** Photographie de l'état, suffisante pour savoir quelles animations jouent. */
data class DirectorState(
    val mode: BubbleMode = BubbleMode.IDLE,
    val expression: Expression = Expression.NEUTRAL,
    val posture: PostureKind = PostureKind.FREE,
    val introPlaying: Boolean = false,
    val audioLevel: Double = 0.0,
    val heat: Double = 0.0,
    val heavy: Boolean = false,
    val error: Boolean = false,
    val lock: Double = 0.0,
    val teasePhase: Int = 0,
    val moving: Boolean = false,
    val wanderPaused: Boolean = false,
    val leaning: Boolean = false,
    val dragging: Boolean = false,
    val dragFromEdge: Boolean = false,
    val peeking: Boolean = false,
    val sneakPeek: Boolean = false,
    val edgeTouch: Boolean = false,
    val edgeVoice: Boolean = false,
    val edgeShiver: Boolean = false,
    val edgeSulk: Boolean = false,
    val edgeEnter: Boolean = false,
    val edgeNotify: Boolean = false,
    val edgeAlert: Boolean = false,
    val edgeSleep: Boolean = false,
    val edgeWatchBlink: Boolean = false,
    val visiting: Boolean = false,
    val scan: ScanStage = ScanStage.NONE,
    val full: FullStage = FullStage.NONE,
    val replyShown: Boolean = false,
    val codeShown: Boolean = false,
    val closing: Boolean = false,
)

/** Animations actives pour un état donné (calcul pur, testé : les 50 sont atteignables). */
object AnimationDirector {
    fun active(s: DirectorState): Set<Anim> {
        val a = LinkedHashSet<Anim>()
        val docked = s.posture == PostureKind.DOCKED && !s.peeking
        val talking = s.mode == BubbleMode.LISTENING || s.mode == BubbleMode.SPEAKING || s.mode == BubbleMode.THINKING

        if (s.closing) a += Anim.SHUTDOWN
        if (s.introPlaying) a += Anim.LAUNCH

        if (!docked) {
            // Bulle sur l'écran.
            a += Anim.BREATH
            a += Anim.BLINK
            if (s.posture != PostureKind.SQUASHED) a += Anim.ORBIT
            if (s.mode == BubbleMode.LISTENING) {
                a += Anim.VOICE_BURST
                if (s.audioLevel > 0.05) a += Anim.VU_METER
            }
            if (s.mode == BubbleMode.THINKING) a += Anim.VORTEX
            if (s.heat > 0.3 && !s.error) a += Anim.HEAT
            if (s.lock > 0.5) a += Anim.GAZE_LOCK
            if (s.moving || s.dragging) a += Anim.EYE_PURSUIT
            if (s.expression == Expression.TEASING) a += Anim.TEASING
            if (s.expression == Expression.HAPPY) a += Anim.ENTHUSIASM
            if (s.expression == Expression.UNSURE) a += Anim.PERPLEXED
            if (s.expression == Expression.FOCUSED || (s.mode == BubbleMode.THINKING && s.heavy)) a += Anim.FOCUS_CODE
            if (s.posture == PostureKind.WANDER && s.moving) a += Anim.CURIOUS_WALK
            if (s.wanderPaused) a += Anim.OBSERVE_PAUSE
            if (s.posture == PostureKind.PINNED && !talking) a += Anim.ANCHORED
            if (s.posture == PostureKind.SQUASHED) a += Anim.SQUASHED
            if (s.visiting || s.scan == ScanStage.CONVERGING) a += Anim.AGGLUTINATE
            if (s.error || s.expression == Expression.ALERT) a += Anim.ALERT
            if (s.leaning) a += Anim.EDGE_CURIOSITY
        }

        // Bulle repliée sur le bord.
        if (s.posture == PostureKind.DOCKED) {
            if (docked) a += Anim.EDGE_HALO
            if (s.peeking && !s.sneakPeek) a += Anim.PEEK_WAKE
            if (s.sneakPeek) {
                a += Anim.SNEAK_PEEK
                a += Anim.CORNER_GLANCE
            }
            if (s.edgeTouch) a += Anim.TOUCH_WAKE
            if (s.edgeVoice) a += Anim.HIDDEN_VOICE
            if (s.edgeWatchBlink) a += Anim.WATCH_BLINK
            if (s.edgeShiver) a += Anim.IMPATIENCE
            if (s.edgeSulk) a += Anim.SULK
            if (s.edgeEnter) a += Anim.MAGNET
            if (s.edgeNotify) a += Anim.NOTIFY
            if (s.edgeAlert) a += Anim.EDGE_ALERT
            if (s.edgeSleep) a += Anim.DEEP_SLEEP
        }
        if (s.dragging && s.dragFromEdge) a += Anim.EXTRACT

        // Plein écran et analyse d'écran.
        when (s.scan) {
            ScanStage.SCANNING -> {
                a += Anim.SCAN_CORNERS
                a += Anim.SCAN_SWEEP
                a += Anim.FS_RADAR
            }
            ScanStage.CONVERGING -> {
                a += Anim.SCAN_CORNERS
                a += Anim.SCAN_CONVERGE
            }
            ScanStage.FAILED -> a += Anim.FS_ALERT
            ScanStage.NONE -> Unit
        }
        when (s.full) {
            FullStage.OPENING -> a += Anim.FS_OPEN
            FullStage.TO_CORNER -> a += Anim.FS_TO_CORNER
            FullStage.TO_EDGE -> a += Anim.FS_TO_EDGE
            FullStage.ACTIVE -> {
                if (s.mode == BubbleMode.LISTENING) a += Anim.FS_LISTEN
                if (s.mode == BubbleMode.THINKING) a += Anim.FS_THINK
                if (s.mode == BubbleMode.SPEAKING || s.lock > 0.5) a += Anim.FS_FOCUS
                if (s.expression != Expression.NEUTRAL) a += Anim.FS_TONE
                if (s.codeShown) a += Anim.FS_CODE
                if (s.replyShown && !talking) a += Anim.FS_READING
                if (s.error || s.expression == Expression.ALERT) a += Anim.FS_ALERT
            }
            FullStage.NONE -> Unit
        }
        return a
    }
}
