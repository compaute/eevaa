import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/rendering.dart';

import '../core/bubble_mode.dart';
import '../core/palette.dart';
import 'fluid_swarm.dart';
import 'particle_system.dart';

/// Dessine le tas de pixels liquide : masse violette, enveloppe vert néon,
/// halo translucide et pixels libres.
class SwarmPainter extends CustomPainter {
  SwarmPainter({required this.swarm, required this.visuals, super.repaint});

  final FluidSwarm swarm;
  final BubbleVisuals visuals;

  /// Teinte du halo : couleur dominante de l'enveloppe.
  Color get haloColor {
    if (swarm.heat > 0.75) return Palette.alertRed;
    if (swarm.heat > 0.35 || swarm.orangeMix > 0.6) return Palette.orange;
    return Palette.neonGreen;
  }

  // Couleurs pures de la palette : les mélanges se font pixel par pixel.
  Color _tone(PixelTone t) => switch (t) {
        PixelTone.coreDark => Palette.metalDark,
        PixelTone.core => Palette.violetDark,
        PixelTone.coreLight => Palette.violetDeep,
        PixelTone.energy => Palette.neonGreen,
        PixelTone.accent => Palette.limeGreen,
        PixelTone.halo => haloColor.withValues(alpha: 0.22),
        PixelTone.violet => Palette.violetDeep,
        PixelTone.orange => Palette.orange,
        PixelTone.alert => Palette.alertRed,
      };

  @override
  void paint(Canvas canvas, Size size) {
    final c = size.center(Offset.zero);
    canvas.save();
    canvas.translate(c.dx, c.dy);

    final frame = swarm.rasterize(size.shortestSide / 2);
    final paint = Paint()
      ..isAntiAlias = false
      ..strokeCap = StrokeCap.square
      // Pixels jointifs : la masse reste fluide, sans quadrillage.
      ..strokeWidth = swarm.cell + 0.4;
    for (final tone in PixelTone.values) {
      if (frame.count(tone) == 0) continue;
      paint.color = _tone(tone);
      canvas.drawRawPoints(ui.PointMode.points, frame.pointsOf(tone), paint);
    }

    // Pixels libres : détachés, ondes vocales, gerbe de lancement, vortex.
    final free = Paint()..isAntiAlias = false;
    final cell = swarm.cell;
    for (final p in swarm.pixels) {
      free.color = _tone(p.tone).withValues(alpha: p.alpha);
      final s = cell * 0.92 * p.size;
      canvas.drawRect(
        Rect.fromCenter(
          center: Offset((p.x / cell).roundToDouble() * cell, (p.y / cell).roundToDouble() * cell),
          width: s,
          height: s,
        ),
        free,
      );
    }
    canvas.restore();
  }

  @override
  bool shouldRepaint(SwarmPainter old) => old.swarm != swarm || old.visuals != visuals;
}

/// Tas aplati contre le bord : fine ondulation de pixels vert néon qui pulse.
class DockHaloPainter extends CustomPainter {
  DockHaloPainter({required this.side, required this.progress, this.alert = false, super.repaint});

  final DockSide side;

  /// 0..1, phase de l'animation.
  final double progress;
  final bool alert;

  @override
  void paint(Canvas canvas, Size size) {
    const cell = 3.0;
    final t = progress * math.pi * 2;
    final pulse = 0.55 + 0.45 * math.sin(t);
    final color = alert ? Palette.alertRed : Palette.neonGreen;
    final paint = Paint()..isAntiAlias = false;
    final rows = (size.height / cell).floor();
    for (var r = 0; r < rows; r++) {
      final y = r * cell;
      // Profil de goutte aplatie : plus épaisse au milieu, effilée aux extrémités.
      final u = (r / math.max(1, rows - 1)) * 2 - 1;
      final thickness = math.sqrt(math.max(0.0, 1 - u * u));
      final wave = math.sin(r * 0.55 - t * 2) * 1.2 + math.sin(r * 0.21 + t) * 0.8;
      final depth = (thickness * (2.2 + wave * 0.6)).clamp(0.0, 4.0);
      final cols = depth.round();
      for (var k = 0; k <= cols; k++) {
        final x = side == DockSide.left ? k * cell : size.width - (k + 1) * cell;
        final inner = k == 0;
        paint.color = (inner ? Palette.violetDark : color)
            .withValues(alpha: inner ? 0.9 : (pulse * (1 - k / (cols + 1.5))).clamp(0.15, 1.0));
        canvas.drawRect(Rect.fromLTWH(x, y, cell * 0.92, cell * 0.92), paint);
      }
      // Pixels de halo épars.
      if ((r * 7 + (progress * 20).floor()) % 9 == 0) {
        final x = side == DockSide.left ? (cols + 2) * cell : size.width - (cols + 3) * cell;
        paint.color = color.withValues(alpha: 0.25 * pulse);
        canvas.drawRect(Rect.fromLTWH(x, y, cell * 0.92, cell * 0.92), paint);
      }
    }
  }

  @override
  bool shouldRepaint(DockHaloPainter old) =>
      old.progress != progress || old.side != side || old.alert != alert;
}

/// Traînée de pixels de la promenade.
class TrailPainter extends CustomPainter {
  TrailPainter({required this.trail, super.repaint});

  final TrailField trail;

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()..isAntiAlias = false;
    for (final p in trail.pixels) {
      paint.color = Palette.neonGreen.withValues(alpha: (p.life * 0.8).clamp(0.0, 1.0));
      canvas.drawRect(Rect.fromCenter(center: Offset(p.x, p.y), width: p.size, height: p.size), paint);
    }
  }

  @override
  bool shouldRepaint(TrailPainter old) => true;
}
