import 'dart:convert';

import 'package:bulle_de_pixel/system/app_updater.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';

void main() {
  http.Client release(String tag, {String asset = 'app-release.apk', int status = 200}) => MockClient((req) async {
        expect(req.url.toString(), 'https://api.github.com/repos/compaute/eevaa/releases/latest');
        return http.Response(
          jsonEncode({
            'tag_name': tag,
            'assets': [
              {'name': asset, 'browser_download_url': 'https://github.com/x/$asset'}
            ],
          }),
          status,
        );
      });

  test('numéro de build lu dans le tag', () {
    expect(AppUpdater.buildFromTag('v1.0.12'), 12);
    expect(AppUpdater.buildFromTag('v1.0.1'), 1);
    expect(AppUpdater.buildFromTag('sans-numero'), isNull);
  });

  test('version publiée plus récente → mise à jour proposée', () async {
    final u = AppUpdater(client: release('v1.0.5'), installedBuild: () async => 3);
    final update = await u.check();
    expect(update!.buildNumber, 5);
    expect(update.apkUrl, 'https://github.com/x/app-release.apk');
  });

  test('déjà à jour → rien à faire', () async {
    final u = AppUpdater(client: release('v1.0.5'), installedBuild: () async => 5);
    expect(await u.check(), isNull);
  });

  test('release sans APK ou GitHub injoignable → rien à faire', () async {
    expect(await AppUpdater(client: release('v1.0.9', asset: 'notes.txt'), installedBuild: () async => 1).check(), isNull);
    expect(await AppUpdater(client: release('v1.0.9', status: 403), installedBuild: () async => 1).check(), isNull);
  });
}
