import 'dart:math' as math;
import 'dart:typed_data';

import '../core/bubble_mode.dart';

/// Familles de couleur d'un pixel (résolues en couleurs par le peintre).
enum PixelTone { coreDark, core, coreLight, energy, accent, halo, violet, orange, alert }

/// Goutte interne du fluide (métaballe).
class _Blob {
  _Blob({
    required this.anchorAngle,
    required this.anchorDist,
    required this.radius,
    required this.phase,
    required this.speed,
    this.reachAmp = 0,
  });

  final double anchorAngle;

  /// Distance d'ancrage relative au rayon du tas.
  final double anchorDist;

  /// Rayon relatif au rayon du tas.
  final double radius;
  final double phase;
  final double speed;

  /// Amplitude d'étirement / rétraction du lobe (pseudopode).
  final double reachAmp;
  double x = 0;
  double y = 0;
  double r = 0;
}

/// Pixel libre : détaché du tas, onde vocale, gerbe de lancement, vortex.
class SwarmPixel {
  SwarmPixel({
    required this.x,
    required this.y,
    required this.vx,
    required this.vy,
    required this.life,
    required this.tone,
    this.attraction = 0,
    this.swirl = 0,
    this.size = 1,
  }) : maxLife = life;

  double x;
  double y;
  double vx;
  double vy;
  double life;
  final double maxLife;
  final PixelTone tone;

  /// Force de rappel vers le centre (le pixel retourne se fondre dans le tas).
  double attraction;

  /// Composante tangentielle (vortex).
  final double swirl;
  final double size;

  double get alpha => (life / maxLife).clamp(0.0, 1.0);
}

/// Image d'une frame : positions des pixels, regroupées par couleur.
class SwarmFrame {
  SwarmFrame(this.cell);

  final double cell;
  final Map<PixelTone, List<double>> points = {for (final t in PixelTone.values) t: <double>[]};

  void add(PixelTone tone, double x, double y) => points[tone]!
    ..add(x)
    ..add(y);

  Float32List pointsOf(PixelTone tone) => Float32List.fromList(points[tone]!);

  int count(PixelTone tone) => points[tone]!.length ~/ 2;
}

/// Tas de pixels liquide : métaballes rendues sur une grille de pixels carrés,
/// plus des pixels libres qui se détachent, gravitent et se refondent.
///
/// Simulation pure (sans Flutter), coordonnées en pixels logiques centrées
/// sur le tas. Tous les paramètres d'état sont lissés : les passages
/// Lancement → Repos → Écoute → Réflexion → Réponse se font sans coupure.
class FluidSwarm {
  FluidSwarm({required this.radius, double? cell, bool intro = true, math.Random? random})
      : cell = cell ?? math.max(2.0, radius / 11),
        _rng = random ?? math.Random(),
        _introT = intro ? 0 : null {
    _blobs.add(_Blob(anchorAngle: 0, anchorDist: 0, radius: 0.40, phase: 0, speed: 1));
    // Lobes de tailles inégales et mal répartis : la masse n'est jamais ronde.
    for (var i = 0; i < 6; i++) {
      _blobs.add(_Blob(
        anchorAngle: i / 6 * math.pi * 2 + (_rng.nextDouble() - 0.5) * 0.9,
        anchorDist: 0.38 + _rng.nextDouble() * 0.3,
        radius: 0.28 + _rng.nextDouble() * 0.14,
        phase: _rng.nextDouble() * math.pi * 2,
        speed: 0.7 + _rng.nextDouble() * 0.6,
        reachAmp: 0.25,
      ));
    }
    // Gouttelettes éloignées qui se détachent puis se refondent dans la masse.
    for (var i = 0; i < 3; i++) {
      _blobs.add(_Blob(
        anchorAngle: _rng.nextDouble() * math.pi * 2,
        anchorDist: 0.78 + _rng.nextDouble() * 0.17,
        radius: 0.17 + _rng.nextDouble() * 0.07,
        phase: _rng.nextDouble() * math.pi * 2,
        speed: 0.5 + _rng.nextDouble() * 0.5,
        reachAmp: 0.45,
      ));
    }
    if (!intro) _scale = 1;
  }

  /// Rayon de repos du tas (pixels logiques).
  final double radius;

  /// Taille d'un pixel carré.
  final double cell;
  final math.Random _rng;

  static const introDuration = 1.9;

  final List<_Blob> _blobs = [];
  final List<SwarmPixel> pixels = [];

  double time = 0;
  double? _introT;

  // Paramètres lissés.
  double _scale = 0.05;
  double _spin = 0.25;
  double _agitation = 0.08;
  double _pulseAmp = 0.03;
  double _pulseFreq = 1.4;
  double _vortex = 0;
  double _level = 0;
  double _heat = 0;
  double _orange = 0;
  double _flash = 0;
  double _stretchX = 0;
  double _stretchY = 0;
  double _angle = 0;

  double _waveTimer = 0;
  double _detachTimer = 0;
  double _spiralTimer = 0;
  bool _burstDone = false;
  bool _flashDone = false;

  bool get isIntroPlaying => _introT != null;

  /// Niveau sonore lissé (attaque rapide, relâche lente).
  double get level => _level;

  /// Chauffe lissée 0..1 (vert → orange → rouge).
  double get heat => _heat;

  /// Part de pixels orange sur l'enveloppe (écoute, flash de convergence) 0..1.
  double get orangeMix => math.max(_orange, _flash);

  /// Échelle courante du tas.
  double get scale => _scale;

  void update(double dt, BubbleVisuals v) {
    if (dt <= 0) return;
    time += dt;
    _updateLevel(dt, v);
    _updateParams(dt, v);
    _updateIntro(dt);
    _updateBlobs(dt);
    _spawn(dt, v);
    _updatePixels(dt);
  }

  // ------------------------------------------------------------ Paramètres

  void _updateLevel(double dt, BubbleVisuals v) {
    final target = v.mode == BubbleMode.listening ? v.audioLevel.clamp(0.0, 1.0) : 0.0;
    final rate = target > _level ? 18.0 : 4.0;
    _level += (target - _level) * (1 - math.exp(-dt * rate));
  }

  void _updateParams(double dt, BubbleVisuals v) {
    double scale, spin, agitation, pulseAmp, pulseFreq, vortex, orange;
    switch (v.mode) {
      case BubbleMode.listening:
        scale = 1.08 + 0.3 * _level;
        spin = 0.6 + 1.2 * _level;
        agitation = 0.15 + 0.6 * _level;
        pulseAmp = 0.05 + 0.09 * _level;
        pulseFreq = 6.5;
        vortex = 0;
        orange = 0.25 + 0.5 * _level;
      case BubbleMode.thinking:
        scale = 0.95;
        spin = 1.6 + 6.5 * v.heat;
        agitation = 0.12;
        pulseAmp = 0.03;
        pulseFreq = 9;
        vortex = 1;
        orange = 0;
      case BubbleMode.speaking:
        scale = 1.05;
        spin = 0.45;
        agitation = 0.1;
        pulseAmp = 0.05;
        pulseFreq = 3.2;
        vortex = 0;
        orange = 0;
      case BubbleMode.docked:
        scale = 0.8;
        spin = 0.2;
        agitation = 0.05;
        pulseAmp = 0.03;
        pulseFreq = 1.2;
        vortex = 0;
        orange = 0;
      case BubbleMode.idle:
      case BubbleMode.wandering:
        scale = 1;
        spin = 0.25;
        agitation = 0.08;
        pulseAmp = 0.035;
        pulseFreq = 1.4;
        vortex = 0;
        orange = 0;
    }
    final k = 1 - math.exp(-dt * 5);
    if (_introT == null) _scale += (scale - _scale) * (v.mode == BubbleMode.listening ? 1 - math.exp(-dt * 14) : k);
    _spin += (spin - _spin) * k;
    _agitation += (agitation - _agitation) * k;
    _pulseAmp += (pulseAmp - _pulseAmp) * k;
    _pulseFreq += (pulseFreq - _pulseFreq) * k;
    _vortex += (vortex - _vortex) * k;
    _orange += (orange - _orange) * k;
    _heat += (v.heat - _heat) * (1 - math.exp(-dt * 4));
    _flash = math.max(0.0, _flash - dt * 2.4);

    // Étirement dans le sens du mouvement (goutte qui glisse).
    final mx = v.motionX, my = v.motionY;
    final speed = math.sqrt(mx * mx + my * my);
    final maxStretch = radius * 0.9;
    final s = speed < 1 ? 0.0 : math.min(maxStretch, speed * 0.35) / speed;
    final ks = 1 - math.exp(-dt * 6);
    _stretchX += (-mx * s - _stretchX) * ks;
    _stretchY += (-my * s - _stretchY) * ks;

    _angle += _spin * dt;
  }

  void _updateIntro(double dt) {
    final t = _introT;
    if (t == null) return;
    final nt = t + dt;
    _introT = nt >= introDuration ? null : nt;

    if (nt < 0.3) {
      // Germe : un petit point lumineux qui palpite.
      _scale = 0.06 + 0.04 * math.sin(nt * 40).abs();
    } else if (nt < 1.15) {
      _scale = 0.12;
      if (!_burstDone) {
        _burstDone = true;
        _burst();
      }
      // Les pixels de la gerbe sont rappelés de plus en plus fort.
      final pull = ((nt - 0.3) / 0.85) * 14;
      for (final p in pixels) {
        if (p.tone == PixelTone.violet || p.tone == PixelTone.energy) p.attraction = pull;
      }
    } else {
      final g = ((nt - 1.15) / 0.45).clamp(0.0, 1.0);
      _scale = 0.12 + 0.88 * _easeOutBack(g);
      if (!_flashDone && nt >= 1.45) {
        _flashDone = true;
        _flash = 1;
        _ring(count: 18, speed: 55, tone: PixelTone.orange, life: 0.45);
      }
    }
    if (_introT == null) _scale = 1;
  }

  double _easeOutBack(double x) {
    const c1 = 1.4;
    const c3 = c1 + 1;
    final u = x - 1;
    return 1 + c3 * u * u * u + c1 * u * u;
  }

  void _burst() {
    for (var i = 0; i < 72; i++) {
      final a = _rng.nextDouble() * math.pi * 2;
      final sp = radius * (1.6 + _rng.nextDouble() * 2.8);
      pixels.add(SwarmPixel(
        x: 0,
        y: 0,
        vx: math.cos(a) * sp,
        vy: math.sin(a) * sp,
        life: 1.3 + _rng.nextDouble() * 0.4,
        tone: i.isEven ? PixelTone.violet : PixelTone.energy,
        size: _rng.nextDouble() < 0.3 ? 1.4 : 1,
      ));
    }
  }

  // ---------------------------------------------------------------- Gouttes

  void _updateBlobs(double dt) {
    final rad = radius * _scale;
    final follow = 1 - math.exp(-dt * (6 + 10 * _vortex));
    final n = _blobs.length;
    for (var i = 0; i < n; i++) {
      final b = _blobs[i];
      double tx = 0, ty = 0;
      if (i > 0) {
        final wobble = _agitation * (math.sin(time * 2.3 * b.speed + b.phase) + 0.6 * math.sin(time * 5.1 + b.phase * 2));
        // Chaque lobe s'étire et se rétracte à son rythme (pseudopodes).
        final reach = 1 + b.reachAmp * math.sin(time * 0.9 * b.speed + b.phase * 1.7);
        final dist = b.anchorDist * (1 - 0.35 * _vortex) * (1 + wobble) * reach * rad;
        final a = b.anchorAngle + _angle * b.speed * (1 + _vortex) + 0.4 * math.sin(time * 0.7 * b.speed + b.phase);
        tx = math.cos(a) * dist;
        ty = math.sin(a) * dist;
      }
      // Les gouttes de queue traînent derrière le mouvement : le tas s'étire.
      final lag = i == 0 ? -0.25 : (i / (n - 1));
      tx += _stretchX * lag;
      ty += _stretchY * lag;
      b.x += (tx - b.x) * follow;
      b.y += (ty - b.y) * follow;
      final pulse = 1 + _pulseAmp * math.sin(time * _pulseFreq + b.phase);
      b.r = rad * b.radius * pulse;
    }
  }

  /// Valeur du champ de métaballes en (x, y) ; le fluide est là où elle dépasse 1.
  double field(double x, double y) {
    var f = 0.0;
    for (final b in _blobs) {
      final dx = x - b.x, dy = y - b.y;
      f += b.r * b.r / (dx * dx + dy * dy + 1e-3);
    }
    return f;
  }

  // ---------------------------------------------------------------- Pixels

  void _spawn(double dt, BubbleVisuals v) {
    if (_introT != null) return;
    final rad = radius * _scale;

    // Pixels qui se détachent du bord puis retombent dans le tas.
    _detachTimer -= dt;
    if (_detachTimer <= 0) {
      _detachTimer = v.mode == BubbleMode.listening ? 0.12 : 0.35 + _rng.nextDouble() * 0.4;
      final a = _rng.nextDouble() * math.pi * 2;
      final sp = radius * (0.5 + _rng.nextDouble() * 0.8 + _level * 1.5);
      pixels.add(SwarmPixel(
        x: math.cos(a) * rad * 0.9,
        y: math.sin(a) * rad * 0.9,
        vx: math.cos(a) * sp + math.sin(a) * sp * 0.6,
        vy: math.sin(a) * sp - math.cos(a) * sp * 0.6,
        life: 1.6,
        tone: _rng.nextDouble() < 0.25 ? PixelTone.accent : _heatTone(_rng.nextDouble()),
        attraction: 3.2,
      ));
    }

    // Écoute : ondes de pixels vert néon et orange au rythme de la voix.
    if (v.mode == BubbleMode.listening) {
      _waveTimer -= dt;
      if (_waveTimer <= 0) {
        _waveTimer = 0.42 - 0.24 * _level;
        final count = (10 + 18 * _level).round();
        _ring(count: count, speed: radius * (0.9 + 1.6 * _level), tone: PixelTone.energy, life: 0.55, start: rad);
        if (_level > 0.35) {
          _ring(count: count ~/ 2, speed: radius * (1.3 + 1.6 * _level), tone: PixelTone.orange, life: 0.45, start: rad);
        }
      }
    } else {
      _waveTimer = 0;
    }

    // Réflexion : pixels aspirés en spirale dans le vortex.
    if (_vortex > 0.5) {
      _spiralTimer -= dt;
      if (_spiralTimer <= 0) {
        _spiralTimer = 0.09 - 0.05 * _heat;
        final a = _rng.nextDouble() * math.pi * 2;
        final d = rad * (1.5 + _rng.nextDouble() * 0.4);
        pixels.add(SwarmPixel(
          x: math.cos(a) * d,
          y: math.sin(a) * d,
          vx: 0,
          vy: 0,
          life: 1.2,
          tone: _heatTone(_rng.nextDouble()),
          attraction: 2.5 + 3 * _heat,
          swirl: radius * (2.5 + 4 * _heat),
        ));
      }
    }
  }

  void _ring({required int count, required double speed, required PixelTone tone, required double life, double start = 0}) {
    final offset = _rng.nextDouble() * math.pi * 2;
    for (var i = 0; i < count; i++) {
      final a = offset + i / count * math.pi * 2;
      pixels.add(SwarmPixel(
        x: math.cos(a) * start,
        y: math.sin(a) * start,
        vx: math.cos(a) * speed,
        vy: math.sin(a) * speed,
        life: life,
        tone: tone,
      ));
    }
  }

  void _updatePixels(double dt) {
    final drag = math.exp(-dt * 2.2);
    final absorb = radius * _scale * 0.55;
    for (final p in pixels) {
      final d = math.sqrt(p.x * p.x + p.y * p.y) + 1e-3;
      if (p.attraction > 0) {
        p.vx -= p.x / d * p.attraction * radius * dt * (d / radius + 0.5);
        p.vy -= p.y / d * p.attraction * radius * dt * (d / radius + 0.5);
      }
      if (p.swirl != 0) {
        p.vx += -p.y / d * p.swirl * dt;
        p.vy += p.x / d * p.swirl * dt;
      }
      p.vx *= drag;
      p.vy *= drag;
      p.x += p.vx * dt;
      p.y += p.vy * dt;
      p.life -= dt;
      // Le pixel rappelé se refond dans le tas.
      if (p.attraction > 0 && d < absorb && p.life < p.maxLife - 0.25) p.life = 0;
    }
    pixels.removeWhere((p) => p.life <= 0);
    if (pixels.length > 260) pixels.removeRange(0, pixels.length - 260);
  }

  // ------------------------------------------------------------- Rendu

  /// Rasterise le fluide sur la grille de pixels carrés.
  /// `halfExtent` = demi-largeur de la zone dessinée (pixels logiques).
  SwarmFrame rasterize(double halfExtent) {
    final frame = SwarmFrame(cell);
    final n = (halfExtent / cell).floor();
    final slow = (time * 6).floor();
    for (var j = -n; j <= n; j++) {
      final y = j * cell;
      for (var i = -n; i <= n; i++) {
        final x = i * cell;
        final f = field(x, y);
        if (f >= 1) {
          frame.add(_insideTone(f, x, y, i, j, slow), x, y);
        } else if (f > 0.6) {
          // Halo : lueur diffuse de pixels translucides clairsemés.
          final h = _hash(i, j, slow);
          if (h < (f - 0.6) / 0.4 * 0.35) frame.add(PixelTone.halo, x, y);
        }
      }
    }
    return frame;
  }

  /// Couleur d'énergie tirée pixel par pixel selon la chauffe :
  /// vert pur, puis de plus en plus d'orange, puis de rouge (pas de teinte mélangée).
  PixelTone _heatTone(double h) {
    if (_heat < 0.5) return h < _heat * 2 ? PixelTone.orange : PixelTone.energy;
    return h < (_heat - 0.5) * 2 ? PixelTone.alert : PixelTone.orange;
  }

  PixelTone _insideTone(double f, double x, double y, int i, int j, int slow) {
    // Germe du lancement : un point lumineux.
    if (_scale < 0.3) return _hash(i, j, slow) < 0.5 ? PixelTone.energy : PixelTone.accent;
    if (f < 1.3) {
      // Enveloppe : vert néon, éclats lime, impulsions orange.
      final h = _hash(i, j, slow);
      if (h < 0.18) return _heat > 0.05 ? _heatTone(h * 5.5) : PixelTone.accent;
      if (_hash(j, i, slow + 7) < orangeMix * 0.55) return PixelTone.orange;
      return _heatTone(_hash(i + 31, j - 17, slow));
    }
    // Flux interne d'énergie qui circule dans la masse violette.
    final a = math.atan2(y, x);
    final d = math.sqrt(x * x + y * y);
    final flow = math.sin(a * 3 + d / cell * 0.9 - time * (3 + 4 * _vortex));
    if (flow > 0.93 && f < 3.5) return _heatTone(_hash(i, j, slow + 3));
    // Courant interne violet / métal sombre.
    final current = math.sin(x * 0.11 + time * 1.3) * math.cos(y * 0.13 - time * 0.9) + 0.3 * math.sin(d * 0.2 - time * 2);
    if (f > 2.6) return current > 0.35 ? PixelTone.coreLight : (current < -0.3 ? PixelTone.coreDark : PixelTone.core);
    return current > -0.1 ? PixelTone.coreLight : PixelTone.core;
  }

  static double _hash(int i, int j, int k) {
    var h = (i * 374761393 + j * 668265263 + k * 2147483647) & 0x7fffffff;
    h = ((h ^ (h >> 13)) * 1274126177) & 0x7fffffff;
    return (h & 0xffff) / 0xffff;
  }
}
