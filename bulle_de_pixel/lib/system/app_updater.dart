import 'dart:convert';

import 'package:http/http.dart' as http;
import 'package:ota_update/ota_update.dart';
import 'package:package_info_plus/package_info_plus.dart';

/// Dernière version publiée dans les Releases GitHub.
class UpdateInfo {
  const UpdateInfo({required this.buildNumber, required this.tag, required this.apkUrl});

  final int buildNumber;
  final String tag;
  final String apkUrl;
}

/// Mise à jour automatique depuis les Releases GitHub du dépôt.
///
/// Le workflow publie `v1.0.N` avec un APK dont le numéro de build vaut N :
/// on compare N au numéro de build installé.
class AppUpdater {
  AppUpdater({http.Client? client, Future<int> Function()? installedBuild})
      : _client = client ?? http.Client(),
        _installedBuild = installedBuild ?? _platformBuild;

  static const repository = 'compaute/eevaa';

  final http.Client _client;
  final Future<int> Function() _installedBuild;

  static Future<int> _platformBuild() async =>
      int.tryParse((await PackageInfo.fromPlatform()).buildNumber) ?? 0;

  /// Numéro de build contenu dans un tag ("v1.0.12" → 12).
  static int? buildFromTag(String tag) {
    final m = RegExp(r'(\d+)$').firstMatch(tag.trim());
    return m == null ? null : int.parse(m.group(1)!);
  }

  /// Renvoie la mise à jour à installer, ou null si l'appli est à jour
  /// (ou si GitHub est injoignable : on réessaiera au prochain lancement).
  Future<UpdateInfo?> check() async {
    final latest = await fetchLatest();
    if (latest == null) return null;
    return latest.buildNumber > await _installedBuild() ? latest : null;
  }

  Future<UpdateInfo?> fetchLatest() async {
    try {
      final res = await _client.get(
        Uri.parse('https://api.github.com/repos/$repository/releases/latest'),
        headers: {'accept': 'application/vnd.github+json'},
      ).timeout(const Duration(seconds: 15));
      if (res.statusCode != 200) return null;
      final json = jsonDecode(utf8.decode(res.bodyBytes));
      if (json is! Map) return null;
      final tag = json['tag_name'];
      final assets = json['assets'];
      if (tag is! String || assets is! List) return null;
      final build = buildFromTag(tag);
      final apk = assets.whereType<Map>().where((a) => '${a['name']}'.endsWith('.apk')).firstOrNull;
      final url = apk?['browser_download_url'];
      if (build == null || url is! String) return null;
      return UpdateInfo(buildNumber: build, tag: tag, apkUrl: url);
    } on Exception {
      return null;
    }
  }

  /// Télécharge l'APK puis ouvre l'installeur Android (une confirmation est requise).
  Stream<OtaEvent> install(UpdateInfo update) =>
      OtaUpdate().execute(update.apkUrl, destinationFilename: 'bulle_de_pixel_${update.buildNumber}.apk');
}
