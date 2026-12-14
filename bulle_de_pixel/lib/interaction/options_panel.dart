import 'package:flutter/material.dart';

import '../core/palette.dart';

/// Actions du menu d'options (appui long sur la bulle).
class OptionsActions {
  const OptionsActions({
    required this.onSettings,
    required this.onToggleWandering,
    required this.onTextInput,
    required this.onDock,
    required this.onHide,
    required this.onQuit,
  });

  final VoidCallback onSettings;
  final ValueChanged<bool> onToggleWandering;
  final VoidCallback onTextInput;
  final VoidCallback onDock;
  final VoidCallback onHide;
  final VoidCallback onQuit;
}

/// Panneau du menu, réutilisé dans l'application et dans la fenêtre flottante.
class OptionsPanel extends StatelessWidget {
  const OptionsPanel({
    super.key,
    required this.actions,
    required this.wanderingEnabled,
    this.hideLabel = 'Masquer',
    this.quitLabel = 'Quitter',
  });

  final OptionsActions actions;
  final bool wanderingEnabled;
  final String hideLabel;
  final String quitLabel;

  @override
  Widget build(BuildContext context) {
    Widget item(IconData icon, String label, VoidCallback onTap, {Color color = Palette.textLight}) => ListTile(
          dense: true,
          leading: Icon(icon, color: color),
          title: Text(label, style: TextStyle(color: color)),
          onTap: onTap,
        );

    return Material(
      color: Palette.panel,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(14),
        side: const BorderSide(color: Palette.neonGreen, width: 1.2),
      ),
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 6),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            item(Icons.settings, 'Paramètres', actions.onSettings),
            SwitchListTile(
              dense: true,
              secondary: const Icon(Icons.directions_walk, color: Palette.textLight),
              title: const Text('Mode Promenade', style: TextStyle(color: Palette.textLight)),
              value: wanderingEnabled,
              onChanged: actions.onToggleWandering,
            ),
            item(Icons.keyboard, 'Saisie texte', actions.onTextInput),
            item(Icons.vertical_split, 'Replier sur le bord', actions.onDock),
            item(Icons.visibility_off, hideLabel, actions.onHide),
            item(Icons.power_settings_new, quitLabel, actions.onQuit, color: Palette.alertRed),
          ],
        ),
      ),
    );
  }
}
