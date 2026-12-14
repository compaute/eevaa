import 'dart:ui';

/// Palette violet / vert néon / orange de la bulle.
abstract final class Palette {
  static const violetDeep = Color(0xFF4B2E83);
  static const violetDark = Color(0xFF2A154B);
  static const metalDark = Color(0xFF1A1A24);
  static const neonGreen = Color(0xFF39FF14);
  static const limeGreen = Color(0xFF8CE000);
  static const orange = Color(0xFFFF6B00);
  static const alertRed = Color(0xFFFF003C);
  static const panel = Color(0xFF12121A);
  static const textLight = Color(0xFFE8E6F0);

  /// Couleur d'énergie selon la "chauffe" : 0 = vert, 0.5 = orange, 1 = rouge/magenta.
  static Color heat(double t) {
    final v = t.clamp(0.0, 1.0);
    if (v >= 1) return alertRed;
    if (v < 0.5) return Color.lerp(neonGreen, orange, v * 2)!;
    return Color.lerp(orange, alertRed, (v - 0.5) * 2)!;
  }
}
