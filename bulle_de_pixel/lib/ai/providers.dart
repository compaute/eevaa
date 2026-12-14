import 'package:http/http.dart' as http;

import 'ai_client.dart';

/// Assistant principal via OpenAI (Chat Completions).
class OpenAiClient with JsonHttp implements AiClient {
  OpenAiClient({required this.apiKey, required this.model, http.Client? client, this.timeout = const Duration(seconds: 60)})
      : httpClient = client ?? http.Client();

  final String apiKey;
  final String model;
  @override
  final http.Client httpClient;
  @override
  final Duration timeout;

  @override
  String get providerLabel => 'OpenAI';

  @override
  Future<String> complete({required String system, required List<ChatTurn> history}) async {
    final json = await postJson(
      Uri.parse('https://api.openai.com/v1/chat/completions'),
      {'authorization': 'Bearer $apiKey'},
      {
        'model': model,
        'messages': [
          {'role': 'system', 'content': system},
          for (final t in history) {'role': t.role == ChatRole.user ? 'user' : 'assistant', 'content': t.text},
        ],
      },
    );
    final choices = json['choices'];
    if (choices is List && choices.isNotEmpty) {
      final content = (choices.first as Map)['message']?['content'];
      if (content is String && content.trim().isNotEmpty) return content.trim();
    }
    throw const AiException('Réponse vide d’OpenAI.');
  }
}

/// Assistant principal via Gemini (generateContent).
class GeminiClient with JsonHttp implements AiClient {
  GeminiClient({required this.apiKey, required this.model, http.Client? client, this.timeout = const Duration(seconds: 60)})
      : httpClient = client ?? http.Client();

  final String apiKey;
  final String model;
  @override
  final http.Client httpClient;
  @override
  final Duration timeout;

  @override
  String get providerLabel => 'Gemini';

  @override
  Future<String> complete({required String system, required List<ChatTurn> history}) async {
    final json = await postJson(
      Uri.parse('https://generativelanguage.googleapis.com/v1beta/models/${Uri.encodeComponent(model)}:generateContent'),
      {'x-goog-api-key': apiKey},
      {
        'systemInstruction': {
          'parts': [
            {'text': system}
          ]
        },
        'contents': [
          for (final t in history)
            {
              'role': t.role == ChatRole.user ? 'user' : 'model',
              'parts': [
                {'text': t.text}
              ],
            },
        ],
      },
    );
    final candidates = json['candidates'];
    if (candidates is List && candidates.isNotEmpty) {
      final parts = (candidates.first as Map)['content']?['parts'];
      if (parts is List) {
        final text = parts.map((p) => p is Map && p['text'] is String ? p['text'] as String : '').join().trim();
        if (text.isNotEmpty) return text;
      }
    }
    throw const AiException('Réponse vide de Gemini (contenu peut-être filtré).');
  }
}

/// Délégation des tâches complexes à Claude (Messages API).
class ClaudeClient with JsonHttp implements AiClient {
  ClaudeClient({
    required this.apiKey,
    required this.model,
    http.Client? client,
    this.maxTokens = 4096,
    this.timeout = const Duration(seconds: 120),
  }) : httpClient = client ?? http.Client();

  final String apiKey;
  final String model;
  final int maxTokens;
  @override
  final http.Client httpClient;
  @override
  final Duration timeout;

  @override
  String get providerLabel => 'Claude';

  @override
  Future<String> complete({required String system, required List<ChatTurn> history}) async {
    final json = await postJson(
      Uri.parse('https://api.anthropic.com/v1/messages'),
      {'x-api-key': apiKey, 'anthropic-version': '2023-06-01'},
      {
        'model': model,
        'max_tokens': maxTokens,
        'system': system,
        'messages': [
          for (final t in history) {'role': t.role == ChatRole.user ? 'user' : 'assistant', 'content': t.text},
        ],
      },
    );
    final content = json['content'];
    if (content is List) {
      final text = content
          .whereType<Map>()
          .where((b) => b['type'] == 'text' && b['text'] is String)
          .map((b) => b['text'] as String)
          .join('\n')
          .trim();
      if (text.isNotEmpty) return text;
    }
    throw const AiException('Réponse vide de Claude.');
  }
}
