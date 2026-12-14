# Campagne V1.1 + V1.2 (50 animations, fiabilité, expressivité) — notes partagées

Pattern : pipeline séquentiel piloté par la spec (Lots A → C), une branche `feat/campagne-v12`,
CI GitHub (tests unitaires + APK release) comme quality gate de chaque lot, 3 essais de
correction max par lot, passe de nettoyage finale.

## Progression
- [x] Lot A — routeur local d'expressivité, ton unifié (protocole + ALERT), réglages intensité /
      taquin / discret (paramètres, menu rapide, voix)
- [x] Lot B — cadence / batterie (PowerProfile, pause écran éteint), pass-through tactile (fenêtre
      limitée au noyau), onde radar et onde d'échec du scan
- [ ] Lot C — catalogue des 50 animations, bord caché, plein écran, garde-fous GitHub
- [ ] Nettoyage + vérification finale

## Journal CI
- Lot A (4937779) : tests + APK OK, 1er essai.
