import 'package:bulle_de_pixel/core/app_settings.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('les réglages survivent à un aller-retour de sérialisation', () {
    const s = AppSettings(
      mainProvider: MainProvider.gemini,
      geminiModel: 'gemini-test',
      autoRouteToClaude: false,
      wanderingEnabled: false,
      wanderDelayMinutes: 7,
      ttsEnabled: true,
    );
    final back = AppSettings.fromMap(s.toMap());
    expect(back.mainProvider, MainProvider.gemini);
    expect(back.mainModel, 'gemini-test');
    expect(back.autoRouteToClaude, isFalse);
    expect(back.wanderingEnabled, isFalse);
    expect(back.wanderDelayMinutes, 7);
    expect(back.ttsEnabled, isTrue);
  });

  test('valeurs absentes ou invalides → valeurs par défaut', () {
    final s = AppSettings.fromMap({'mainProvider': 'inconnu', 'claudeModel': '  ', 'wanderDelayMinutes': 999});
    expect(s.mainProvider, MainProvider.openai);
    expect(s.claudeModel, AppSettings.defaultClaudeModel);
    expect(s.wanderDelayMinutes, 60);
  });
}
