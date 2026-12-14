import 'dart:math' as math;

import '../core/bubble_mode.dart';

/// Pixel en orbite autour du noyau de la bulle.
class OrbitPixel {
  OrbitPixel({
    required this.angle,
    required this.radius,
    required this.speed,
    required this.size,
    required this.phase,
    required this.tone,
  });

  double angle;

  /// Rayon relatif au noyau (1.0 = bord du noyau).
  double radius;

  /// Vitesse angulaire de base (rad/s), signe = sens de rotation.
  final double speed;

  /// Taille relative (multipliée par l'échelle du peintre).
  final double size;

  final double phase;

  /// 0 = vert néon, 1 = vert lime, 2 = orange (accent).
  final int tone;
}

/// Champ de pixels qui gravitent ; simulation pure (sans Flutter), testable.
class ParticleField {
  ParticleField({int count = 28, math.Random? random}) : _rng = random ?? math.Random() {
    for (var i = 0; i < count; i++) {
      pixels.add(OrbitPixel(
        angle: _rng.nextDouble() * math.pi * 2,
        radius: 0.95 + _rng.nextDouble() * 0.3,
        speed: (0.4 + _rng.nextDouble() * 0.6) * (_rng.nextBool() ? 1 : -1),
        size: 0.7 + _rng.nextDouble() * 0.6,
        phase: _rng.nextDouble() * math.pi * 2,
        tone: i % 5 == 0 ? 2 : (i % 3 == 0 ? 1 : 0),
      ));
    }
  }

  final math.Random _rng;
  final List<OrbitPixel> pixels = [];
  double time = 0;

  /// Multiplicateur de vitesse angulaire pour un état donné.
  static double speedFactor(BubbleVisuals v) => switch (v.mode) {
        BubbleMode.idle => 0.5,
        BubbleMode.wandering => 0.7,
        BubbleMode.docked => 0.3,
        BubbleMode.listening => 1.0 + 2.5 * v.audioLevel,
        BubbleMode.thinking => 1.6 + 5.0 * v.heat,
        BubbleMode.speaking => 0.8,
      };

  /// Rayon cible relatif (avant oscillation) pour un état donné.
  static double targetRadius(BubbleVisuals v) => switch (v.mode) {
        BubbleMode.idle || BubbleMode.wandering || BubbleMode.docked => 1.12,
        BubbleMode.listening => 1.15 + 0.35 * v.audioLevel,
        BubbleMode.thinking => 0.85 + 0.2 * math.sin(v.heat * math.pi),
        BubbleMode.speaking => 1.1,
      };

  void update(double dt, BubbleVisuals v) {
    time += dt;
    final factor = speedFactor(v);
    final target = targetRadius(v);
    final wobble = v.mode == BubbleMode.listening ? 0.08 + 0.25 * v.audioLevel : 0.05;
    final ease = 1 - math.exp(-dt * 6);
    for (final p in pixels) {
      p.angle = (p.angle + p.speed * factor * dt) % (math.pi * 2);
      final goal = target + wobble * math.sin(time * 2.2 + p.phase);
      p.radius += (goal - p.radius) * ease;
    }
  }
}

/// Pixel de traînée laissé par la bulle en promenade.
class TrailPixel {
  TrailPixel(this.x, this.y, this.size);

  final double x;
  final double y;
  final double size;
  double life = 1;
}

/// Traînée de pixels verts qui s'estompe (coordonnées du calque parent).
class TrailField {
  TrailField({this.maxPixels = 70, this.lifetime = 1.1, math.Random? random})
      : _rng = random ?? math.Random();

  final int maxPixels;

  /// Durée de vie d'un pixel en secondes.
  final double lifetime;
  final math.Random _rng;
  final List<TrailPixel> pixels = [];

  /// Émet un pixel près du point (x, y), légèrement dispersé.
  void emit(double x, double y, {double spread = 10}) {
    pixels.add(TrailPixel(
      x + (_rng.nextDouble() - 0.5) * spread,
      y + (_rng.nextDouble() - 0.5) * spread,
      2 + _rng.nextDouble() * 2.5,
    ));
    if (pixels.length > maxPixels) pixels.removeRange(0, pixels.length - maxPixels);
  }

  void update(double dt) {
    for (final p in pixels) {
      p.life -= dt / lifetime;
    }
    pixels.removeWhere((p) => p.life <= 0);
  }

  bool get isEmpty => pixels.isEmpty;
}
