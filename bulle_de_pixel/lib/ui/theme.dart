import 'package:flutter/material.dart';

import '../core/palette.dart';

ThemeData buildTheme() {
  final scheme = ColorScheme.fromSeed(
    seedColor: Palette.violetDeep,
    brightness: Brightness.dark,
  ).copyWith(
    primary: Palette.neonGreen,
    onPrimary: Palette.metalDark,
    secondary: Palette.orange,
    error: Palette.alertRed,
    surface: Palette.metalDark,
  );
  return ThemeData(
    useMaterial3: true,
    colorScheme: scheme,
    scaffoldBackgroundColor: const Color(0xFF0E0B16),
    appBarTheme: const AppBarTheme(backgroundColor: Palette.violetDark, foregroundColor: Palette.textLight),
    cardTheme: const CardThemeData(color: Palette.metalDark, margin: EdgeInsets.symmetric(vertical: 6)),
    switchTheme: SwitchThemeData(
      thumbColor: WidgetStateProperty.resolveWith((s) => s.contains(WidgetState.selected) ? Palette.neonGreen : null),
      trackColor: WidgetStateProperty.resolveWith(
        (s) => s.contains(WidgetState.selected) ? Palette.neonGreen.withValues(alpha: 0.35) : null,
      ),
    ),
    inputDecorationTheme: const InputDecorationTheme(
      labelStyle: TextStyle(color: Colors.white70),
      focusedBorder: OutlineInputBorder(borderSide: BorderSide(color: Palette.neonGreen)),
    ),
  );
}
