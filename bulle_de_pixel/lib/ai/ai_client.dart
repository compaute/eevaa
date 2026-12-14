import 'dart:convert';

import 'package:http/http.dart' as http;

enum ChatRole { user, assistant }

/// Un tour de conversation.
class ChatTurn {
  const ChatTurn(this.role, this.text);

  final ChatRole role;
  final String text;
}

/// Erreur lisible renvoyée par un fournisseur d'IA.
class AiException implements Exception {
  const AiException(this.message, {this.statusCode});

  final String message;
  final int? statusCode;

  @override
  String toString() => statusCode == null ? message : '$message (HTTP $statusCode)';
}

/// Contrat commun des fournisseurs (OpenAI, Gemini, Claude).
abstract class AiClient {
  String get providerLabel;

  Future<String> complete({required String system, required List<ChatTurn> history});
}

/// Outils partagés par les clients HTTP.
mixin JsonHttp {
  http.Client get httpClient;
  Duration get timeout;

  Future<Map<String, dynamic>> postJson(Uri url, Map<String, String> headers, Map<String, Object?> body) async {
    final http.Response res;
    try {
      res = await httpClient
          .post(url, headers: {'content-type': 'application/json', ...headers}, body: jsonEncode(body))
          .timeout(timeout);
    } on Exception catch (e) {
      throw AiException('Connexion impossible : ${e.runtimeType}. Vérifie le réseau.');
    }
    Object? decoded;
    try {
      decoded = jsonDecode(utf8.decode(res.bodyBytes));
    } on FormatException {
      decoded = null;
    }
    if (res.statusCode < 200 || res.statusCode >= 300) {
      throw AiException(_errorMessage(decoded) ?? _statusHint(res.statusCode), statusCode: res.statusCode);
    }
    if (decoded is! Map<String, dynamic>) {
      throw const AiException('Réponse illisible du fournisseur.');
    }
    return decoded;
  }

  String? _errorMessage(Object? decoded) {
    if (decoded is Map) {
      final err = decoded['error'];
      if (err is Map && err['message'] is String) return err['message'] as String;
      if (err is String) return err;
    }
    return null;
  }

  String _statusHint(int code) => switch (code) {
        401 || 403 => 'Clé API refusée.',
        404 => 'Modèle introuvable : vérifie son nom dans les paramètres.',
        429 => 'Quota ou limite de débit atteint.',
        >= 500 => 'Le service du fournisseur est indisponible.',
        _ => 'Requête refusée.',
      };
}
