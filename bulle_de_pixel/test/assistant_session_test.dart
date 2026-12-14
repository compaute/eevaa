import 'package:bulle_de_pixel/ai/ai_client.dart';
import 'package:bulle_de_pixel/ai/ai_router.dart';
import 'package:bulle_de_pixel/ai/message_parser.dart';
import 'package:bulle_de_pixel/assistant/assistant_session.dart';
import 'package:bulle_de_pixel/audio/voice_service.dart';
import 'package:bulle_de_pixel/core/app_settings.dart';
import 'package:bulle_de_pixel/core/bubble_mode.dart';
import 'package:bulle_de_pixel/core/settings_repository.dart';
import 'package:bulle_de_pixel/interaction/bubble_controller.dart';
import 'package:flutter/painting.dart';
import 'package:flutter_test/flutter_test.dart';

class FakeRepo extends SettingsRepository {
  FakeRepo(this.settings, this.keys);

  AppSettings settings;
  ApiKeys keys;

  @override
  Future<AppSettings> loadSettings() async => settings;
  @override
  Future<void> saveSettings(AppSettings s) async {
    settings = s;
  }
  @override
  Future<ApiKeys> loadKeys() async => keys;
  @override
  Future<void> saveKeys(ApiKeys k) async {
    keys = k;
  }
}

class FakeVoice implements VoiceIO {
  bool listening = false;
  final spoken = <String>[];
  void Function(String, bool)? onResult;
  void Function(double)? onLevel;
  void Function()? onDone;

  @override
  bool get isListening => listening;
  @override
  Future<bool> init() async => true;
  @override
  Future<void> listen({
    required String localeId,
    required void Function(String text, bool isFinal) onResult,
    required void Function(double level) onLevel,
    required void Function() onDone,
    required void Function(String message) onError,
  }) async {
    listening = true;
    this.onResult = onResult;
    this.onLevel = onLevel;
    this.onDone = onDone;
  }

  @override
  Future<void> stopListening() async {
    listening = false;
  }
  @override
  Future<void> speak(String text, {required String localeId}) async {
    spoken.add(text);
  }
  @override
  Future<void> stopSpeaking() async {}
}

class FakeClient implements AiClient {
  FakeClient(this.providerLabel, this.answer, {this.error});

  @override
  final String providerLabel;
  final String answer;
  final AiException? error;
  final calls = <List<ChatTurn>>[];

  @override
  Future<String> complete({required String system, required List<ChatTurn> history}) async {
    calls.add(history);
    if (error != null) throw error!;
    return answer;
  }
}

void main() {
  late BubbleController bubble;
  late FakeRepo repo;
  late FakeVoice voice;
  late List<AiTarget> targets;
  late FakeClient mainClient;
  late FakeClient claudeClient;

  AssistantSession build() => AssistantSession(
        bubble: bubble,
        repository: repo,
        voice: voice,
        clientFactory: (target, s, k) {
          targets.add(target);
          return target == AiTarget.claude ? claudeClient : mainClient;
        },
      );

  setUp(() {
    bubble = BubbleController()..setArea(const Size(400, 800));
    repo = FakeRepo(const AppSettings(), const ApiKeys(openAi: 'sk', anthropic: 'ant'));
    voice = FakeVoice();
    targets = [];
    mainClient = FakeClient('OpenAI', 'Il fait beau.');
    claudeClient = FakeClient('Claude', 'Voici le code :\n```dart\nvoid main() {}\n```');
  });

  test('question courante : réflexion puis réponse de l’assistant principal', () async {
    final s = build();
    await s.ask('Quel temps fait-il ?');
    expect(targets, [AiTarget.main]);
    expect(s.reply!.text, 'Il fait beau.');
    expect(s.reply!.source, 'OpenAI');
    expect(bubble.mode, BubbleMode.speaking);
    expect(s.isBusy, isFalse);
  });

  test('demande de code : délégation automatique à Claude, code détecté', () async {
    final s = build();
    await s.ask('Écris une fonction Dart');
    expect(targets, [AiTarget.claude]);
    expect(s.reply!.fromClaude, isTrue);
    expect(s.reply!.segments, hasLength(2));
    expect(s.reply!.segments.last, isA<CodeSegment>());
  });

  test('"Envoyer à Claude" renvoie la dernière question', () async {
    final s = build();
    await s.ask('Explique la photosynthèse');
    await s.sendLastToClaude();
    expect(targets, [AiTarget.main, AiTarget.claude]);
    expect(claudeClient.calls.single.last.text, 'Explique la photosynthèse');
  });

  test('l’historique est transmis au tour suivant', () async {
    final s = build();
    await s.ask('Bonjour');
    await s.ask('Et demain ?');
    expect(mainClient.calls.last.map((t) => t.text), ['Bonjour', 'Il fait beau.', 'Et demain ?']);
  });

  test('erreur du fournisseur : réponse en erreur et bulle en rouge', () async {
    mainClient = FakeClient('OpenAI', '', error: const AiException('Clé API refusée.', statusCode: 401));
    final s = build();
    await s.ask('Bonjour');
    expect(s.reply!.isError, isTrue);
    expect(s.reply!.text, contains('Clé API refusée'));
    expect(bubble.visuals.heat, 1);
  });

  test('sans clé : message d’aide, aucun appel réseau', () async {
    repo.keys = const ApiKeys();
    final s = build();
    await s.ask('Bonjour');
    expect(targets, isEmpty);
    expect(s.reply!.isError, isTrue);
  });

  test('commande vocale : écoute → transcription → réponse lue si TTS actif', () async {
    repo.settings = const AppSettings(ttsEnabled: true);
    final s = build();
    await s.toggleVoice();
    expect(bubble.mode, BubbleMode.listening);

    voice.onLevel!(0.8);
    expect(bubble.visuals.audioLevel, greaterThan(0));

    voice.onResult!('quelle heure est-il', false);
    expect(s.transcript, 'quelle heure est-il');
    voice.onResult!('quelle heure est-il', true);
    await pumpEventQueue();

    expect(s.reply!.text, 'Il fait beau.');
    expect(voice.spoken.single, 'Il fait beau.');
  });

  test('silence : la bulle revient au repos sans requête', () async {
    final s = build();
    await s.toggleVoice();
    voice.onDone!();
    await pumpEventQueue();
    expect(targets, isEmpty);
    expect(bubble.mode, BubbleMode.idle);
  });

  test('micro désactivé : propose la saisie texte', () async {
    repo.settings = const AppSettings(micEnabled: false);
    final s = build();
    await s.toggleVoice();
    expect(voice.listening, isFalse);
    expect(s.reply!.text, contains('saisie texte'));
  });

  test('fermer la réponse remet la bulle au repos', () async {
    final s = build();
    await s.ask('Bonjour');
    await s.dismiss();
    expect(s.reply, isNull);
    expect(bubble.mode, BubbleMode.idle);
  });
}
