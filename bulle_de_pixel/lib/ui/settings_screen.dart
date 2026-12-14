import 'package:flutter/material.dart';

import '../core/app_settings.dart';
import '../core/settings_repository.dart';
import 'settings_form.dart';

class SettingsScreen extends StatelessWidget {
  const SettingsScreen({super.key, required this.repository, required this.onSaved});

  final SettingsRepository repository;
  final ValueChanged<AppSettings> onSaved;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Paramètres')),
      body: SettingsForm(
        repository: repository,
        onSaved: (s) {
          onSaved(s);
          Navigator.of(context).pop();
        },
        onCancel: () => Navigator.of(context).pop(),
      ),
    );
  }
}
