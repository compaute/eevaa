import 'package:bulle_de_pixel/core/bubble_mode.dart';
import 'package:bulle_de_pixel/visual/pixel_bubble.dart';
import 'package:bulle_de_pixel/visual/state_gallery.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  testWidgets('chaque état de la bulle se dessine sans erreur', (tester) async {
    for (final mode in BubbleMode.values) {
      await tester.pumpWidget(MaterialApp(
        home: Center(
          child: PixelBubble(visuals: BubbleVisuals(mode: mode, audioLevel: 0.7, heat: 0.8)),
        ),
      ));
      for (var i = 0; i < 10; i++) {
        await tester.pump(const Duration(milliseconds: 16));
      }
      expect(tester.takeException(), isNull, reason: 'état ${mode.name}');
    }
  });

  testWidgets('le halo de bord se dessine des deux côtés', (tester) async {
    for (final side in DockSide.values) {
      await tester.pumpWidget(MaterialApp(home: Center(child: DockHalo(side: side))));
      await tester.pump(const Duration(milliseconds: 500));
      expect(tester.takeException(), isNull);
    }
  });

  testWidgets('la galerie affiche les six états', (tester) async {
    await tester.binding.setSurfaceSize(const Size(420, 900));
    await tester.pumpWidget(const MaterialApp(home: Scaffold(body: SingleChildScrollView(child: StateGallery()))));
    await tester.pump(const Duration(milliseconds: 100));
    for (final mode in BubbleMode.values) {
      expect(find.text(mode.label), findsOneWidget);
    }
    await tester.binding.setSurfaceSize(null);
  });
}
