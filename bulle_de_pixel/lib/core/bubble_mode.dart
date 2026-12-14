/// Les six états visuels de la bulle.
enum BubbleMode {
  idle,
  wandering,
  docked,
  listening,
  thinking,
  speaking;

  String get label => switch (this) {
        BubbleMode.idle => 'Repos',
        BubbleMode.wandering => 'Promenade',
        BubbleMode.docked => 'Cachée sur le bord',
        BubbleMode.listening => 'Écoute',
        BubbleMode.thinking => 'Réflexion',
        BubbleMode.speaking => 'Réponse',
      };
}

/// Bord latéral sur lequel la bulle est repliée ou aimantée.
enum DockSide { left, right }

/// Paramètres visuels instantanés dérivés de l'état (consommés par le peintre).
class BubbleVisuals {
  const BubbleVisuals({
    required this.mode,
    this.audioLevel = 0,
    this.heat = 0,
    this.dockSide = DockSide.right,
    this.motionX = 0,
    this.motionY = 0,
  });

  final BubbleMode mode;

  /// Niveau sonore normalisé 0..1 (état Écoute).
  final double audioLevel;

  /// Chauffe 0..1 : vert -> orange -> rouge (état Réflexion / erreur).
  final double heat;

  final DockSide dockSide;

  /// Vitesse de déplacement (pixels logiques / s) : le tas s'étire dans ce sens.
  final double motionX;
  final double motionY;
}
