/// Fournisseur de l'assistant principal (réponses rapides).
enum MainProvider {
  openai('OpenAI'),
  gemini('Gemini');

  const MainProvider(this.label);
  final String label;

  static MainProvider fromName(String? name) =>
      MainProvider.values.firstWhere((p) => p.name == name, orElse: () => MainProvider.openai);
}

/// Réglages non secrets (stockés en SharedPreferences).
class AppSettings {
  const AppSettings({
    this.mainProvider = MainProvider.openai,
    this.openAiModel = defaultOpenAiModel,
    this.geminiModel = defaultGeminiModel,
    this.claudeModel = defaultClaudeModel,
    this.autoRouteToClaude = true,
    this.wanderingEnabled = true,
    this.wanderDelayMinutes = 2,
    this.micEnabled = true,
    this.ttsEnabled = false,
    this.speechLocale = 'fr_FR',
  });

  static const defaultOpenAiModel = 'gpt-5-mini';
  static const defaultGeminiModel = 'gemini-2.5-flash';
  static const defaultClaudeModel = 'claude-sonnet-5-5';

  final MainProvider mainProvider;
  final String openAiModel;
  final String geminiModel;
  final String claudeModel;
  final bool autoRouteToClaude;
  final bool wanderingEnabled;
  final int wanderDelayMinutes;
  final bool micEnabled;
  final bool ttsEnabled;
  final String speechLocale;

  String get mainModel => mainProvider == MainProvider.openai ? openAiModel : geminiModel;

  AppSettings copyWith({
    MainProvider? mainProvider,
    String? openAiModel,
    String? geminiModel,
    String? claudeModel,
    bool? autoRouteToClaude,
    bool? wanderingEnabled,
    int? wanderDelayMinutes,
    bool? micEnabled,
    bool? ttsEnabled,
    String? speechLocale,
  }) =>
      AppSettings(
        mainProvider: mainProvider ?? this.mainProvider,
        openAiModel: openAiModel ?? this.openAiModel,
        geminiModel: geminiModel ?? this.geminiModel,
        claudeModel: claudeModel ?? this.claudeModel,
        autoRouteToClaude: autoRouteToClaude ?? this.autoRouteToClaude,
        wanderingEnabled: wanderingEnabled ?? this.wanderingEnabled,
        wanderDelayMinutes: wanderDelayMinutes ?? this.wanderDelayMinutes,
        micEnabled: micEnabled ?? this.micEnabled,
        ttsEnabled: ttsEnabled ?? this.ttsEnabled,
        speechLocale: speechLocale ?? this.speechLocale,
      );

  Map<String, Object> toMap() => {
        'mainProvider': mainProvider.name,
        'openAiModel': openAiModel,
        'geminiModel': geminiModel,
        'claudeModel': claudeModel,
        'autoRouteToClaude': autoRouteToClaude,
        'wanderingEnabled': wanderingEnabled,
        'wanderDelayMinutes': wanderDelayMinutes,
        'micEnabled': micEnabled,
        'ttsEnabled': ttsEnabled,
        'speechLocale': speechLocale,
      };

  factory AppSettings.fromMap(Map<String, Object?> m) {
    const d = AppSettings();
    String str(String k, String fallback) {
      final v = m[k];
      return v is String && v.trim().isNotEmpty ? v.trim() : fallback;
    }

    bool flag(String k, bool fallback) => m[k] is bool ? m[k]! as bool : fallback;

    final delay = m['wanderDelayMinutes'];
    return AppSettings(
      mainProvider: MainProvider.fromName(m['mainProvider'] as String?),
      openAiModel: str('openAiModel', d.openAiModel),
      geminiModel: str('geminiModel', d.geminiModel),
      claudeModel: str('claudeModel', d.claudeModel),
      autoRouteToClaude: flag('autoRouteToClaude', d.autoRouteToClaude),
      wanderingEnabled: flag('wanderingEnabled', d.wanderingEnabled),
      wanderDelayMinutes: delay is int ? delay.clamp(1, 60) : d.wanderDelayMinutes,
      micEnabled: flag('micEnabled', d.micEnabled),
      ttsEnabled: flag('ttsEnabled', d.ttsEnabled),
      speechLocale: str('speechLocale', d.speechLocale),
    );
  }
}

/// Clés API (stockées uniquement dans le stockage chiffré de l'appareil).
class ApiKeys {
  const ApiKeys({this.openAi = '', this.gemini = '', this.anthropic = ''});

  final String openAi;
  final String gemini;
  final String anthropic;

  String forMain(MainProvider p) => p == MainProvider.openai ? openAi : gemini;
  bool get hasClaude => anthropic.isNotEmpty;
}
