import 'dart:convert';

import 'package:bulle_de_pixel/ai/ai_client.dart';
import 'package:bulle_de_pixel/ai/ai_router.dart';
import 'package:bulle_de_pixel/ai/message_parser.dart';
import 'package:bulle_de_pixel/ai/providers.dart';
import 'package:bulle_de_pixel/core/app_settings.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';

void main() {
  group('AiRouter', () {
    const settings = AppSettings();
    const allKeys = ApiKeys(openAi: 'sk-main', anthropic: 'sk-ant');

    test('question courante → assistant principal', () {
      final d = AiRouter.decide(text: 'Quel temps fait-il à Lyon ?', settings: settings, keys: allKeys);
      expect(d.target, AiTarget.main);
    });

    test('code / débogage → Claude', () {
      for (final q in [
        'Écris une fonction Python qui trie une liste',
        'Aide-moi à déboguer cette erreur',
        'Pourquoi ma regex ne marche pas',
        'voici mon code:\nint main() {\n  return 0;\n}',
      ]) {
        expect(AiRouter.decide(text: q, settings: settings, keys: allKeys).target, AiTarget.claude, reason: q);
      }
    });

    test('routage automatique désactivé → assistant principal', () {
      final d = AiRouter.decide(
        text: 'Écris une fonction Python',
        settings: settings.copyWith(autoRouteToClaude: false),
        keys: allKeys,
      );
      expect(d.target, AiTarget.main);
    });

    test('bouton "Envoyer à Claude" sans clé Anthropic → message clair', () {
      final d = AiRouter.decide(
        text: 'bonjour',
        settings: settings,
        keys: const ApiKeys(openAi: 'sk'),
        forceClaude: true,
      );
      expect(d.target, isNull);
      expect(d.problem, contains('Anthropic'));
    });

    test('seule la clé Claude est renseignée → tout part à Claude', () {
      final d = AiRouter.decide(text: 'bonjour', settings: settings, keys: const ApiKeys(anthropic: 'k'));
      expect(d.target, AiTarget.claude);
    });

    test('aucune clé → blocage expliqué', () {
      final d = AiRouter.decide(text: 'bonjour', settings: settings, keys: const ApiKeys());
      expect(d.target, isNull);
      expect(d.problem, contains('Paramètres'));
    });
  });

  group('MessageParser', () {
    test('sépare texte et blocs de code', () {
      final s = MessageParser.parse('Voici :\n```dart\nvoid main() {}\n```\nFin.');
      expect(s, hasLength(3));
      expect((s[0] as TextSegment).text, 'Voici :');
      expect((s[1] as CodeSegment).language, 'dart');
      expect((s[1] as CodeSegment).code, 'void main() {}');
      expect((s[2] as TextSegment).text, 'Fin.');
    });

    test('bloc non refermé (réponse tronquée) affiché comme code', () {
      final s = MessageParser.parse('Début\n```js\nconsole.log(1);');
      expect(s.last, isA<CodeSegment>());
      expect((s.last as CodeSegment).code, 'console.log(1);');
    });

    test('texte lisible à voix haute sans code ni Markdown', () {
      final t = MessageParser.speakable('**Oui** voir `x` et [doc](https://a.b).\n```\ncode\n```');
      expect(t, 'Oui voir x et doc. Le code est affiché à l’écran.');
    });
  });

  group('Clients HTTP', () {
    test('OpenAI : en-têtes, corps et lecture de la réponse', () async {
      late http.Request sent;
      final client = MockClient((req) async {
        sent = req;
        return http.Response(
          jsonEncode({
            'choices': [
              {
                'message': {'content': 'Salut !'}
              }
            ]
          }),
          200,
        );
      });
      final ai = OpenAiClient(apiKey: 'sk-test', model: 'm', client: client);
      final out = await ai.complete(system: 'sys', history: const [ChatTurn(ChatRole.user, 'coucou')]);
      expect(out, 'Salut !');
      expect(sent.headers['authorization'], 'Bearer sk-test');
      final body = jsonDecode(sent.body) as Map;
      expect((body['messages'] as List).first, {'role': 'system', 'content': 'sys'});
    });

    test('Gemini : rôle "model" et clé dans l’en-tête', () async {
      late http.Request sent;
      final client = MockClient((req) async {
        sent = req;
        return http.Response.bytes(
          utf8.encode(jsonEncode({
            'candidates': [
              {
                'content': {
                  'parts': [
                    {'text': 'Réponse '},
                    {'text': 'Gemini'}
                  ]
                }
              }
            ]
          })),
          200,
        );
      });
      final ai = GeminiClient(apiKey: 'g-key', model: 'gemini-x', client: client);
      final out = await ai.complete(system: 's', history: const [
        ChatTurn(ChatRole.user, 'a'),
        ChatTurn(ChatRole.assistant, 'b'),
      ]);
      expect(out, 'Réponse Gemini');
      expect(sent.headers['x-goog-api-key'], 'g-key');
      expect(sent.url.path, endsWith('/models/gemini-x:generateContent'));
      final contents = (jsonDecode(sent.body) as Map)['contents'] as List;
      expect((contents[1] as Map)['role'], 'model');
    });

    test('Claude : version d’API, system séparé et blocs texte concaténés', () async {
      late http.Request sent;
      final client = MockClient((req) async {
        sent = req;
        return http.Response(
          jsonEncode({
            'content': [
              {'type': 'text', 'text': 'Partie 1'},
              {'type': 'text', 'text': 'Partie 2'},
            ]
          }),
          200,
        );
      });
      final ai = ClaudeClient(apiKey: 'ant', model: 'claude-x', client: client);
      final out = await ai.complete(system: 'sys', history: const [ChatTurn(ChatRole.user, 'q')]);
      expect(out, 'Partie 1\nPartie 2');
      expect(sent.headers['x-api-key'], 'ant');
      expect(sent.headers['anthropic-version'], '2023-06-01');
      final body = jsonDecode(sent.body) as Map;
      expect(body['system'], 'sys');
      expect(body['max_tokens'], 4096);
    });

    test('erreur HTTP → AiException avec le message du fournisseur', () async {
      final client = MockClient((_) async => http.Response(
            jsonEncode({
              'error': {'message': 'invalid x-api-key'}
            }),
            401,
          ));
      final ai = ClaudeClient(apiKey: 'bad', model: 'm', client: client);
      await expectLater(
        ai.complete(system: 's', history: const [ChatTurn(ChatRole.user, 'q')]),
        throwsA(isA<AiException>()
            .having((e) => e.statusCode, 'status', 401)
            .having((e) => e.message, 'message', 'invalid x-api-key')),
      );
    });
  });
}
