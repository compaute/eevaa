import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter_overlay_window/flutter_overlay_window.dart';

import '../assistant/assistant_session.dart';
import '../audio/voice_service.dart';
import '../core/bubble_mode.dart';
import '../core/settings_repository.dart';
import '../interaction/bubble_controller.dart';
import '../interaction/options_panel.dart';
import '../ui/dialog_panel.dart';
import '../ui/settings_form.dart';
import '../ui/text_input_panel.dart';
import '../ui/theme.dart';
import '../visual/pixel_bubble.dart';
import 'overlay_bridge.dart';
import 'overlay_window_ops.dart';

/// Application affichée dans la fenêtre flottante (moteur Flutter séparé,
/// lancé par le service au premier plan via le point d'entrée `overlayMain`).
class OverlayApp extends StatelessWidget {
  const OverlayApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      theme: buildTheme(),
      color: Colors.transparent,
      home: const OverlayScreen(),
    );
  }
}

enum _Panel { none, reply, menu, text, settings }

class OverlayScreen extends StatefulWidget {
  const OverlayScreen({super.key});

  @override
  State<OverlayScreen> createState() => _OverlayScreenState();
}

class _OverlayScreenState extends State<OverlayScreen> with SingleTickerProviderStateMixin {
  final _repo = SettingsRepository();
  final _ops = OverlayWindowOps();
  final _bubble = BubbleController();
  late final _session = AssistantSession(bubble: _bubble, repository: _repo, voice: VoiceService());

  late final Ticker _ticker;
  Duration _last = Duration.zero;
  Timer? _wanderTimer;
  Timer? _unhideTimer;
  bool _stepping = false;

  /// L'animation de lancement n'est jouée qu'une fois par démarrage de la bulle.
  bool _introPlayed = false;
  final _rng = math.Random();

  /// Promenade libre : position et cible de la fenêtre (dp), vitesse pour l'étirement.
  Offset? _wanderPos;
  Offset? _wanderTarget;
  Offset _motion = Offset.zero;
  static const _wanderSpeed = 40.0;
  static const _wanderTick = 0.05;

  _Panel _panel = _Panel.none;
  bool _expanded = false;
  bool _docked = false;
  DockSide _side = DockSide.right;

  /// Évite les redimensionnements concurrents de la fenêtre.
  Future<void> _windowOp = Future.value();

  @override
  void initState() {
    super.initState();
    _bubble.setArea(const Size(OverlaySizes.compact * 1.0, OverlaySizes.compact * 1.0));
    _session.reloadSettings();
    _session.addListener(_onSession);
    _ticker = createTicker(_onTick)..start();
    _wanderTimer = Timer.periodic(const Duration(milliseconds: 50), (_) => _wanderStep());
    // Taille en dp et position de départ (bord droit, 40 % de la hauteur) :
    // le plugin ne respecte ni l'unité ni la position passées à showOverlay.
    _serialize(_ops.place);
  }

  @override
  void dispose() {
    _ticker.dispose();
    _wanderTimer?.cancel();
    _unhideTimer?.cancel();
    _session.removeListener(_onSession);
    _session.dispose();
    _bubble.dispose();
    super.dispose();
  }

  void _onTick(Duration elapsed) {
    final dt = ((elapsed - _last).inMicroseconds / 1e6).clamp(0.0, 0.05);
    _last = elapsed;
    _bubble.tick(dt);
  }

  /// Promenade : la fenêtre longe le bord de l'écran.
  Future<void> _wanderStep() async {
    if (_bubble.mode != BubbleMode.wandering || _expanded || _docked) {
      _stopWander();
      return;
    }
    if (_stepping) return;
    _stepping = true;
    try {
      final screen = await _ops.screenSize();
      if (_wanderPos == null) {
        final p = await _ops.position();
        _wanderPos = Offset(p.x, p.y);
      }
      final pos = _wanderPos!;
      final target = _wanderTarget ??= _pickTarget(screen);
      final delta = target - pos;
      final step = _wanderSpeed * _wanderTick;
      if (delta.distance <= step) {
        _wanderPos = target;
        _wanderTarget = _pickTarget(screen);
      } else {
        _wanderPos = pos + delta / delta.distance * step;
        _motion = delta / delta.distance * _wanderSpeed;
      }
      await _ops.moveTo(_wanderPos!);
    } catch (_) {
      // Fenêtre en cours de fermeture : on ignore ce pas.
    } finally {
      _stepping = false;
    }
  }

  /// Point au hasard sur tout l'écran (hors barre d'état et zone du bas).
  Offset _pickTarget(Size screen) {
    const size = OverlaySizes.compact;
    final maxX = math.max(0.0, screen.width - size);
    final maxY = math.max(60.0, screen.height - size - 120);
    return Offset(_rng.nextDouble() * maxX, 60 + _rng.nextDouble() * (maxY - 60));
  }

  void _stopWander() {
    _wanderPos = null;
    _wanderTarget = null;
    _motion = Offset.zero;
  }

  /// États de la bulle, avec l'étirement dû au déplacement de la fenêtre.
  BubbleVisuals get _visuals {
    final v = _bubble.visuals;
    return BubbleVisuals(
      mode: v.mode,
      audioLevel: v.audioLevel,
      heat: v.heat,
      dockSide: v.dockSide,
      motionX: _motion.dx,
      motionY: _motion.dy,
    );
  }

  void _onSession() {
    final hasReply = _session.reply != null;
    if (hasReply && _panel != _Panel.reply) {
      _openPanel(_Panel.reply);
    } else if (!hasReply && _panel == _Panel.reply) {
      _closePanel();
    }
  }

  Future<void> _serialize(Future<void> Function() op) {
    _windowOp = _windowOp.then((_) => op()).catchError((Object _) {});
    return _windowOp;
  }

  Future<void> _openPanel(_Panel p) => _serialize(() async {
        if (_docked) await _undockNow();
        if (!_expanded) {
          await _ops.expand();
          _expanded = true;
        }
        if (mounted) setState(() => _panel = p);
      });

  Future<void> _closePanel() => _serialize(() async {
        if (mounted) setState(() => _panel = _Panel.none);
        if (_expanded) {
          await _ops.compact();
          _expanded = false;
        }
        if (mounted) setState(() {});
      });

  Future<void> _dock() async {
    await _closePanel();
    await _serialize(() async {
      _side = await _ops.dock();
      _docked = true;
      _bubble.dock(_side);
      if (mounted) setState(() {});
    });
  }

  Future<void> _undock() => _serialize(_undockNow);

  Future<void> _undockNow() async {
    if (!_docked) return;
    await _ops.undock(_side);
    _docked = false;
    _bubble.undock();
    if (mounted) setState(() {});
  }

  void _onTap() {
    _bubble.touch();
    if (_session.reply != null) {
      _session.dismiss();
      return;
    }
    _session.toggleVoice();
  }

  Future<void> _hideForAWhile() async {
    await _session.dismiss();
    await _closePanel();
    await _ops.hide();
    _unhideTimer?.cancel();
    _unhideTimer = Timer(const Duration(minutes: 5), () {
      FlutterOverlayWindow.setOverlayVisible(visible: true);
    });
  }

  @override
  Widget build(BuildContext context) {
    return Material(
      type: MaterialType.transparency,
      child: _docked ? _dockedView() : (_expanded ? _expandedView() : _compactView()),
    );
  }

  Widget _compactView() => Listener(
        // Un doigt posé (tap ou glisser natif) arrête la promenade.
        onPointerDown: (_) {
          _bubble.touch();
          _stopWander();
        },
        child: Center(
          child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTap: _onTap,
          onLongPress: () {
            _bubble.touch();
            _openPanel(_Panel.menu);
          },
          child: AnimatedBuilder(
            animation: _bubble,
            builder: (context, _) {
              final intro = !_introPlayed;
              _introPlayed = true;
              return PixelBubble(visuals: _visuals, playIntro: intro);
            },
          ),
        ),
        ),
      );

  Widget _dockedView() => GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: _undock,
        onHorizontalDragEnd: (_) => _undock(),
        child: AnimatedBuilder(
          animation: _bubble,
          builder: (context, _) => DockHalo(
            side: _side,
            width: OverlaySizes.dockWidth.toDouble(),
            height: OverlaySizes.dockHeight.toDouble(),
            alert: _bubble.isError,
          ),
        ),
      );

  Widget _expandedView() {
    return Padding(
      padding: const EdgeInsets.all(8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Align(
            alignment: _side == DockSide.left ? Alignment.centerLeft : Alignment.centerRight,
            child: GestureDetector(
              onTap: _onTap,
              onLongPress: () => _openPanel(_Panel.menu),
              child: AnimatedBuilder(
                animation: _bubble,
                builder: (context, _) => PixelBubble(visuals: _bubble.visuals, coreDiameter: 40, playIntro: false),
              ),
            ),
          ),
          Expanded(
            child: Align(
              alignment: Alignment.topCenter,
              child: ListenableBuilder(listenable: _session, builder: (context, _) => _panelContent()),
            ),
          ),
        ],
      ),
    );
  }

  Widget _panelContent() {
    switch (_panel) {
      case _Panel.reply:
        final reply = _session.reply;
        if (reply == null) return const SizedBox.shrink();
        return DialogPanel(
          reply: reply,
          canSendToClaude: _session.keys.hasClaude,
          onSendToClaude: _session.sendLastToClaude,
          onReadAloud: _session.readAloud,
          onClose: _session.dismiss,
        );
      case _Panel.menu:
        return SingleChildScrollView(
          child: OptionsPanel(
            wanderingEnabled: _session.settings.wanderingEnabled,
            hideLabel: 'Masquer 5 minutes',
            quitLabel: 'Quitter la bulle',
            actions: OptionsActions(
              onSettings: () => _openPanel(_Panel.settings),
              onToggleWandering: (v) async {
                await _session.setWandering(v);
                await _closePanel();
              },
              onTextInput: () => _openPanel(_Panel.text),
              onDock: _dock,
              onHide: _hideForAWhile,
              onQuit: _ops.close,
            ),
          ),
        );
      case _Panel.text:
        return TextInputPanel(
          claudeAvailable: _session.keys.hasClaude,
          onCancel: _closePanel,
          onSend: (text, toClaude) async {
            await _closePanel();
            await _session.ask(text, forceClaude: toClaude);
          },
        );
      case _Panel.settings:
        return Material(
          color: Theme.of(context).scaffoldBackgroundColor,
          borderRadius: BorderRadius.circular(14),
          clipBehavior: Clip.antiAlias,
          child: SettingsForm(
            repository: _repo,
            onCancel: _closePanel,
            onSaved: (_) async {
              await _session.reloadSettings();
              await _closePanel();
            },
          ),
        );
      case _Panel.none:
        return const SizedBox.shrink();
    }
  }
}
