import 'package:flutter/material.dart';

import '../core/palette.dart';

/// Saisie clavier d'une question, avec envoi direct à Claude en option.
class TextInputPanel extends StatefulWidget {
  const TextInputPanel({super.key, required this.onSend, required this.claudeAvailable, this.onCancel});

  /// (texte, forcer Claude)
  final void Function(String text, bool toClaude) onSend;
  final bool claudeAvailable;
  final VoidCallback? onCancel;

  @override
  State<TextInputPanel> createState() => _TextInputPanelState();
}

class _TextInputPanelState extends State<TextInputPanel> {
  final _controller = TextEditingController();
  bool _toClaude = false;

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  void _submit() {
    final text = _controller.text.trim();
    if (text.isEmpty) return;
    widget.onSend(text, _toClaude && widget.claudeAvailable);
  }

  @override
  Widget build(BuildContext context) {
    return Material(
      color: Palette.panel,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(14),
        side: const BorderSide(color: Palette.neonGreen, width: 1.2),
      ),
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            TextField(
              controller: _controller,
              autofocus: true,
              minLines: 1,
              maxLines: 6,
              textInputAction: TextInputAction.newline,
              style: const TextStyle(color: Palette.textLight),
              decoration: const InputDecoration(
                hintText: 'Pose ta question…',
                hintStyle: TextStyle(color: Colors.white38),
                enabledBorder: OutlineInputBorder(borderSide: BorderSide(color: Palette.violetDeep)),
                focusedBorder: OutlineInputBorder(borderSide: BorderSide(color: Palette.neonGreen)),
              ),
            ),
            const SizedBox(height: 8),
            Row(
              children: [
                if (widget.claudeAvailable) ...[
                  Checkbox(
                    value: _toClaude,
                    onChanged: (v) => setState(() => _toClaude = v ?? false),
                  ),
                  const Text('Envoyer à Claude', style: TextStyle(color: Palette.orange)),
                ],
                const Spacer(),
                if (widget.onCancel != null)
                  TextButton(onPressed: widget.onCancel, child: const Text('Annuler')),
                FilledButton.icon(
                  onPressed: _submit,
                  icon: const Icon(Icons.send, size: 18),
                  label: const Text('Envoyer'),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}
