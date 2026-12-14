import 'dart:math' as math;

import 'package:bulle_de_pixel/core/bubble_mode.dart';
import 'package:bulle_de_pixel/core/palette.dart';
import 'package:bulle_de_pixel/visual/fluid_swarm.dart';
import 'package:bulle_de_pixel/visual/particle_system.dart';
import 'package:flutter_test/flutter_test.dart';

const idle = BubbleVisuals(mode: BubbleMode.idle);
const dt = 1 / 60;

void run(FluidSwarm s, BubbleVisuals v, double seconds) {
  for (var t = 0.0; t < seconds; t += dt) {
    s.update(dt, v);
  }
}

const insideTones = [PixelTone.coreDark, PixelTone.core, PixelTone.coreLight, PixelTone.energy, PixelTone.accent];

int filled(SwarmFrame f) => insideTones.fold(0, (n, t) => n + f.count(t));

/// Centre de masse horizontal des pixels du fluide.
double centroidX(SwarmFrame f) {
  var sum = 0.0;
  var n = 0;
  for (final t in insideTones) {
    final pts = f.points[t]!;
    for (var i = 0; i < pts.length; i += 2) {
      sum += pts[i];
      n++;
    }
  }
  return sum / n;
}

FluidSwarm settled({int seed = 1}) {
  final s = FluidSwarm(radius: 30, intro: false, random: math.Random(seed));
  run(s, idle, 1);
  return s;
}

void main() {
  group('Lancement', () {
    test('germe → gerbe de pixels → convergence avec flash orange → repos', () {
      final s = FluidSwarm(radius: 30, random: math.Random(1));
      expect(s.isIntroPlaying, isTrue);
      run(s, idle, 0.1);
      expect(s.scale, lessThan(0.15), reason: 'germe minuscule');

      run(s, idle, 0.4);
      expect(s.pixels.length, greaterThan(40), reason: 'gerbe de pixels');

      run(s, idle, 1.0);
      expect(s.orangeMix, greaterThan(0.3), reason: 'flash orange à la convergence');

      run(s, idle, 0.6);
      expect(s.isIntroPlaying, isFalse);
      expect(s.scale, 1);
      expect(filled(s.rasterize(66)), greaterThan(100));
    });

    test('sans intro, le tas est formé tout de suite', () {
      final s = FluidSwarm(radius: 30, intro: false);
      expect(s.isIntroPlaying, isFalse);
      expect(s.scale, 1);
    });
  });

  group('Écoute', () {
    test('réaction immédiate, pic rapide et reflux plus lent', () {
      final s = settled();
      run(s, const BubbleVisuals(mode: BubbleMode.listening, audioLevel: 1), 0.2);
      expect(s.level, greaterThan(0.9));
      run(s, const BubbleVisuals(mode: BubbleMode.listening, audioLevel: 0), 0.2);
      expect(s.level, greaterThan(0.3), reason: 'reflux calme, pas de chute brutale');
    });

    test('le tas s’expanse avec le volume de la voix', () {
      final quiet = settled();
      run(quiet, const BubbleVisuals(mode: BubbleMode.listening, audioLevel: 0), 1);
      final loud = settled();
      run(loud, const BubbleVisuals(mode: BubbleMode.listening, audioLevel: 1), 1);
      expect(filled(loud.rasterize(66)), greaterThan(filled(quiet.rasterize(66)) * 1.2));
    });

    test('ondes de pixels vert néon et orange', () {
      final s = settled();
      run(s, const BubbleVisuals(mode: BubbleMode.listening, audioLevel: 0.9), 0.5);
      final tones = s.pixels.map((p) => p.tone).toSet();
      expect(tones, containsAll([PixelTone.energy, PixelTone.orange]));
    });
  });

  group('Autres états', () {
    test('réflexion : vortex aspirant, chauffe vers le rouge si tâche lourde', () {
      final s = settled();
      run(s, const BubbleVisuals(mode: BubbleMode.thinking, heat: 1), 2);
      expect(s.heat, greaterThan(0.95));
      expect(s.pixels.where((p) => p.swirl != 0), isNotEmpty);
    });

    test('promenade : le tas s’étire derrière le mouvement', () {
      final still = settled(seed: 4);
      final moving = settled(seed: 4);
      run(still, idle, 1);
      run(moving, const BubbleVisuals(mode: BubbleMode.wandering, motionX: 80), 1);
      expect(centroidX(moving.rasterize(66)), lessThan(centroidX(still.rasterize(66)) - 2));
    });

    test('forme organique : le contour change d’une frame à l’autre', () {
      final s = settled();
      final a = s.rasterize(66).points[PixelTone.energy]!.toList();
      run(s, idle, 0.5);
      final b = s.rasterize(66).points[PixelTone.energy]!.toList();
      expect(a, isNot(equals(b)));
    });

    test('les pixels détachés finissent par se refondre ou s’éteindre', () {
      final s = settled();
      run(s, idle, 6);
      expect(s.pixels.length, lessThan(20));
    });
  });

  group('TrailField', () {
    test('les pixels de traînée s’estompent puis disparaissent', () {
      final trail = TrailField(lifetime: 0.5, random: math.Random(2));
      trail.emit(10, 10);
      trail.update(0.25);
      expect(trail.pixels.single.life, closeTo(0.5, 1e-9));
      trail.update(0.3);
      expect(trail.isEmpty, isTrue);
    });
  });

  test('palette de chauffe : vert, orange, rouge', () {
    expect(Palette.heat(0), Palette.neonGreen);
    expect(Palette.heat(0.5), Palette.orange);
    expect(Palette.heat(1), Palette.alertRed);
  });
}
