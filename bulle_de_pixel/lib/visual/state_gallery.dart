import 'dart:math' as math;

import 'package:flutter/material.dart';

import '../core/bubble_mode.dart';
import '../core/palette.dart';
import 'pixel_bubble.dart';

/// Galerie de test : les six états côte à côte, avec réglage du niveau
/// sonore (Écoute) et de la chauffe (Réflexion).
class StateGallery extends StatefulWidget {
  const StateGallery({super.key});

  @override
  State<StateGallery> createState() => _StateGalleryState();
}

class _StateGalleryState extends State<StateGallery> with SingleTickerProviderStateMixin {
  double _audio = 0.4;
  double _heat = 0.3;
  bool _simulateVoice = true;
  late final AnimationController _voice =
      AnimationController(vsync: this, duration: const Duration(seconds: 3))..repeat();

  @override
  void dispose() {
    _voice.dispose();
    super.dispose();
  }

  double get _liveAudio {
    if (!_simulateVoice) return _audio;
    final t = _voice.value * math.pi * 2;
    return (0.5 + 0.35 * math.sin(t * 3) * math.sin(t * 1.7)).clamp(0.0, 1.0);
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: _voice,
      builder: (context, _) {
        final tiles = <Widget>[
          for (final mode in BubbleMode.values)
            _Tile(
              label: mode.label,
              child: mode == BubbleMode.docked
                  ? const Align(alignment: Alignment.centerRight, child: DockHalo(side: DockSide.right))
                  : PixelBubble(
                      coreDiameter: 46,
                      visuals: BubbleVisuals(
                        mode: mode,
                        audioLevel: mode == BubbleMode.listening ? _liveAudio : 0,
                        heat: mode == BubbleMode.thinking ? _heat : 0,
                        // Promenade : glissement simulé de gauche à droite.
                        motionX: mode == BubbleMode.wandering ? 45 * math.sin(_voice.value * math.pi * 2) : 0,
                      ),
                    ),
            ),
        ];
        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Wrap(alignment: WrapAlignment.center, spacing: 8, runSpacing: 8, children: tiles),
            const SizedBox(height: 12),
            SwitchListTile(
              dense: true,
              title: const Text('Simuler une voix (Écoute)'),
              value: _simulateVoice,
              onChanged: (v) => setState(() => _simulateVoice = v),
            ),
            if (!_simulateVoice)
              _LabeledSlider(label: 'Volume voix', value: _audio, onChanged: (v) => setState(() => _audio = v)),
            _LabeledSlider(
              label: 'Chauffe réflexion',
              value: _heat,
              color: Palette.heat(_heat),
              onChanged: (v) => setState(() => _heat = v),
            ),
          ],
        );
      },
    );
  }
}

class _Tile extends StatelessWidget {
  const _Tile({required this.label, required this.child});

  final String label;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    return Container(
      width: 108,
      height: 132,
      decoration: BoxDecoration(
        color: Palette.metalDark,
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: Palette.violetDark),
      ),
      child: Column(
        children: [
          Expanded(child: Center(child: child)),
          Padding(
            padding: const EdgeInsets.only(bottom: 8),
            child: Text(label, style: const TextStyle(color: Palette.textLight, fontSize: 12)),
          ),
        ],
      ),
    );
  }
}

class _LabeledSlider extends StatelessWidget {
  const _LabeledSlider({required this.label, required this.value, required this.onChanged, this.color});

  final String label;
  final double value;
  final ValueChanged<double> onChanged;
  final Color? color;

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        SizedBox(width: 130, child: Text(label, style: const TextStyle(color: Palette.textLight))),
        Expanded(child: Slider(value: value, activeColor: color ?? Palette.neonGreen, onChanged: onChanged)),
      ],
    );
  }
}
