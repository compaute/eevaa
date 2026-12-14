# Suivi d'avancement – Bulle de Pixel V1 (Android / Flutter)

Fichier de suivi persistant entre les itérations (pattern « Sequential
Pipeline + De-Sloppify » du skill autonomous-loops, ce fichier jouant le rôle
de `SHARED_TASK_NOTES.md`). Source de vérité : `SPEC.txt`.

## Garde-fous
- 3 itérations maximum par quality gate ; au-delà, blocage documenté ici.
- Gate automatique à chaque étape (`gate.js`) : analyse syntaxique Dart
  (tree-sitter), imports locaux résolus, paquets déclarés dans `pubspec.yaml`,
  aucun TODO / placeholder.
- APIs des plugins vérifiées sur leur code source (flutter_overlay_window 1.0.2,
  speech_to_text 7.x).

## Blocage documenté
- Le SDK Flutter/Dart (storage.googleapis.com) et pub.dev ne sont pas
  accessibles depuis l'environnement de génération. `flutter analyze`,
  `flutter test` et le build APK n'ont donc pas pu tourner ici. Ce sont les
  gates finales, à lancer sur le PC (voir README).
- Le dossier `android/` est généré par `flutter create` sur le PC ; seul
  `AndroidManifest.xml` est fourni.

## Progression
- [x] Étape 1 – Socle : pubspec, 3 couches, états, réglages, stockage chiffré des clés.
      Gate 1 : OK (itération 1).
- [x] Étape 2 – Bulle de pixels : particules, peintre, halo de bord, 6 états, galerie.
      Gate 2 : OK (itération 2 ; faux positif « TODO » dans `roundToDouble` corrigé dans le gate).
- [x] Étape 3 – Drag, aimantation, repli, zone de fermeture, promenade + traînée, menu,
      overlay Android (autorisation, repli dans l'appli si refusée), manifest.
      Gate 3 : OK (itération 1).
- [x] Étape 4 – Paramètres (clés chiffrées), STT/TTS, OpenAI/Gemini, routage et
      délégation Claude, réponse avec code + Copier.
      Gate 4 : OK (itération 2 ; motif `CodeSegment()` remplacé par `CodeSegment _`).
- [x] Passe de nettoyage : code mort supprimé (`mask`, `copyWith`, `isResting`,
      `hasCode`, `resetConversation`), typage des `clamp`, remplacements regex
      `$1` → `replaceAllMapped`, attente correcte des tests asynchrones.

## Gates restant à exécuter sur le PC
1. `flutter analyze` → 0 erreur.
2. `flutter test` → 6 fichiers de tests (états visuels, particules, contrôleur,
   routage/parsing/clients HTTP, session, réglages).
3. Sur téléphone : autorisation overlay refusée puis accordée, bulle flottante,
   tap/écoute, appui long/menu, repli, promenade, réponse + Copier, Envoyer à Claude.
