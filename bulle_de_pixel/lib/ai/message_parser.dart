/// Morceau d'une réponse : texte ou bloc de code.
sealed class ReplySegment {
  const ReplySegment();
}

class TextSegment extends ReplySegment {
  const TextSegment(this.text);
  final String text;
}

class CodeSegment extends ReplySegment {
  const CodeSegment(this.code, {this.language = ''});
  final String code;
  final String language;
}

/// Découpe une réponse Markdown en texte / blocs ``` de code.
abstract final class MessageParser {
  static final _fence = RegExp(r'^```([\w#+.\-]*)[^\n]*\n([\s\S]*?)^```[ \t]*$', multiLine: true);

  static List<ReplySegment> parse(String reply) {
    final segments = <ReplySegment>[];
    var cursor = 0;
    for (final m in _fence.allMatches(reply)) {
      _addText(segments, reply.substring(cursor, m.start));
      segments.add(CodeSegment(m.group(2)!.replaceFirst(RegExp(r'\n$'), ''), language: m.group(1) ?? ''));
      cursor = m.end;
    }
    var rest = reply.substring(cursor);
    // Bloc non refermé (réponse tronquée) : on l'affiche quand même comme du code.
    final open = RegExp(r'^```([\w#+.\-]*)[^\n]*\n', multiLine: true).firstMatch(rest);
    if (open != null) {
      _addText(segments, rest.substring(0, open.start));
      segments.add(CodeSegment(rest.substring(open.end).trimRight(), language: open.group(1) ?? ''));
      rest = '';
    }
    _addText(segments, rest);
    return segments;
  }

  /// Texte à lire à voix haute : sans code ni symboles Markdown.
  static String speakable(String reply) {
    final parts = <String>[];
    for (final s in parse(reply)) {
      switch (s) {
        case TextSegment(:final text):
          parts.add(text);
        case CodeSegment _:
          parts.add('Le code est affiché à l’écran.');
      }
    }
    return parts
        .join(' ')
        .replaceAllMapped(RegExp(r'`([^`]*)`'), (m) => m.group(1)!)
        .replaceAll(RegExp(r'[*_#>]+'), '')
        .replaceAllMapped(RegExp(r'\[([^\]]+)\]\([^)]+\)'), (m) => m.group(1)!)
        .replaceAll(RegExp(r'\s+'), ' ')
        .trim();
  }

  static void _addText(List<ReplySegment> out, String text) {
    final t = text.trim();
    if (t.isNotEmpty) out.add(TextSegment(t));
  }
}
