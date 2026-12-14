import 'dart:math' as math;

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
