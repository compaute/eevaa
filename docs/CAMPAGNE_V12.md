# Campagne V1.1 + V1.2 (50 animations, fiabilité, expressivité) — notes partagées

Pattern : pipeline séquentiel piloté par la spec (Lots A → C), une branche `feat/campagne-v12`,
CI GitHub (tests unitaires + APK release) comme quality gate de chaque lot, 3 essais de
correction max par lot, passe de nettoyage finale.

## Progression
- [x] Lot A — routeur local d'expressivité, ton unifié (protocole + ALERT), réglages intensité /
      taquin / discret (paramètres, menu rapide, voix)
- [x] Lot B — cadence / batterie (PowerProfile, pause écran éteint), pass-through tactile (fenêtre
      limitée au noyau), onde radar et onde d'échec du scan
- [x] Lot C — catalogue des 50 animations (AnimationDirector), bord caché (EdgeLife), plein écran
      (FullScreenFx/View), fermeture, repli rapide documenté
- [x] Nettoyage (code mort retiré, opacité de fermeture hors de onDraw) + vérification finale

## Journal CI
- Lot A (4937779) : tests + APK OK, 1er essai.
- Lot B (0998a85) : tests + APK OK, 1er essai.

- Lot C (4fda590) : tests + APK OK, 1er essai.

## Scénarios de test sur le téléphone (avec « Afficher les numéros des animations actives »)
| N° | Comment la voir |
|---|---|
| 1, 2, 10 | bulle au repos |
| 3 | lancer la bulle |
| 4, 5, 8 | dire « Bulle » puis parler fort / doucement |
| 6, 7, 14 | poser une question de code (Claude) |
| 9, 15, 16, 27 | Mode Promenade, attendre ; pause près d'un bord |
| 11 | la taquiner ; 12 : la féliciter ; 13 : question sans réponse |
| 17 | « reste en haut à droite » ; 18 : « écrase-toi en haut » |
| 19, 37, 38, 39, 45 | « analyse l'écran » |
| 20, 34, 48 | couper le réseau puis poser une question |
| 21, 28, 35 | « cache-toi à droite », attendre (sommeil après 3 min) |
| 22, 26 | repliée : dire « Bulle » / parler à côté |
| 23, 24 | repliée : attendre 25 à 60 s (coup d'œil en douce) |
| 25, 32 | repliée : toucher puis tirer la bordure |
| 29 | repliée : dire « Bulle » puis se taire ; 30 : question sans réponse en étant repliée |
| 31 | lâcher la bulle contre un bord |
| 33 | repliée, menu « Saisie texte » → question de code (réponse longue de Claude) |
| 36, 40–44, 49 | « plein écran », parler, attendre la réponse (code pour 44) |
| 46, 47 | en plein écran : « reste en haut à gauche » / « cache-toi à droite » |
| 50 | menu « Quitter » |
