import 'package:flutter/material.dart';

import '../core/app_settings.dart';
import '../core/palette.dart';
import '../core/settings_repository.dart';

/// Formulaire des paramètres : clés API (stockage chiffré), modèles,
/// routage vers Claude, promenade, micro, synthèse vocale.
class SettingsForm extends StatefulWidget {
  const SettingsForm({super.key, required this.repository, required this.onSaved, this.onCancel});

  final SettingsRepository repository;
  final ValueChanged<AppSettings> onSaved;
  final VoidCallback? onCancel;

  @override
  State<SettingsForm> createState() => _SettingsFormState();
}

class _SettingsFormState extends State<SettingsForm> {
  final _openAiKey = TextEditingController();
  final _geminiKey = TextEditingController();
  final _anthropicKey = TextEditingController();
  final _openAiModel = TextEditingController();
  final _geminiModel = TextEditingController();
  final _claudeModel = TextEditingController();
  final _locale = TextEditingController();

  AppSettings _settings = const AppSettings();
  bool _loading = true;
  bool _saving = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final s = await widget.repository.loadSettings();
    final k = await widget.repository.loadKeys();
    if (!mounted) return;
    setState(() {
      _settings = s;
      _openAiKey.text = k.openAi;
      _geminiKey.text = k.gemini;
      _anthropicKey.text = k.anthropic;
      _openAiModel.text = s.openAiModel;
      _geminiModel.text = s.geminiModel;
      _claudeModel.text = s.claudeModel;
      _locale.text = s.speechLocale;
      _loading = false;
    });
  }

  Future<void> _save() async {
    setState(() => _saving = true);
    String orDefault(TextEditingController c, String d) => c.text.trim().isEmpty ? d : c.text.trim();
    final s = _settings.copyWith(
      openAiModel: orDefault(_openAiModel, AppSettings.defaultOpenAiModel),
      geminiModel: orDefault(_geminiModel, AppSettings.defaultGeminiModel),
      claudeModel: orDefault(_claudeModel, AppSettings.defaultClaudeModel),
      speechLocale: orDefault(_locale, 'fr_FR'),
    );
    await widget.repository.saveSettings(s);
    await widget.repository.saveKeys(ApiKeys(
      openAi: _openAiKey.text,
      gemini: _geminiKey.text,
      anthropic: _anthropicKey.text,
    ));
    if (!mounted) return;
    setState(() => _saving = false);
    widget.onSaved(s);
  }

  @override
  void dispose() {
    for (final c in [_openAiKey, _geminiKey, _anthropicKey, _openAiModel, _geminiModel, _claudeModel, _locale]) {
      c.dispose();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    if (_loading) return const Center(child: CircularProgressIndicator(color: Palette.neonGreen));
    final s = _settings;
    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        const _Section('Assistant principal'),
        SegmentedButton<MainProvider>(
          segments: [
            for (final p in MainProvider.values) ButtonSegment(value: p, label: Text(p.label)),
          ],
          selected: {s.mainProvider},
          onSelectionChanged: (v) => setState(() => _settings = s.copyWith(mainProvider: v.first)),
        ),
        const SizedBox(height: 12),
        if (s.mainProvider == MainProvider.openai) ...[
          _KeyField(label: 'Clé API OpenAI', controller: _openAiKey),
          _Field(label: 'Modèle OpenAI', controller: _openAiModel),
        ] else ...[
          _KeyField(label: 'Clé API Gemini', controller: _geminiKey),
          _Field(label: 'Modèle Gemini', controller: _geminiModel),
        ],
        const _Section('Délégation à Claude'),
        _KeyField(label: 'Clé API Anthropic', controller: _anthropicKey),
        _Field(label: 'Modèle Claude', controller: _claudeModel),
        _Switch(
          title: 'Routage automatique',
          subtitle: 'Code, débogage et analyses longues partent directement à Claude.',
          value: s.autoRouteToClaude,
          onChanged: (v) => setState(() => _settings = s.copyWith(autoRouteToClaude: v)),
        ),
        const _Section('Bulle'),
        _Switch(
          title: 'Mode Promenade',
          subtitle: 'La bulle se déplace seule après ${s.wanderDelayMinutes} min sans interaction.',
          value: s.wanderingEnabled,
          onChanged: (v) => setState(() => _settings = s.copyWith(wanderingEnabled: v)),
        ),
        if (s.wanderingEnabled)
          Slider(
            min: 1,
            max: 15,
            divisions: 14,
            label: '${s.wanderDelayMinutes} min',
            value: s.wanderDelayMinutes.toDouble(),
            onChanged: (v) => setState(() => _settings = s.copyWith(wanderDelayMinutes: v.round())),
          ),
        const _Section('Voix'),
        _Switch(
          title: 'Micro',
          subtitle: 'Tap court sur la bulle pour parler.',
          value: s.micEnabled,
          onChanged: (v) => setState(() => _settings = s.copyWith(micEnabled: v)),
        ),
        _Switch(
          title: 'Lecture vocale (TTS)',
          subtitle: 'Lit les réponses à voix haute.',
          value: s.ttsEnabled,
          onChanged: (v) => setState(() => _settings = s.copyWith(ttsEnabled: v)),
        ),
        _Field(label: 'Langue de reconnaissance (ex. fr_FR)', controller: _locale),
        const SizedBox(height: 8),
        const Text(
          'Les clés sont chiffrées sur ce téléphone (Android Keystore) et ne sont envoyées '
          "qu'au fournisseur concerné.",
          style: TextStyle(color: Colors.white54, fontSize: 12),
        ),
        const SizedBox(height: 16),
        Row(
          mainAxisAlignment: MainAxisAlignment.end,
          children: [
            if (widget.onCancel != null) TextButton(onPressed: widget.onCancel, child: const Text('Annuler')),
            const SizedBox(width: 8),
            FilledButton.icon(
              onPressed: _saving ? null : _save,
              icon: const Icon(Icons.save),
              label: Text(_saving ? 'Enregistrement…' : 'Enregistrer'),
            ),
          ],
        ),
      ],
    );
  }
}

class _Section extends StatelessWidget {
  const _Section(this.title);
  final String title;

  @override
  Widget build(BuildContext context) => Padding(
        padding: const EdgeInsets.only(top: 18, bottom: 8),
        child: Text(title, style: const TextStyle(color: Palette.neonGreen, fontWeight: FontWeight.bold)),
      );
}

class _Field extends StatelessWidget {
  const _Field({required this.label, required this.controller});
  final String label;
  final TextEditingController controller;

  @override
  Widget build(BuildContext context) => Padding(
        padding: const EdgeInsets.only(bottom: 10),
        child: TextField(
          controller: controller,
          style: const TextStyle(color: Palette.textLight),
          decoration: InputDecoration(labelText: label, border: const OutlineInputBorder()),
        ),
      );
}

class _KeyField extends StatefulWidget {
  const _KeyField({required this.label, required this.controller});
  final String label;
  final TextEditingController controller;

  @override
  State<_KeyField> createState() => _KeyFieldState();
}

class _KeyFieldState extends State<_KeyField> {
  bool _visible = false;

  @override
  Widget build(BuildContext context) => Padding(
        padding: const EdgeInsets.only(bottom: 10),
        child: TextField(
          controller: widget.controller,
          obscureText: !_visible,
          autocorrect: false,
          enableSuggestions: false,
          style: const TextStyle(color: Palette.textLight, fontFamily: 'monospace'),
          decoration: InputDecoration(
            labelText: widget.label,
            border: const OutlineInputBorder(),
            suffixIcon: IconButton(
              tooltip: _visible ? 'Masquer' : 'Afficher',
              icon: Icon(_visible ? Icons.visibility_off : Icons.visibility),
              onPressed: () => setState(() => _visible = !_visible),
            ),
          ),
        ),
      );
}

class _Switch extends StatelessWidget {
  const _Switch({required this.title, required this.subtitle, required this.value, required this.onChanged});
  final String title;
  final String subtitle;
  final bool value;
  final ValueChanged<bool> onChanged;

  @override
  Widget build(BuildContext context) => SwitchListTile(
        contentPadding: EdgeInsets.zero,
        title: Text(title, style: const TextStyle(color: Palette.textLight)),
        subtitle: Text(subtitle, style: const TextStyle(color: Colors.white54, fontSize: 12)),
        value: value,
        onChanged: onChanged,
      );
}
