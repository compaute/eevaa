import 'package:flutter/foundation.dart';

import '../ai/ai_client.dart';
import '../ai/ai_router.dart';
import '../ai/message_parser.dart';
import '../ai/providers.dart';
import '../audio/voice_service.dart';
import '../core/app_settings.dart';
import '../core/bubble_mode.dart';
import '../core/settings_repository.dart';
import '../interaction/bubble_controller.dart';

/// Réponse affichée dans la fenêtre de dialogue.
class AssistantReply {
  const AssistantReply({
    required this.text,
    required this.question,
    required this.source,
    this.isError = false,
  });

  final String text;
  final String question;

  /// "OpenAI", "Gemini", "Claude" ou "Bulle" (messages internes).
  final String source;
  final bool isError;

  bool get fromClaude => source == 'Claude';
  List<ReplySegment> get segments => MessageParser.parse(text);
}

/// Fabrique des clients IA (remplaçable dans les tests).
typedef AiClientFactory = AiClient Function(AiTarget target, AppSettings settings, ApiKeys keys);

AiClient defaultClientFactory(AiTarget target, AppSettings s, ApiKeys k) => switch (target) {
      AiTarget.claude => ClaudeClient(apiKey: k.anthropic, model: s.claudeModel),
      AiTarget.main => s.mainProvider == MainProvider.openai
          ? OpenAiClient(apiKey: k.openAi, model: s.openAiModel)
          : GeminiClient(apiKey: k.gemini, model: s.geminiModel),
    };

/// Orchestre un échange : écoute → réflexion (routage / délégation) → réponse.
/// Pilote les états visuels de la bulle via [BubbleController].
class AssistantSession extends ChangeNotifier {
  AssistantSession({
    required this.bubble,
    required this.repository,
    required this.voice,
    AiClientFactory? clientFactory,
    this.maxHistoryTurns = 10,
  }) : _clientFactory = clientFactory ?? defaultClientFactory;

  final BubbleController bubble;
  final SettingsRepository repository;
  final VoiceIO voice;
  final AiClientFactory _clientFactory;
  final int maxHistoryTurns;

  final List<ChatTurn> _history = [];
  AppSettings _settings = const AppSettings();
  ApiKeys _keys = const ApiKeys();
  AssistantReply? _reply;
  String _transcript = '';
  bool _busy = false;
  int _requestId = 0;

  AppSettings get settings => _settings;
  ApiKeys get keys => _keys;
  AssistantReply? get reply => _reply;

  /// Transcription partielle pendant l'écoute.
  String get transcript => _transcript;
  bool get isBusy => _busy;

  /// Recharge réglages et clés (ils peuvent avoir changé dans l'autre moteur Flutter).
  Future<void> reloadSettings() async {
    _settings = await repository.loadSettings();
    _keys = await repository.loadKeys();
    bubble.configure(
      wanderingEnabled: _settings.wanderingEnabled,
      wanderDelay: Duration(minutes: _settings.wanderDelayMinutes),
    );
    notifyListeners();
  }

  Future<void> setWandering(bool enabled) async {
    _settings = _settings.copyWith(wanderingEnabled: enabled);
    await repository.saveSettings(_settings);
    bubble.configure(wanderingEnabled: enabled);
    notifyListeners();
  }

  /// Tap court : démarre ou arrête la commande vocale.
  Future<void> toggleVoice() async {
    if (voice.isListening) {
      await voice.stopListening();
      return;
    }
    if (_busy) return;
    await voice.stopSpeaking();
    await reloadSettings();
    if (!_settings.micEnabled) {
      _showLocalMessage('Micro désactivé dans les paramètres. Utilise la saisie texte (appui long).');
      return;
    }
    _reply = null;
    _transcript = '';
    bubble.startListening();
    notifyListeners();

    var finalHandled = false;
    await voice.listen(
      localeId: _settings.speechLocale,
      onLevel: bubble.setAudioLevel,
      onResult: (text, isFinal) {
        _transcript = text;
        notifyListeners();
        if (isFinal && !finalHandled) {
          finalHandled = true;
          if (text.trim().isEmpty) {
            bubble.finishInteraction();
          } else {
            ask(text);
          }
        }
      },
      onDone: () {
        if (!finalHandled) {
          finalHandled = true;
          if (_transcript.trim().isNotEmpty) {
            ask(_transcript);
          } else if (bubble.mode == BubbleMode.listening) {
            bubble.finishInteraction();
            notifyListeners();
          }
        }
      },
      onError: (message) {
        if (!finalHandled) {
          finalHandled = true;
          _showLocalMessage(message, isError: true);
        }
      },
    );
  }

  /// Envoie une question (voix ou clavier). `forceClaude` = bouton "Envoyer à Claude".
  Future<void> ask(String question, {bool forceClaude = false}) async {
    final q = question.trim();
    if (q.isEmpty) return;
    if (voice.isListening) await voice.stopListening();
    await voice.stopSpeaking();
    await reloadSettings();

    final decision = AiRouter.decide(text: q, settings: _settings, keys: _keys, forceClaude: forceClaude);
    if (decision.target == null) {
      _showLocalMessage(decision.problem!, question: q, isError: true);
      return;
    }
    final target = decision.target!;
    final requestId = ++_requestId;
    _busy = true;
    _transcript = q;
    _reply = null;
    bubble.startThinking(heavy: target == AiTarget.claude);
    notifyListeners();

    final client = _clientFactory(target, _settings, _keys);
    final turns = [..._history, ChatTurn(ChatRole.user, q)];
    try {
      final answer = await client.complete(
        system: target == AiTarget.claude ? Prompts.claude : Prompts.main,
        history: turns,
      );
      if (requestId != _requestId) return;
      _history
        ..add(ChatTurn(ChatRole.user, q))
        ..add(ChatTurn(ChatRole.assistant, answer));
      if (_history.length > maxHistoryTurns * 2) {
        _history.removeRange(0, _history.length - maxHistoryTurns * 2);
      }
      _reply = AssistantReply(text: answer, question: q, source: client.providerLabel);
      _busy = false;
      bubble.startSpeaking();
      notifyListeners();
      if (_settings.ttsEnabled) {
        await voice.speak(MessageParser.speakable(answer), localeId: _settings.speechLocale);
      }
    } on AiException catch (e) {
      if (requestId != _requestId) return;
      _busy = false;
      _reply = AssistantReply(text: '${client.providerLabel} : $e', question: q, source: client.providerLabel, isError: true);
      bubble.showError();
      notifyListeners();
    } catch (e) {
      if (requestId != _requestId) return;
      _busy = false;
      _reply = AssistantReply(text: 'Erreur inattendue : $e', question: q, source: client.providerLabel, isError: true);
      bubble.showError();
      notifyListeners();
    }
  }

  /// Renvoie la dernière question à Claude.
  Future<void> sendLastToClaude() async {
    final q = _reply?.question;
    if (q != null && q.isNotEmpty) await ask(q, forceClaude: true);
  }

  /// Relit la réponse à voix haute.
  Future<void> readAloud() async {
    final r = _reply;
    if (r == null) return;
    await voice.stopSpeaking();
    await voice.speak(MessageParser.speakable(r.text), localeId: _settings.speechLocale);
  }

  /// Ferme la fenêtre de réponse et annule la requête en cours.
  Future<void> dismiss() async {
    _requestId++;
    _busy = false;
    _reply = null;
    _transcript = '';
    if (voice.isListening) await voice.stopListening();
    await voice.stopSpeaking();
    bubble.finishInteraction();
    notifyListeners();
  }

  void _showLocalMessage(String text, {String question = '', bool isError = false}) {
    _busy = false;
    _reply = AssistantReply(text: text, question: question, source: 'Bulle', isError: isError);
    if (isError) {
      bubble.showError();
    } else {
      bubble.startSpeaking();
    }
    notifyListeners();
  }
}
