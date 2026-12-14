import '../core/app_settings.dart';

/// Destination d'une requête.
enum AiTarget { main, claude }

/// Résultat du routage, ou raison de l'impossibilité.
class RouteDecision {
  const RouteDecision.to(AiTarget this.target) : problem = null;
  const RouteDecision.blocked(String this.problem) : target = null;

  final AiTarget? target;
  final String? problem;
}

/// Choisit entre l'assistant principal et Claude.
abstract final class AiRouter {
  static final _codeSignals = RegExp(
    r'```|\b(code|coder|codé|script|fonction|function|classe|class|méthode|bug|bugs|débog\w*|debug\w*|'
    r'compil\w*|erreur de compilation|exception|stack ?trace|traceback|regex|sql|api|json|yaml|'
    r'python|javascript|typescript|dart|flutter|kotlin|java|rust|golang|html|css|bash|shell|powershell|'
    r'git|refactor\w*|algorithme|architecture|optimis\w* (le|mon|ce) code|analyse (détaillée|approfondie|complète)|'
    r'excel|vba|macro)\b',
    caseSensitive: false,
  );

  /// Vrai si la demande ressemble à du code, du débogage ou une analyse lourde.
  static bool looksComplex(String text) {
    final t = text.trim();
    if (t.length > 600) return true;
    if (RegExp(r'[{};]\s*\n').hasMatch(t)) return true;
    return _codeSignals.hasMatch(t);
  }

  static RouteDecision decide({
    required String text,
    required AppSettings settings,
    required ApiKeys keys,
    bool forceClaude = false,
  }) {
    final hasMain = keys.forMain(settings.mainProvider).isNotEmpty;
    if (forceClaude) {
      return keys.hasClaude
          ? const RouteDecision.to(AiTarget.claude)
          : const RouteDecision.blocked('Ajoute une clé Anthropic dans les paramètres pour envoyer à Claude.');
    }
    if (keys.hasClaude && settings.autoRouteToClaude && looksComplex(text)) {
      return const RouteDecision.to(AiTarget.claude);
    }
    if (hasMain) return const RouteDecision.to(AiTarget.main);
    if (keys.hasClaude) return const RouteDecision.to(AiTarget.claude);
    return RouteDecision.blocked(
      'Aucune clé API ${settings.mainProvider.label} ni Anthropic. '
      'Appui long sur la bulle → Paramètres pour en ajouter une.',
    );
  }
}

/// Prompts système.
abstract final class Prompts {
  static const main = 'Tu es Bulle, un assistant vocal sur un téléphone Android. '
      'Réponds en français, de façon claire et brève (2 à 4 phrases), '
      'sans tableaux ni mise en forme lourde : ta réponse peut être lue à voix haute. '
      'Si on te demande du code ou une analyse longue, réponds en quelques phrases '
      'et propose d’envoyer la demande à Claude.';

  static const claude = 'Tu es appelé par Bulle, un assistant mobile, pour une tâche complexe '
      '(code, débogage, analyse). Réponds en français. Va à l’essentiel : la réponse '
      's’affiche sur un écran de téléphone. Mets tout code dans des blocs ``` en '
      'précisant le langage, et donne du code complet et directement utilisable.';
}
