import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../ai/message_parser.dart';
import '../assistant/assistant_session.dart';
import '../core/palette.dart';

/// Petite fenêtre de réponse sombre à bordure vert néon (rouge si erreur),
/// avec blocs de code copiables et bouton "Envoyer à Claude".
class DialogPanel extends StatelessWidget {
  const DialogPanel({
    super.key,
    required this.reply,
    required this.canSendToClaude,
    required this.onSendToClaude,
    required this.onReadAloud,
    required this.onClose,
  });

  final AssistantReply reply;
  final bool canSendToClaude;
  final VoidCallback onSendToClaude;
  final VoidCallback onReadAloud;
  final VoidCallback onClose;

  Widget _segment(ReplySegment s) => switch (s) {
        TextSegment(:final text) => Padding(
            padding: const EdgeInsets.symmetric(vertical: 4),
            child: SelectableText(
              text,
              style: TextStyle(
                color: reply.isError ? Palette.alertRed : Palette.textLight,
                fontSize: 15,
                height: 1.35,
              ),
            ),
          ),
        CodeSegment(:final code, :final language) => CodeBlock(code: code, language: language),
      };

  @override
  Widget build(BuildContext context) {
    final border = reply.isError ? Palette.alertRed : Palette.neonGreen;
    return Material(
      color: Palette.panel,
      elevation: 8,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(14),
        side: BorderSide(color: border, width: 1.5),
      ),
      clipBehavior: Clip.antiAlias,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          _Header(reply: reply, color: border, onClose: onClose),
          Flexible(
            child: SingleChildScrollView(
              padding: const EdgeInsets.fromLTRB(14, 4, 14, 8),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  for (final s in reply.segments) _segment(s),
                ],
              ),
            ),
          ),
          _Actions(
            reply: reply,
            canSendToClaude: canSendToClaude,
            onSendToClaude: onSendToClaude,
            onReadAloud: onReadAloud,
          ),
        ],
      ),
    );
  }
}

class _Header extends StatelessWidget {
  const _Header({required this.reply, required this.color, required this.onClose});

  final AssistantReply reply;
  final Color color;
  final VoidCallback onClose;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.fromLTRB(14, 6, 4, 0),
      child: Row(
        children: [
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 2),
            decoration: BoxDecoration(
              border: Border.all(color: reply.fromClaude ? Palette.orange : color),
              borderRadius: BorderRadius.circular(6),
            ),
            child: Text(
              reply.source,
              style: TextStyle(color: reply.fromClaude ? Palette.orange : color, fontSize: 12),
            ),
          ),
          const SizedBox(width: 8),
          Expanded(
            child: Text(
              reply.question,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(color: Colors.white54, fontSize: 12),
            ),
          ),
          IconButton(
            tooltip: 'Fermer',
            icon: const Icon(Icons.close, color: Palette.textLight, size: 20),
            onPressed: onClose,
          ),
        ],
      ),
    );
  }
}

class _Actions extends StatelessWidget {
  const _Actions({
    required this.reply,
    required this.canSendToClaude,
    required this.onSendToClaude,
    required this.onReadAloud,
  });

  final AssistantReply reply;
  final bool canSendToClaude;
  final VoidCallback onSendToClaude;
  final VoidCallback onReadAloud;

  @override
  Widget build(BuildContext context) {
    final showClaude = canSendToClaude && !reply.fromClaude && reply.question.isNotEmpty;
    return Padding(
      padding: const EdgeInsets.fromLTRB(6, 0, 6, 6),
      child: Wrap(
        alignment: WrapAlignment.end,
        spacing: 4,
        children: [
          if (!reply.isError)
            TextButton.icon(
              onPressed: onReadAloud,
              icon: const Icon(Icons.volume_up, size: 18, color: Palette.limeGreen),
              label: const Text('Lire', style: TextStyle(color: Palette.limeGreen)),
            ),
          CopyButton(text: reply.text, label: 'Copier tout'),
          if (showClaude)
            TextButton.icon(
              onPressed: onSendToClaude,
              icon: const Icon(Icons.auto_awesome, size: 18, color: Palette.orange),
              label: const Text('Envoyer à Claude', style: TextStyle(color: Palette.orange)),
            ),
        ],
      ),
    );
  }
}

/// Bloc de code monospace avec bouton Copier.
class CodeBlock extends StatelessWidget {
  const CodeBlock({super.key, required this.code, this.language = ''});

  final String code;
  final String language;

  @override
  Widget build(BuildContext context) {
    return Container(
      margin: const EdgeInsets.symmetric(vertical: 6),
      decoration: BoxDecoration(
        color: Palette.metalDark,
        borderRadius: BorderRadius.circular(8),
        border: Border.all(color: Palette.violetDeep),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              const SizedBox(width: 10),
              Text(
                language.isEmpty ? 'code' : language,
                style: const TextStyle(color: Palette.limeGreen, fontSize: 12, fontFamily: 'monospace'),
              ),
              const Spacer(),
              CopyButton(text: code, label: 'Copier'),
            ],
          ),
          SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsets.fromLTRB(10, 0, 10, 10),
            child: SelectableText(
              code,
              style: const TextStyle(color: Palette.textLight, fontFamily: 'monospace', fontSize: 13, height: 1.3),
            ),
          ),
        ],
      ),
    );
  }
}

/// Bouton qui copie dans le presse-papiers et affiche "Copié ✓" deux secondes.
class CopyButton extends StatefulWidget {
  const CopyButton({super.key, required this.text, required this.label});

  final String text;
  final String label;

  @override
  State<CopyButton> createState() => _CopyButtonState();
}

class _CopyButtonState extends State<CopyButton> {
  bool _copied = false;

  Future<void> _copy() async {
    await Clipboard.setData(ClipboardData(text: widget.text));
    if (!mounted) return;
    setState(() => _copied = true);
    await Future<void>.delayed(const Duration(seconds: 2));
    if (mounted) setState(() => _copied = false);
  }

  @override
  Widget build(BuildContext context) {
    return TextButton.icon(
      onPressed: _copy,
      icon: Icon(_copied ? Icons.check : Icons.copy, size: 16, color: Palette.neonGreen),
      label: Text(_copied ? 'Copié' : widget.label, style: const TextStyle(color: Palette.neonGreen)),
    );
  }
}
