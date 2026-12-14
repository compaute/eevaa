import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/services.dart';

import '../core/bubble_mode.dart';
import '../core/palette.dart';
import '../visual/bubble_painter.dart';
import '../visual/particle_system.dart';
import '../visual/pixel_bubble.dart';
import 'bubble_controller.dart';

/// Calque plein écran (dans l'application) qui porte la bulle :
/// glisser-déposer, aimantation, repli sur le bord, zone de fermeture,
/// promenade avec traînée et fenêtre de réponse.
///
/// Sert de repli quand l'autorisation "Afficher par-dessus d'autres applis"
/// est refusée.
class InAppBubbleLayer extends StatefulWidget {
  const InAppBubbleLayer({
    super.key,
    required this.controller,
    required this.onTap,
    required this.onLongPress,
    required this.onClose,
    this.dialog,
  });

  final BubbleController controller;
  final VoidCallback onTap;
  final VoidCallback onLongPress;

  /// Bulle déposée sur la zone de fermeture.
  final VoidCallback onClose;

  /// Fenêtre de réponse, affichée près de la bulle en état Réponse.
  final Widget? dialog;

  @override
  State<InAppBubbleLayer> createState() => _InAppBubbleLayerState();
}

class _InAppBubbleLayerState extends State<InAppBubbleLayer> with SingleTickerProviderStateMixin {
  final _trail = TrailField();
  final _trailFrame = ValueNotifier<int>(0);
  late final Ticker _ticker;
  Duration _last = Duration.zero;
  double _emitAccumulator = 0;

  BubbleController get _c => widget.controller;

  @override
  void initState() {
    super.initState();
    _ticker = createTicker(_onTick)..start();
  }

  void _onTick(Duration elapsed) {
    final dt = ((elapsed - _last).inMicroseconds / 1e6).clamp(0.0, 0.05);
    _last = elapsed;
    _c.tick(dt);
    if (_c.mode == BubbleMode.wandering) {
      _emitAccumulator += dt;
      while (_emitAccumulator > 0.05) {
        _emitAccumulator -= 0.05;
        _trail.emit(_c.center.dx, _c.center.dy, spread: _c.radius * 0.8);
      }
    }
    if (!_trail.isEmpty || _c.mode == BubbleMode.wandering) {
      _trail.update(dt);
      _trailFrame.value++;
    }
  }

  @override
  void dispose() {
    _ticker.dispose();
    _trailFrame.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(builder: (context, constraints) {
      final size = constraints.biggest;
      if (size != _c.area) {
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (mounted) _c.setArea(size);
        });
      }
      return AnimatedBuilder(
        animation: _c,
        builder: (context, _) => Stack(
          clipBehavior: Clip.none,
          children: [
            Positioned.fill(
              child: IgnorePointer(
                child: CustomPaint(painter: TrailPainter(trail: _trail, repaint: _trailFrame)),
              ),
            ),
            if (_c.isDragging) _closeZone(),
            if (_c.area.isEmpty)
              const SizedBox.shrink()
            else if (_c.mode == BubbleMode.docked)
              _dockedHalo()
            else
              _bubble(),
            if (widget.dialog != null && _c.mode == BubbleMode.speaking && !_c.area.isEmpty) _dialog(size),
          ],
        ),
      );
    });
  }

  Widget _bubble() {
    final canvas = _c.coreDiameter * PixelBubble.canvasFactor;
    return Positioned(
      left: _c.center.dx - canvas / 2,
      top: _c.center.dy - canvas / 2,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: () {
          _c.touch();
          widget.onTap();
        },
        onLongPress: () {
          HapticFeedback.mediumImpact();
          _c.touch();
          widget.onLongPress();
        },
        onPanStart: (_) => _c.dragStart(),
        onPanUpdate: (d) => _c.dragUpdate(d.delta),
        onPanEnd: (_) {
          switch (_c.dragEnd()) {
            case DragOutcome.close:
              HapticFeedback.heavyImpact();
              widget.onClose();
            case DragOutcome.docked:
              HapticFeedback.lightImpact();
            case DragOutcome.snapped:
              break;
          }
        },
        child: Semantics(
          button: true,
          label: 'Bulle assistant, état ${_c.mode.label}',
          child: PixelBubble(visuals: _c.visuals, coreDiameter: _c.coreDiameter),
        ),
      ),
    );
  }

  Widget _dockedHalo() {
    const w = 22.0;
    const h = 84.0;
    final left = _c.dockSide == DockSide.left;
    return Positioned(
      left: left ? 0 : _c.area.width - w,
      top: _c.center.dy - h / 2,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: _c.undock,
        onHorizontalDragEnd: (_) => _c.undock(),
        child: DockHalo(side: _c.dockSide, width: w, height: h, alert: _c.isError),
      ),
    );
  }

  Widget _closeZone() {
    final active = _c.isInCloseZone(_c.center);
    const r = BubbleController.closeZoneRadius;
    final color = active ? Palette.alertRed : Palette.textLight;
    return Positioned(
      left: _c.closeZoneCenter.dx - r,
      top: _c.closeZoneCenter.dy - r,
      child: IgnorePointer(
        child: AnimatedScale(
          scale: active ? 1.2 : 1,
          duration: const Duration(milliseconds: 120),
          child: Container(
            width: r * 2,
            height: r * 2,
            decoration: BoxDecoration(
              shape: BoxShape.circle,
              color: Palette.metalDark.withValues(alpha: 0.85),
              border: Border.all(color: color, width: 2),
            ),
            child: Icon(Icons.close, color: color),
          ),
        ),
      ),
    );
  }

  Widget _dialog(Size size) {
    final r = _c.radius;
    final inUpperHalf = _c.center.dy < size.height / 2;
    const side = 12.0;
    final child = ConstrainedBox(
      constraints: BoxConstraints(
        maxHeight: math.max(0.0, inUpperHalf ? size.height - (_c.center.dy + r + 16) - side : _c.center.dy - r - 16 - side),
      ),
      child: widget.dialog!,
    );
    return inUpperHalf
        ? Positioned(left: side, right: side, top: _c.center.dy + r + 16, child: child)
        : Positioned(left: side, right: side, bottom: size.height - (_c.center.dy - r - 16), child: child);
  }
}
