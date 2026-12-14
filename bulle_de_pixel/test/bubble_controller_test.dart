import 'dart:math' as math;

import 'package:bulle_de_pixel/core/bubble_mode.dart';
import 'package:bulle_de_pixel/interaction/bubble_controller.dart';
import 'package:flutter/painting.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  const area = Size(400, 800);
  late DateTime now;
  late BubbleController c;

  setUp(() {
    now = DateTime(2026, 1, 1);
    c = BubbleController(random: math.Random(3), clock: () => now)..setArea(area);
  });

  Offset dragTo(Offset target) {
    c.dragStart();
    c.dragUpdate(target - c.center);
    return c.center;
  }

  test('la bulle démarre aimantée au bord droit', () {
    expect(c.center.dx, area.width - c.radius - BubbleController.edgeMargin);
    expect(c.mode, BubbleMode.idle);
  });

  test('relâchée au milieu, elle s’aimante au bord le plus proche', () {
    dragTo(const Offset(120, 300));
    expect(c.dragEnd(), DragOutcome.snapped);
    expect(c.center.dx, c.radius + BubbleController.edgeMargin);
    expect(c.center.dy, 300);
  });

  test('poussée contre le bord, elle se replie et laisse un halo', () {
    dragTo(const Offset(-50, 300));
    expect(c.dragEnd(), DragOutcome.docked);
    expect(c.mode, BubbleMode.docked);
    expect(c.dockSide, DockSide.left);

    c.undock();
    expect(c.mode, BubbleMode.idle);
    expect(c.center.dx, c.radius + BubbleController.edgeMargin);
  });

  test('déposée sur la zone de fermeture, elle demande la fermeture', () {
    dragTo(c.closeZoneCenter);
    expect(c.dragEnd(), DragOutcome.close);
  });

  test('la promenade démarre après le délai et s’arrête au toucher', () {
    c.configure(wanderingEnabled: true, wanderDelay: const Duration(minutes: 2));
    final start = c.center;
    c.tick(0.016);
    expect(c.mode, BubbleMode.idle);

    now = now.add(const Duration(minutes: 2, seconds: 1));
    for (var i = 0; i < 60; i++) {
      c.tick(1 / 30);
    }
    expect(c.mode, BubbleMode.wandering);
    expect(c.center, isNot(start));

    c.touch();
    expect(c.mode, BubbleMode.idle);
  });

  test('promenade désactivée : la bulle reste au repos', () {
    c.configure(wanderingEnabled: false);
    now = now.add(const Duration(hours: 1));
    c.tick(0.1);
    expect(c.mode, BubbleMode.idle);
  });

  test('la réflexion chauffe davantage pour une tâche lourde', () {
    c.startThinking();
    for (var i = 0; i < 300; i++) {
      c.tick(1 / 30);
    }
    expect(c.visuals.heat, closeTo(0.45, 0.02));

    c.markHeavy();
    for (var i = 0; i < 300; i++) {
      c.tick(1 / 30);
    }
    expect(c.visuals.heat, greaterThan(0.95));
  });

  test('une erreur passe la bulle en rouge, la fin d’échange la remet au repos', () {
    c.showError();
    expect(c.mode, BubbleMode.speaking);
    expect(c.visuals.heat, 1);
    c.finishInteraction();
    expect(c.mode, BubbleMode.idle);
    expect(c.visuals.heat, 0);
  });

  test('une demande vocale fait ressortir une bulle repliée', () {
    c.dock(DockSide.right);
    c.startListening();
    expect(c.mode, BubbleMode.listening);
    expect(c.center.dx, lessThan(area.width));
  });
}
