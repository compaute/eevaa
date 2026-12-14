import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:ota_update/ota_update.dart';

import '../assistant/assistant_session.dart';
import '../audio/voice_service.dart';
import '../core/bubble_mode.dart';
import '../core/palette.dart';
import '../core/settings_repository.dart';
import '../interaction/bubble_controller.dart';
import '../interaction/in_app_bubble_layer.dart';
import '../interaction/options_panel.dart';
import '../system/app_updater.dart';
import '../system/overlay_bridge.dart';
import '../visual/state_gallery.dart';
import 'dialog_panel.dart';
import 'settings_screen.dart';
import 'text_input_panel.dart';

/// Écran principal : autorisations, lancement de la bulle flottante,
/// galerie des états, et bulle intégrée (repli si l'overlay est refusé).
class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key, this.overlayBridge = const OverlayBridge()});

  final OverlayBridge overlayBridge;

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> with WidgetsBindingObserver {
  final _repo = SettingsRepository();
  final _voice = VoiceService();
  final _bubble = BubbleController();
  late final _session = AssistantSession(bubble: _bubble, repository: _repo, voice: _voice);

  bool _overlayGranted = false;
  bool _overlayActive = false;
  bool _inAppVisible = true;

  final _updater = AppUpdater();
  UpdateInfo? _update;
  String? _updateMessage;
  double? _updateProgress;
  bool _updateRunning = false;

  OverlayBridge get _bridge => widget.overlayBridge;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _session.reloadSettings();
    _refreshOverlayState();
    _checkForUpdate();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _refreshOverlayState();
      _session.reloadSettings();
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _session.dispose();
    _bubble.dispose();
    super.dispose();
  }

  Future<void> _refreshOverlayState() async {
    bool granted = false;
    bool active = false;
    try {
      granted = await _bridge.isPermissionGranted();
      active = await _bridge.isActive();
    } on Exception {
      // Plateforme sans overlay (tests, desktop) : mode intégré uniquement.
    }
    if (!mounted) return;
    setState(() {
      _overlayGranted = granted;
      _overlayActive = active;
    });
  }

  void _snack(String text, {SnackBarAction? action}) {
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(text), action: action));
  }

  // ------------------------------------------------------- Mise à jour

  /// Au lancement : si une version plus récente est publiée sur GitHub,
  /// on la télécharge et on ouvre l'installeur Android.
  Future<void> _checkForUpdate() async {
    final update = await _updater.check();
    if (update == null || !mounted) return;
    _update = update;
    _startUpdate();
  }

  void _startUpdate() {
    final u = _update;
    if (u == null || _updateRunning) return;
    setState(() {
      _updateRunning = true;
      _updateProgress = 0;
      _updateMessage = 'Mise à jour ${u.tag} : téléchargement…';
    });
    _updater.install(u).listen(
      (event) {
        if (!mounted) return;
        setState(() {
          switch (event.status) {
            case OtaStatus.DOWNLOADING:
              final percent = double.tryParse(event.value ?? '') ?? 0;
              _updateProgress = percent / 100;
              _updateMessage = 'Mise à jour ${u.tag} : téléchargement ${percent.round()} %';
            case OtaStatus.INSTALLING:
              _updateRunning = false;
              _updateProgress = null;
              _updateMessage = 'Mise à jour ${u.tag} : confirme l’installation.';
            case OtaStatus.INSTALLATION_DONE:
              _updateRunning = false;
              _updateMessage = null;
            case OtaStatus.PERMISSION_NOT_GRANTED_ERROR:
              _failUpdate('Autorise Bulle de Pixel à installer des applis inconnues, puis réessaie.');
            default:
              _failUpdate('Échec de la mise à jour (${event.status.name}${event.value == null ? '' : ' : ${event.value}'}).');
          }
        });
      },
      onError: (Object e) {
        if (mounted) setState(() => _failUpdate('Échec de la mise à jour : $e'));
      },
    );
  }

  void _failUpdate(String message) {
    _updateRunning = false;
    _updateProgress = null;
    _updateMessage = message;
  }

  Widget _updateCard() => _Card(
        title: 'Mise à jour',
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(_updateMessage!, style: const TextStyle(color: Palette.textLight)),
            if (_updateProgress != null) ...[
              const SizedBox(height: 8),
              LinearProgressIndicator(value: _updateProgress, color: Palette.neonGreen),
            ],
            if (!_updateRunning) ...[
              const SizedBox(height: 8),
              Align(
                alignment: Alignment.centerRight,
                child: TextButton(onPressed: _startUpdate, child: const Text('Réessayer')),
              ),
            ],
          ],
        ),
      );

  // ------------------------------------------------------------ Overlay

  Future<void> _requestOverlay() async {
    final ok = await _bridge.requestPermission();
    await _refreshOverlayState();
    if (!mounted) return;
    _snack(ok
        ? 'Autorisation accordée : tu peux lancer la bulle flottante.'
        : 'Autorisation refusée : la bulle reste disponible dans l’application.');
  }

  Future<void> _startOverlay() async {
    // Le micro doit être autorisé depuis l'application : la fenêtre flottante
    // n'a pas d'activité pour afficher la demande.
    await _voice.init();
    if (!mounted) return;
    final size = MediaQuery.sizeOf(context);
    final dpr = MediaQuery.devicePixelRatioOf(context);
    await _session.dismiss();
    await _bridge.show(screenWidthDp: size.width, screenHeightDp: size.height, devicePixelRatio: dpr);
    await _refreshOverlayState();
    if (mounted && _overlayActive) _snack('Bulle flottante lancée. Tu peux quitter l’application.');
  }

  Future<void> _stopOverlay() async {
    await _bridge.close();
    await _refreshOverlayState();
  }

  // ------------------------------------------------------- Bulle intégrée

  void _openMenu() {
    showModalBottomSheet<void>(
      context: context,
      backgroundColor: Colors.transparent,
      builder: (ctx) => Padding(
        padding: const EdgeInsets.all(12),
        child: OptionsPanel(
          wanderingEnabled: _session.settings.wanderingEnabled,
          hideLabel: 'Masquer la bulle',
          quitLabel: 'Quitter l’application',
          actions: OptionsActions(
            onSettings: () {
              Navigator.pop(ctx);
              _openSettings();
            },
            onToggleWandering: (v) {
              Navigator.pop(ctx);
              _session.setWandering(v);
            },
            onTextInput: () {
              Navigator.pop(ctx);
              _openTextInput();
            },
            onDock: () {
              Navigator.pop(ctx);
              final c = _bubble.center.dx < _bubble.area.width / 2 ? DockSide.left : DockSide.right;
              _bubble.dock(c);
            },
            onHide: () {
              Navigator.pop(ctx);
              _hideInApp();
            },
            onQuit: () async {
              Navigator.pop(ctx);
              await _bridge.close();
              await SystemNavigator.pop();
            },
          ),
        ),
      ),
    );
  }

  void _openSettings() {
    Navigator.of(context).push(MaterialPageRoute<void>(
      builder: (_) => SettingsScreen(
        repository: _repo,
        onSaved: (_) {
          _session.reloadSettings();
          _snack('Paramètres enregistrés.');
        },
      ),
    ));
  }

  void _openTextInput() {
    showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      backgroundColor: Colors.transparent,
      builder: (ctx) => Padding(
        padding: EdgeInsets.fromLTRB(12, 12, 12, 12 + MediaQuery.viewInsetsOf(ctx).bottom),
        child: TextInputPanel(
          claudeAvailable: _session.keys.hasClaude,
          onCancel: () => Navigator.pop(ctx),
          onSend: (text, toClaude) {
            Navigator.pop(ctx);
            _session.ask(text, forceClaude: toClaude);
          },
        ),
      ),
    );
  }

  void _hideInApp() {
    _session.dismiss();
    setState(() => _inAppVisible = false);
    _snack(
      'Bulle masquée.',
      action: SnackBarAction(label: 'Afficher', onPressed: () => setState(() => _inAppVisible = true)),
    );
  }

  // --------------------------------------------------------------- Vue

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Bulle de Pixel'),
        actions: [
          IconButton(tooltip: 'Paramètres', icon: const Icon(Icons.settings), onPressed: _openSettings),
        ],
      ),
      body: Stack(
        children: [
          ListView(
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 120),
            children: [
              if (_updateMessage != null) _updateCard(),
              _overlayCard(),
              _micCard(),
              _batteryCard(),
              const _Card(title: 'Galerie des états', child: StateGallery()),
            ],
          ),
          if (_inAppVisible && !_overlayActive)
            Positioned.fill(
              child: ListenableBuilder(
                listenable: _session,
                builder: (context, _) {
                  final reply = _session.reply;
                  return InAppBubbleLayer(
                    controller: _bubble,
                    onTap: _session.toggleVoice,
                    onLongPress: _openMenu,
                    onClose: _hideInApp,
                    dialog: reply == null
                        ? null
                        : DialogPanel(
                            reply: reply,
                            canSendToClaude: _session.keys.hasClaude,
                            onSendToClaude: _session.sendLastToClaude,
                            onReadAloud: _session.readAloud,
                            onClose: _session.dismiss,
                          ),
                  );
                },
              ),
            ),
        ],
      ),
      floatingActionButton: !_inAppVisible && !_overlayActive
          ? FloatingActionButton.extended(
              onPressed: () => setState(() => _inAppVisible = true),
              icon: const Icon(Icons.bubble_chart),
              label: const Text('Afficher la bulle'),
            )
          : null,
    );
  }

  Widget _overlayCard() {
    final String status;
    if (_overlayActive) {
      status = 'Bulle flottante active par-dessus les autres applications.';
    } else if (_overlayGranted) {
      status = 'Autorisation accordée. La bulle est pour l’instant intégrée à l’application.';
    } else {
      status = 'Sans l’autorisation "Afficher par-dessus d’autres applis", '
          'la bulle reste utilisable dans cette application.';
    }
    return _Card(
      title: 'Bulle flottante',
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(status, style: const TextStyle(color: Palette.textLight)),
          const SizedBox(height: 10),
          if (!_overlayGranted)
            FilledButton.icon(
              onPressed: _requestOverlay,
              icon: const Icon(Icons.layers),
              label: const Text('Autoriser l’affichage par-dessus'),
            )
          else if (_overlayActive)
            OutlinedButton.icon(
              onPressed: _stopOverlay,
              icon: const Icon(Icons.stop_circle_outlined),
              label: const Text('Arrêter la bulle flottante'),
            )
          else
            FilledButton.icon(
              onPressed: _startOverlay,
              icon: const Icon(Icons.bubble_chart),
              label: const Text('Lancer la bulle flottante'),
            ),
        ],
      ),
    );
  }

  Widget _micCard() => _Card(
        title: 'Micro',
        child: Row(
          children: [
            const Expanded(
              child: Text(
                'Tap court sur la bulle pour parler, appui long pour le menu.',
                style: TextStyle(color: Palette.textLight),
              ),
            ),
            TextButton(
              onPressed: () async {
                final ok = await _voice.init();
                if (mounted) _snack(ok ? 'Micro prêt.' : 'Micro refusé ou reconnaissance vocale absente.');
              },
              child: const Text('Autoriser'),
            ),
          ],
        ),
      );

  Widget _batteryCard() => const _Card(
        title: 'Batterie et service',
        child: Text(
          'La bulle flottante tourne dans un service au premier plan (notification "Bulle de Pixel active"). '
          'Si Android la ferme en arrière-plan : Paramètres > Applications > Bulle de Pixel > Batterie > '
          '"Sans restriction". Sur Android 13 et plus, autorise les notifications pour voir celle du service.',
          style: TextStyle(color: Colors.white70, fontSize: 13),
        ),
      );
}

class _Card extends StatelessWidget {
  const _Card({required this.title, required this.child});

  final String title;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    return Card(
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(14),
        side: const BorderSide(color: Palette.violetDark),
      ),
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(title, style: const TextStyle(color: Palette.neonGreen, fontWeight: FontWeight.bold, fontSize: 16)),
            const SizedBox(height: 8),
            child,
          ],
        ),
      ),
    );
  }
}
