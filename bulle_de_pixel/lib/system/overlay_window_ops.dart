import 'dart:ui';

import 'package:flutter_overlay_window/flutter_overlay_window.dart';

import '../core/bubble_mode.dart';
import 'overlay_bridge.dart';

/// Côté fenêtre flottante : redimensionne / déplace sa propre fenêtre.
/// Toutes les coordonnées sont en dp (le plugin convertit en pixels).
class OverlayWindowOps {
  OverlayPosition? _beforeExpand;

  Future<Size> screenSize() async {
    try {
      final s = await FlutterOverlayWindow.getScreenSize();
      if (s.x > 0 && s.y > 0) return Size(s.x, s.y);
    } catch (_) {
      // Taille indisponible : repli sur l'écran physique ci-dessous.
    }
    final display = PlatformDispatcher.instance.displays.first;
    return display.size / display.devicePixelRatio;
  }

  Future<OverlayPosition> position() => FlutterOverlayWindow.getOverlayPosition();

  /// Côté de l'écran le plus proche de la fenêtre.
  Future<DockSide> nearestSide() async {
    final p = await position();
    final s = await screenSize();
    return p.x + OverlaySizes.compact / 2 < s.width / 2 ? DockSide.left : DockSide.right;
  }

  /// Place la bulle compacte sur le bord droit, à 40 % de la hauteur de l'écran.
  Future<void> place() async {
    final s = await screenSize();
    await FlutterOverlayWindow.updateOverlay(
      x: (s.width - OverlaySizes.compact).toInt(),
      y: (s.height * 0.4).toInt(),
      width: OverlaySizes.compact,
      height: OverlaySizes.compact,
      enableDrag: true,
    );
  }

  /// Déploie la fenêtre sur toute la largeur (réponse, menu, saisie…).
  Future<void> expand() async {
    _beforeExpand ??= await position();
    final s = await screenSize();
    final y = _beforeExpand!.y.clamp(0.0, (s.height - OverlaySizes.expandedHeight).clamp(0.0, s.height));
    await FlutterOverlayWindow.updateFlag(OverlayFlag.focusPointer);
    await FlutterOverlayWindow.updateOverlay(
      x: 0,
      y: y.toInt(),
      width: WindowSize.matchParent,
      height: OverlaySizes.expandedHeight,
      enableDrag: false,
    );
  }

  /// Revient à la bulle compacte, à l'endroit où elle était.
  Future<void> compact() async {
    final s = await screenSize();
    final p = _beforeExpand ?? await position();
    _beforeExpand = null;
    final left = p.x + OverlaySizes.compact / 2 < s.width / 2;
    await FlutterOverlayWindow.updateFlag(OverlayFlag.defaultFlag);
    await FlutterOverlayWindow.updateOverlay(
      x: left ? 0 : (s.width - OverlaySizes.compact).toInt(),
      y: p.y.toInt(),
      width: OverlaySizes.compact,
      height: OverlaySizes.compact,
      enableDrag: true,
    );
  }

  /// Réduit la fenêtre à une fine bande lumineuse sur le bord.
  Future<DockSide> dock() async {
    final side = await nearestSide();
    final p = await position();
    final s = await screenSize();
    await FlutterOverlayWindow.updateOverlay(
      x: side == DockSide.left ? 0 : (s.width - OverlaySizes.dockWidth).toInt(),
      y: (p.y + (OverlaySizes.compact - OverlaySizes.dockHeight) / 2).toInt(),
      width: OverlaySizes.dockWidth,
      height: OverlaySizes.dockHeight,
      enableDrag: false,
    );
    return side;
  }

  Future<void> undock(DockSide side) async {
    final p = await position();
    final s = await screenSize();
    await FlutterOverlayWindow.updateOverlay(
      x: side == DockSide.left ? 0 : (s.width - OverlaySizes.compact).toInt(),
      y: (p.y - (OverlaySizes.compact - OverlaySizes.dockHeight) / 2).toInt(),
      width: OverlaySizes.compact,
      height: OverlaySizes.compact,
      enableDrag: true,
    );
  }

  /// Un pas de promenade verticale le long du bord. Renvoie la direction
  /// à utiliser au pas suivant (rebond en haut et en bas).
  Future<double> wanderStep(double direction, double stepDp) async {
    final p = await position();
    final s = await screenSize();
    const minY = 40.0;
    final maxY = s.height - OverlaySizes.compact - 140;
    var y = p.y + direction * stepDp;
    var dir = direction;
    if (y <= minY) {
      y = minY;
      dir = 1;
    } else if (y >= maxY) {
      y = maxY;
      dir = -1;
    }
    await FlutterOverlayWindow.moveOverlay(OverlayPosition(p.x, y));
    return dir;
  }

  Future<void> hide() => FlutterOverlayWindow.setOverlayVisible(visible: false);

  Future<void> close() => FlutterOverlayWindow.closeOverlay();
}
