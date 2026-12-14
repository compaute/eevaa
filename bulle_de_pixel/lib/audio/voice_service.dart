import 'package:flutter_tts/flutter_tts.dart';
import 'package:speech_to_text/speech_recognition_result.dart';
import 'package:speech_to_text/speech_to_text.dart';

/// Contrat audio utilisé par la session (remplaçable dans les tests).
abstract class VoiceIO {
  /// Prépare la reconnaissance vocale (demande le micro si besoin).
  Future<bool> init();

  bool get isListening;

  Future<void> listen({
    required String localeId,
    required void Function(String text, bool isFinal) onResult,
    required void Function(double level) onLevel,
    required void Function() onDone,
    required void Function(String message) onError,
  });

  Future<void> stopListening();

  Future<void> speak(String text, {required String localeId});

  Future<void> stopSpeaking();
}

/// Implémentation Android : speech_to_text (STT) + flutter_tts (TTS).
class VoiceService implements VoiceIO {
  final SpeechToText _stt = SpeechToText();
  final FlutterTts _tts = FlutterTts();
  bool _ready = false;
  bool _doneNotified = false;

  void Function()? _onDone;
  void Function(String message)? _onError;

  @override
  bool get isListening => _stt.isListening;

  @override
  Future<bool> init() async {
    if (_ready) return true;
    try {
      _ready = await _stt.initialize(
        onError: (e) {
          if (e.permanent) _onError?.call(_describe(e.errorMsg));
          _notifyDone();
        },
        onStatus: (status) {
          if (status == SpeechToText.doneStatus || status == SpeechToText.notListeningStatus) _notifyDone();
        },
      );
    } catch (_) {
      _ready = false;
    }
    return _ready;
  }

  @override
  Future<void> listen({
    required String localeId,
    required void Function(String text, bool isFinal) onResult,
    required void Function(double level) onLevel,
    required void Function() onDone,
    required void Function(String message) onError,
  }) async {
    if (!await init()) {
      onError('Reconnaissance vocale indisponible : autorise le micro dans l’application.');
      return;
    }
    _onDone = onDone;
    _onError = onError;
    _doneNotified = false;
    await _stt.listen(
      onResult: (SpeechRecognitionResult r) => onResult(r.recognizedWords, r.finalResult),
      // Android renvoie un niveau RMS d'environ -2 à 10 dB : on le ramène à 0..1.
      onSoundLevelChange: (level) => onLevel(((level + 2) / 12).clamp(0.0, 1.0)),
      // ignore: deprecated_member_use
      localeId: localeId,
      // ignore: deprecated_member_use
      listenFor: const Duration(seconds: 30),
      // ignore: deprecated_member_use
      pauseFor: const Duration(seconds: 3),
      listenOptions: SpeechListenOptions(
        partialResults: true,
        cancelOnError: true,
        listenMode: ListenMode.dictation,
      ),
    );
  }

  @override
  Future<void> stopListening() => _stt.stop();

  @override
  Future<void> speak(String text, {required String localeId}) async {
    if (text.isEmpty) return;
    await _tts.setLanguage(localeId.replaceAll('_', '-'));
    await _tts.setSpeechRate(0.5);
    await _tts.speak(text);
  }

  @override
  Future<void> stopSpeaking() async {
    await _tts.stop();
  }

  void _notifyDone() {
    if (_doneNotified) return;
    _doneNotified = true;
    _onDone?.call();
  }

  String _describe(String code) => switch (code) {
        'error_no_match' || 'error_speech_timeout' => 'Je n’ai rien entendu.',
        'error_network' || 'error_network_timeout' => 'Reconnaissance vocale : réseau indisponible.',
        'error_audio' || 'error_insufficient_permissions' => 'Micro inaccessible : vérifie l’autorisation.',
        'error_busy' => 'Le micro est déjà utilisé.',
        _ => 'Erreur de reconnaissance vocale ($code).',
      };
}
