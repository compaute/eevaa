import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'app_settings.dart';

/// Lecture / écriture des réglages et des clés API.
///
/// L'overlay tourne dans un moteur Flutter séparé : on relit donc toujours
/// le stockage (reload) plutôt que de garder un cache en mémoire.
class SettingsRepository {
  SettingsRepository({FlutterSecureStorage? secure})
      : _secure = secure ??
            const FlutterSecureStorage(aOptions: AndroidOptions(encryptedSharedPreferences: true));

  final FlutterSecureStorage _secure;

  static const _prefix = 'bulle.';
  static const _kOpenAi = 'key.openai';
  static const _kGemini = 'key.gemini';
  static const _kAnthropic = 'key.anthropic';

  Future<AppSettings> loadSettings() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.reload();
    final map = <String, Object?>{
      for (final k in prefs.getKeys().where((k) => k.startsWith(_prefix)))
        k.substring(_prefix.length): prefs.get(k),
    };
    return AppSettings.fromMap(map);
  }

  Future<void> saveSettings(AppSettings s) async {
    final prefs = await SharedPreferences.getInstance();
    for (final e in s.toMap().entries) {
      final key = '$_prefix${e.key}';
      final v = e.value;
      if (v is bool) {
        await prefs.setBool(key, v);
      } else if (v is int) {
        await prefs.setInt(key, v);
      } else {
        await prefs.setString(key, v.toString());
      }
    }
  }

  Future<ApiKeys> loadKeys() async => ApiKeys(
        openAi: await _secure.read(key: _kOpenAi) ?? '',
        gemini: await _secure.read(key: _kGemini) ?? '',
        anthropic: await _secure.read(key: _kAnthropic) ?? '',
      );

  Future<void> saveKeys(ApiKeys keys) async {
    await _write(_kOpenAi, keys.openAi);
    await _write(_kGemini, keys.gemini);
    await _write(_kAnthropic, keys.anthropic);
  }

  Future<void> _write(String key, String value) async {
    final v = value.trim();
    if (v.isEmpty) {
      await _secure.delete(key: key);
    } else {
      await _secure.write(key: key, value: v);
    }
  }
}
