import 'dart:math' as math;

import 'package:bulle_de_pixel/core/bubble_mode.dart';
import 'package:bulle_de_pixel/core/palette.dart';
import 'package:bulle_de_pixel/visual/particle_system.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  group('ParticleField', () {
    test('la réflexion accélère avec la chauffe', () {
      const cold = BubbleVisuals(mode: BubbleMode.thinking, heat: 0);
      const hot = BubbleVisuals(mode: BubbleMode.thinking, heat: 1);
      expect(ParticleField.speedFactor(hot), greaterThan(ParticleField.speedFactor(cold)));
      expect(ParticleField.speedFactor(cold),
          greaterThan(ParticleField.speedFactor(const BubbleVisuals(mode: BubbleMode.idle))));
    });

    test("l'écoute écarte les pixels quand le volume monte", () {
      const quiet = BubbleVisuals(mode: BubbleMode.listening, audioLevel: 0);
      const loud = BubbleVisuals(mode: BubbleMode.listening, audioLevel: 1);
      expect(ParticleField.targetRadius(loud), greaterThan(ParticleField.targetRadius(quiet)));
    });

    test('les pixels convergent vers le rayon cible', () {
      final field = ParticleField(count: 10, random: math.Random(1));
      const v = BubbleVisuals(mode: BubbleMode.thinking, heat: 0);
      for (var i = 0; i < 200; i++) {
        field.update(1 / 60, v);
      }
      final target = ParticleField.targetRadius(v);
      for (final p in field.pixels) {
        expect((p.radius - target).abs(), lessThan(0.1));
        expect(p.angle, inInclusiveRange(0, math.pi * 2));
      }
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

    test('la traînée est plafonnée', () {
      final trail = TrailField(maxPixels: 5);
      for (var i = 0; i < 20; i++) {
        trail.emit(0, 0);
      }
      expect(trail.pixels.length, 5);
    });
  });

  test('palette de chauffe : vert, orange, rouge', () {
    expect(Palette.heat(0), Palette.neonGreen);
    expect(Palette.heat(0.5), Palette.orange);
    expect(Palette.heat(1), Palette.alertRed);
  });
}
