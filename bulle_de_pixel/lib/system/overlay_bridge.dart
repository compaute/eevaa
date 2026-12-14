import 'package:flutter/services.dart';
import 'package:flutter_overlay_window/flutter_overlay_window.dart';

import '../core/palette.dart';

/// Tailles de la fenêtre flottante, en dp.
abstract final class OverlaySizes {
  /// Tas de pixels compact : noyau 60 dp + halo et ondes (facteur 2,2).
  static const compact = 136;

  /// Bande lumineuse quand la bulle est repliée sur un bord.
  static const dockWidth = 22;
  static const dockHeight = 90;

  /// Hauteur de la fenêtre déployée (réponse, menu, saisie, paramètres).
  static const expandedHeight = 520;
}

/// Côté application : autorisation et lancement de la fenêtre flottante.
class OverlayBridge {
  const OverlayBridge();

  Future<bool> isPermissionGranted() => FlutterOverlayWindow.isPermissionGranted();

  /// Ouvre l'écran système "Afficher par-dessus d'autres applis".
  /// Renvoie false si refusé (ou si l'activité n'est pas disponible).
  Future<bool> requestPermission() async {
    try {
      return await FlutterOverlayWindow.requestPermission() ?? false;
    } on PlatformException {
      return false;
    }
  }

  Future<bool> isActive() => FlutterOverlayWindow.isActive();

  /// Lance la bulle flottante (service au premier plan + notification).
  Future<void> show({
    required double screenWidthDp,
    required double screenHeightDp,
    required double devicePixelRatio,
  }) async {
    if (await isActive()) return;
    // flutter_overlay_window 1.0.2 crée la fenêtre en pixels physiques
    // (alors que redimensionnement et déplacement sont en dp) : on convertit.
    final sizePx = (OverlaySizes.compact * devicePixelRatio).round();
    await FlutterOverlayWindow.showOverlay(
      width: sizePx,
      height: sizePx,
      alignment: OverlayAlignment.topLeft,
      flag: OverlayFlag.defaultFlag,
      enableDrag: true,
      positionGravity: PositionGravity.auto,
      startPosition: OverlayPosition(screenWidthDp - OverlaySizes.compact, screenHeightDp * 0.4),
      visibility: NotificationVisibility.visibilityPublic,
      overlayTitle: 'Bulle de Pixel active',
      overlayContent: 'Touchez la bulle pour parler.',
      dismissConfig: const OverlayDismissConfig(
        backgroundColor: Color(0xCC1A1A24),
        borderColor: Palette.neonGreen,
        borderWidth: 2,
        activeBackgroundColor: Color(0xCCFF003C),
        activeBorderColor: Palette.alertRed,
      ),
    );
  }

  Future<void> close() async {
    if (await isActive()) await FlutterOverlayWindow.closeOverlay();
  }
}
