import 'dart:math' as math;

import 'package:flutter/foundation.dart';
import 'package:flutter/painting.dart';

import '../core/bubble_mode.dart';

/// Résultat d'un glisser-déposer.
enum DragOutcome { snapped, docked, close }

/// Machine d'état + position de la bulle (mode intégré à l'application).
///
/// Logique pure, sans widget : pilotée par `tick(dt)` et testable sans écran.
class BubbleController extends ChangeNotifier {
  BubbleController({
    this.coreDiameter = 60,
    math.Random? random,
    DateTime Function()? clock,
  })  : _rng = random ?? math.Random(),
        _clock = clock ?? DateTime.now {
    _lastInteraction = _clock();
  }

  final double coreDiameter;
  final math.Random _rng;
  final DateTime Function() _clock;

  static const edgeMargin = 8.0;

  /// Vitesse de promenade (pixels logiques / seconde).
  static const wanderSpeed = 38.0;

  Size _area = Size.zero;
  Offset _center = Offset.zero;
  BubbleMode _mode = BubbleMode.idle;
  DockSide _side = DockSide.right;
  double _audioLevel = 0;
  double _heat = 0;
  bool _heavy = false;
  bool _error = false;
  bool _dragging = false;
  bool _wanderingEnabled = true;
  Duration _wanderDelay = const Duration(minutes: 2);
  late DateTime _lastInteraction;
  Offset? _wanderTarget;
  Offset _prevCenter = Offset.zero;
  Offset _velocity = Offset.zero;

  Size get area => _area;
  Offset get center => _center;
  BubbleMode get mode => _mode;
  DockSide get dockSide => _side;
  bool get isDragging => _dragging;
  bool get isError => _error;
  bool get wanderingEnabled => _wanderingEnabled;
  double get radius => coreDiameter / 2;

  BubbleVisuals get visuals => BubbleVisuals(
        mode: _mode,
        audioLevel: _audioLevel,
        heat: _error ? 1 : _heat,
        dockSide: _side,
        motionX: _velocity.dx,
        motionY: _velocity.dy,
      );

  /// Les sauts de position (aimantation, repli) ne doivent pas étirer le tas.
  void _resetMotion() {
    _prevCenter = _center;
    _velocity = Offset.zero;
  }

  /// Centre de la zone de fermeture (affichée pendant le glisser).
  Offset get closeZoneCenter => Offset(_area.width / 2, _area.height - 56);
  static const closeZoneRadius = 36.0;

  bool isInCloseZone(Offset p) => (p - closeZoneCenter).distance < closeZoneRadius + radius * 0.6;

  // ---------------------------------------------------------------- Réglages

  void configure({bool? wanderingEnabled, Duration? wanderDelay}) {
    if (wanderingEnabled != null) _wanderingEnabled = wanderingEnabled;
    if (wanderDelay != null) _wanderDelay = wanderDelay;
    if (!_wanderingEnabled && _mode == BubbleMode.wandering) _mode = BubbleMode.idle;
    notifyListeners();
  }

  /// Dimensions de la zone disponible ; place la bulle au premier appel.
  void setArea(Size size) {
    if (size == _area || size.isEmpty) return;
    final first = _area.isEmpty;
    _area = size;
    if (first) {
      _center = Offset(_edgeX(DockSide.right), size.height * 0.42);
    } else {
      _center = _mode == BubbleMode.docked ? _dockedCenter(_side, _center.dy) : _clampInside(_center);
    }
    _resetMotion();
    notifyListeners();
  }

  // ---------------------------------------------------------- Interactions

  /// Toute interaction remet le minuteur d'inactivité à zéro et stoppe la promenade.
  void touch() {
    _lastInteraction = _clock();
    if (_mode == BubbleMode.wandering) {
      _mode = BubbleMode.idle;
      _wanderTarget = null;
      notifyListeners();
    }
  }

  void dragStart() {
    _dragging = true;
    if (_mode == BubbleMode.docked) {
      _mode = BubbleMode.idle;
      _center = _clampInside(_center);
    }
    touch();
    notifyListeners();
  }

  void dragUpdate(Offset delta) {
    // On autorise à dépasser le bord d'un rayon pour pouvoir "pousser" la bulle.
    final c = _center + delta;
    _center = Offset(
      c.dx.clamp(-radius * 0.2, _area.width + radius * 0.2),
      c.dy.clamp(radius, math.max(radius, _area.height - radius)),
    );
    notifyListeners();
  }

  DragOutcome dragEnd() {
    _dragging = false;
    _lastInteraction = _clock();
    if (isInCloseZone(_center)) {
      notifyListeners();
      return DragOutcome.close;
    }
    final pushLimit = radius * 0.55;
    if (_center.dx < pushLimit) {
      dock(DockSide.left);
      return DragOutcome.docked;
    }
    if (_center.dx > _area.width - pushLimit) {
      dock(DockSide.right);
      return DragOutcome.docked;
    }
    final side = _center.dx < _area.width / 2 ? DockSide.left : DockSide.right;
    _center = _clampInside(Offset(_edgeX(side), _center.dy));
    _resetMotion();
    notifyListeners();
    return DragOutcome.snapped;
  }

  void dock(DockSide side) {
    _side = side;
    _mode = BubbleMode.docked;
    _wanderTarget = null;
    _center = _dockedCenter(side, _center.dy);
    _resetMotion();
    notifyListeners();
  }

  void undock() {
    if (_mode != BubbleMode.docked) return;
    _mode = BubbleMode.idle;
    _center = _clampInside(Offset(_edgeX(_side), _center.dy));
    _lastInteraction = _clock();
    _resetMotion();
    notifyListeners();
  }

  // --------------------------------------------------- États de l'assistant

  void startListening() => _enterActive(BubbleMode.listening);

  /// Niveau sonore normalisé 0..1, lissé pour éviter le scintillement.
  void setAudioLevel(double level) {
    _audioLevel += (level.clamp(0.0, 1.0) - _audioLevel) * 0.5;
    notifyListeners();
  }

  void startThinking({bool heavy = false}) {
    _enterActive(BubbleMode.thinking);
    _heat = 0;
    _heavy = heavy;
  }

  /// Passe la réflexion en "tâche lourde" (délégation à Claude) : vire au rouge.
  void markHeavy() {
    _heavy = true;
    notifyListeners();
  }

  void startSpeaking() => _enterActive(BubbleMode.speaking);

  /// Erreur : la bulle affiche la réponse en rouge/magenta.
  void showError() {
    _enterActive(BubbleMode.speaking);
    _error = true;
    notifyListeners();
  }

  /// Fin d'échange : retour au repos.
  void finishInteraction() {
    _mode = BubbleMode.idle;
    _error = false;
    _heat = 0;
    _heavy = false;
    _audioLevel = 0;
    _lastInteraction = _clock();
    notifyListeners();
  }

  void _enterActive(BubbleMode m) {
    if (_mode == BubbleMode.docked) {
      _center = _clampInside(Offset(_edgeX(_side), _center.dy));
      _resetMotion();
    }
    _mode = m;
    _error = false;
    _audioLevel = 0;
    _wanderTarget = null;
    _lastInteraction = _clock();
    notifyListeners();
  }

  // ------------------------------------------------------------- Animation

  void tick(double dt) {
    if (_area.isEmpty || dt <= 0) return;
    var changed = false;

    if (_mode == BubbleMode.thinking) {
      final target = _heavy ? 1.0 : 0.45;
      _heat += (target - _heat) * math.min(1.0, dt * 0.7);
      changed = true;
    }

    if (_mode == BubbleMode.idle &&
        _wanderingEnabled &&
        !_dragging &&
        _clock().difference(_lastInteraction) >= _wanderDelay) {
      _mode = BubbleMode.wandering;
      _wanderTarget = _pickWanderTarget();
      changed = true;
    }

    if (_mode == BubbleMode.wandering) {
      final target = _wanderTarget ??= _pickWanderTarget();
      final toTarget = target - _center;
      final step = wanderSpeed * dt;
      if (toTarget.distance <= step) {
        _center = target;
        _wanderTarget = _pickWanderTarget();
      } else {
        _center += toTarget / toTarget.distance * step;
      }
      changed = true;
    }

    // Vitesse lissée (promenade et glisser-déposer) pour étirer le tas.
    final measured = (_center - _prevCenter) / dt;
    _prevCenter = _center;
    final next = Offset.lerp(_velocity, measured, 1 - math.exp(-dt * 10))!;
    if ((next - _velocity).distance > 0.5 || next.distance > 0.5) changed = true;
    _velocity = next.distance < 0.5 ? Offset.zero : next;

    if (changed) notifyListeners();
  }

  Offset _pickWanderTarget() {
    final minY = radius + edgeMargin + 24;
    final maxY = math.max(minY, _area.height - radius - 120);
    final y = minY + _rng.nextDouble() * (maxY - minY);
    if (_rng.nextDouble() < 0.7) {
      // Longe le bord courant.
      final side = _center.dx < _area.width / 2 ? DockSide.left : DockSide.right;
      return Offset(_edgeX(side), y);
    }
    final minX = radius + edgeMargin;
    final maxX = math.max(minX, _area.width - radius - edgeMargin);
    return Offset(minX + _rng.nextDouble() * (maxX - minX), y);
  }

  double _edgeX(DockSide side) =>
      side == DockSide.left ? radius + edgeMargin : _area.width - radius - edgeMargin;

  Offset _dockedCenter(DockSide side, double y) =>
      Offset(side == DockSide.left ? 0 : _area.width, y.clamp(radius, math.max(radius, _area.height - radius)));

  Offset _clampInside(Offset p) => Offset(
        p.dx.clamp(radius + edgeMargin, math.max(radius + edgeMargin, _area.width - radius - edgeMargin)),
        p.dy.clamp(radius + edgeMargin, math.max(radius + edgeMargin, _area.height - radius - edgeMargin)),
      );
}
