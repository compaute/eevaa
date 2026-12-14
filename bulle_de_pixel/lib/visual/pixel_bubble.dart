import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';

import '../core/bubble_mode.dart';
import 'bubble_painter.dart';
import 'particle_system.dart';

/// Bulle de pixels animée. Le widget occupe `coreDiameter * canvasFactor`
/// pour laisser la place au halo et aux pixels en orbite.
class PixelBubble extends StatefulWidget {
  const PixelBubble({
    super.key,
    required this.visuals,
    this.coreDiameter = 60,
    this.pixelCount = 28,
  });

  /// Rapport entre la zone dessinée et le diamètre du noyau.
  static const canvasFactor = 1.7;

  final BubbleVisuals visuals;
  final double coreDiameter;
  final int pixelCount;

  @override
  State<PixelBubble> createState() => _PixelBubbleState();
}

class _PixelBubbleState extends State<PixelBubble> with SingleTickerProviderStateMixin {
  late final ParticleField _field = ParticleField(count: widget.pixelCount);
  final _frame = ValueNotifier<int>(0);
  late final Ticker _ticker;
  Duration _last = Duration.zero;

  @override
  void initState() {
    super.initState();
    _ticker = createTicker(_onTick)..start();
  }

  void _onTick(Duration elapsed) {
    final dt = ((elapsed - _last).inMicroseconds / 1e6).clamp(0.0, 0.05);
    _last = elapsed;
    _field.update(dt, widget.visuals);
    _frame.value++;
  }

  @override
  void dispose() {
    _ticker.dispose();
    _frame.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final side = widget.coreDiameter * PixelBubble.canvasFactor;
    return RepaintBoundary(
      child: CustomPaint(
        size: Size.square(side),
        painter: BubblePainter(
          field: _field,
          visuals: widget.visuals,
          coreDiameter: widget.coreDiameter,
          repaint: _frame,
        ),
      ),
    );
  }
}

/// Halo vert néon pulsant affiché quand la bulle est repliée sur un bord.
class DockHalo extends StatefulWidget {
  const DockHalo({super.key, required this.side, this.width = 18, this.height = 72, this.alert = false});

  final DockSide side;
  final double width;
  final double height;
  final bool alert;

  @override
  State<DockHalo> createState() => _DockHaloState();
}

class _DockHaloState extends State<DockHalo> with SingleTickerProviderStateMixin {
  late final AnimationController _pulse =
      AnimationController(vsync: this, duration: const Duration(milliseconds: 1800))..repeat();

  @override
  void dispose() {
    _pulse.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: _pulse,
      builder: (context, _) => CustomPaint(
        size: Size(widget.width, widget.height),
        painter: DockHaloPainter(side: widget.side, progress: _pulse.value, alert: widget.alert),
      ),
    );
  }
}
