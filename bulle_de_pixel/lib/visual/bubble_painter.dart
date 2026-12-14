import 'dart:math' as math;

import 'package:flutter/rendering.dart';

import '../core/bubble_mode.dart';
import '../core/palette.dart';
import 'particle_system.dart';

/// Facteur d'échelle du noyau selon l'état (respiration, écoute…).
double bubbleScale(BubbleVisuals v, double time) => switch (v.mode) {
      BubbleMode.idle || BubbleMode.docked => 1 + 0.045 * math.sin(time * 1.3),
      BubbleMode.wandering => 1 + 0.03 * math.sin(time * 1.6),
      BubbleMode.listening => 1.12 + 0.14 * v.audioLevel,
      BubbleMode.thinking => 1 + 0.02 * math.sin(time * 9),
      BubbleMode.speaking => 1.03 + 0.03 * math.sin(time * 4),
    };

/// Couleur d'énergie dominante de l'état.
Color energyColor(BubbleVisuals v) => switch (v.mode) {
      BubbleMode.thinking => Palette.heat(v.heat),
      BubbleMode.listening => Color.lerp(Palette.neonGreen, Palette.orange, v.audioLevel * 0.6)!,
      _ => v.heat >= 0.99 ? Palette.alertRed : Palette.neonGreen,
    };

/// Dessine la bulle : halo, noyau violet métallique, cœur de pixels et pixels en orbite.
class BubblePainter extends CustomPainter {
  BubblePainter({
    required this.field,
    required this.visuals,
    required this.coreDiameter,
    super.repaint,
  });

  final ParticleField field;
  final BubbleVisuals visuals;
  final double coreDiameter;

  @override
  void paint(Canvas canvas, Size size) {
    final t = field.time;
    final c = size.center(Offset.zero);
    final coreR = coreDiameter / 2 * bubbleScale(visuals, t);
    final energy = energyColor(visuals);
    final unit = coreDiameter / 60;

    // Halo diffus.
    final glowAlpha = switch (visuals.mode) {
      BubbleMode.thinking => 0.45 + 0.2 * math.sin(t * 8),
      BubbleMode.listening => 0.3 + 0.4 * visuals.audioLevel,
      _ => 0.22 + 0.08 * math.sin(t * 1.3),
    };
    canvas.drawCircle(
      c,
      coreR * 1.7,
      Paint()
        ..shader = RadialGradient(colors: [
          energy.withValues(alpha: glowAlpha),
          energy.withValues(alpha: 0),
        ]).createShader(Rect.fromCircle(center: c, radius: coreR * 1.7)),
    );

    // Noyau violet / métal sombre.
    final coreRect = Rect.fromCircle(center: c, radius: coreR);
    canvas.drawCircle(
      c,
      coreR,
      Paint()
        ..shader = const RadialGradient(
          center: Alignment(-0.3, -0.35),
          colors: [Palette.violetDeep, Palette.violetDark, Palette.metalDark],
          stops: [0, 0.6, 1],
        ).createShader(coreRect),
    );

    // Trame de pixels à l'intérieur du noyau (rendu "pixel art").
    _drawPixelGrid(canvas, c, coreR, unit, energy, t);

    // Liseré métallique + filet d'énergie.
    canvas.drawCircle(
      c,
      coreR,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 2 * unit
        ..color = Palette.metalDark,
    );
    canvas.drawCircle(
      c,
      coreR - 1.5 * unit,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1 * unit
        ..color = energy.withValues(alpha: 0.55),
    );

    // Pixels en orbite.
    final pixelPaint = Paint()..isAntiAlias = false;
    for (final p in field.pixels) {
      final r = p.radius * coreR;
      final pos = c + Offset(math.cos(p.angle) * r, math.sin(p.angle) * r);
      final depth = 0.55 + 0.45 * math.sin(p.angle + p.phase);
      final s = (2.2 + p.size * 2.2) * unit;
      pixelPaint.color = _toneColor(p.tone).withValues(alpha: depth.clamp(0.25, 1.0));
      canvas.drawRect(Rect.fromCenter(center: _snap(pos, unit), width: s, height: s), pixelPaint);
    }
  }

  void _drawPixelGrid(Canvas canvas, Offset c, double coreR, double unit, Color energy, double t) {
    final cell = 6 * unit;
    final paint = Paint()..isAntiAlias = false;
    final n = (coreR / cell).floor();
    for (var i = -n; i <= n; i++) {
      for (var j = -n; j <= n; j++) {
        final o = Offset(i * cell, j * cell);
        final d = o.distance / coreR;
        if (d > 0.78) continue;
        // Cœur lumineux qui pulse au centre, trame violette ailleurs.
        final pulse = 0.5 + 0.5 * math.sin(t * 2.4 - d * 6);
        final isCore = d < 0.3;
        paint.color = isCore
            ? energy.withValues(alpha: 0.35 + 0.5 * pulse)
            : Palette.violetDeep.withValues(alpha: 0.25 + 0.25 * pulse * (1 - d));
        final s = cell * (isCore ? 0.8 : 0.55);
        canvas.drawRect(Rect.fromCenter(center: c + o, width: s, height: s), paint);
      }
    }
  }

  Color _toneColor(int tone) {
    switch (visuals.mode) {
      case BubbleMode.thinking:
        final shift = tone == 2 ? 0.25 : 0.0;
        return Palette.heat((visuals.heat + shift).clamp(0.0, 1.0));
      case BubbleMode.listening:
        return tone == 2 || (tone == 1 && visuals.audioLevel > 0.5) ? Palette.orange : Palette.neonGreen;
      default:
        if (visuals.heat >= 0.99) return Palette.alertRed;
        return tone == 1 ? Palette.limeGreen : (tone == 2 ? Palette.orange.withValues(alpha: 0.8) : Palette.neonGreen);
    }
  }

  /// Aligne sur une grille pour garder l'aspect pixel.
  Offset _snap(Offset p, double unit) {
    final g = math.max(1.0, unit);
    return Offset((p.dx / g).roundToDouble() * g, (p.dy / g).roundToDouble() * g);
  }

  @override
  bool shouldRepaint(BubblePainter old) =>
      old.visuals != visuals || old.coreDiameter != coreDiameter || old.field != field;
}

/// Fin halo vert néon pulsant sur le bord de l'écran (état Docked / Peek).
class DockHaloPainter extends CustomPainter {
  DockHaloPainter({required this.side, required this.progress, this.alert = false, super.repaint});

  final DockSide side;

  /// 0..1, phase de l'animation de pulsation.
  final double progress;
  final bool alert;

  @override
  void paint(Canvas canvas, Size size) {
    final pulse = 0.5 + 0.5 * math.sin(progress * math.pi * 2);
    final color = alert ? Palette.alertRed : Palette.neonGreen;
    const stripW = 4.0;
    final x = side == DockSide.left ? 0.0 : size.width - stripW;
    final strip = RRect.fromRectAndRadius(
      Rect.fromLTWH(x, size.height * 0.1, stripW, size.height * 0.8),
      const Radius.circular(3),
    );
    final glowRect = Rect.fromLTWH(0, 0, size.width, size.height);
    canvas.drawRect(
      glowRect,
      Paint()
        ..shader = LinearGradient(
          begin: side == DockSide.left ? Alignment.centerLeft : Alignment.centerRight,
          end: side == DockSide.left ? Alignment.centerRight : Alignment.centerLeft,
          colors: [color.withValues(alpha: 0.25 + 0.3 * pulse), color.withValues(alpha: 0)],
        ).createShader(glowRect),
    );
    canvas.drawRRect(strip, Paint()..color = color.withValues(alpha: 0.6 + 0.4 * pulse));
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
