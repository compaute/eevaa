# Bulle de Pixel – V1 Android (Flutter)

Assistant IA en forme de tas de pixels liquide (violet / vert néon / orange) :
un amas de métaballes pixelisées qui s'étire, se déforme, lâche des gouttelettes
et réagit à la voix.
Elle flotte par-dessus les autres applis, se replie sur le bord, s'active au
toucher ou à la voix, répond via OpenAI ou Gemini et délègue le code et les
analyses lourdes à Claude.

## Lancer le projet

Prérequis : Flutter stable (3.27 ou plus récent), Android SDK, un téléphone
Android en débogage USB (ou un émulateur).

```powershell
cd bulle_de_pixel
# Génère le dossier android/ (Gradle, MainActivity, icônes).
# Les fichiers déjà présents (lib/, test/, pubspec.yaml, AndroidManifest.xml) ne sont pas écrasés.
flutter create --project-name bulle_de_pixel --org fr.doubledammit --platforms android .
flutter pub get
flutter analyze
flutter test
flutter run
```

APK installable : `flutter build apk --release`, puis
`build\app\outputs\flutter-apk\app-release.apk`.

## Premier démarrage

1. **Paramètres** (icône en haut à droite) : clé OpenAI ou Gemini pour
   l'assistant principal, clé Anthropic pour Claude. Les clés sont chiffrées
   sur le téléphone (Android Keystore) ; aucune n'est écrite dans le code.
2. **Micro → Autoriser**.
3. **Bulle flottante → Autoriser l'affichage par-dessus**, puis **Lancer la
   bulle flottante**. Si tu refuses, la bulle reste utilisable dans l'appli.

## Utilisation

| Geste | Effet |
|---|---|
| Tap court | Démarre / arrête l'écoute (ferme la réponse si elle est affichée) |
| Appui long | Menu : Paramètres, Mode Promenade, Saisie texte, Replier, Masquer, Quitter |
| Glisser | Déplace la bulle ; relâchée, elle s'aimante au bord le plus proche |
| Glisser vers le bas | Zone de fermeture (croix) |
| Pousser contre le bord (dans l'appli) / menu « Replier » | Ne laisse qu'un halo vert sur le bord ; tap ou glissé pour la faire ressortir |

Routage : les demandes de code, débogage ou analyse longue partent
automatiquement à Claude (désactivable). Sinon, le bouton **Envoyer à Claude**
de la fenêtre de réponse renvoie la question. Les blocs de code ont un bouton
**Copier**.

## Architecture (3 couches)

```
lib/
  core/         palette, états, réglages, stockage sécurisé
  visual/       A. rendu : particules, peintre de la bulle, halo, galerie des états
  interaction/  contrôleur (drag, aimantation, repli, promenade), calque intégré, menu
  system/       B. Android : autorisation overlay, fenêtre flottante (moteur séparé)
  audio/        C. STT / TTS
  ai/           C. clients OpenAI, Gemini, Claude, routage, découpage du code
  assistant/    orchestration écoute → réflexion → réponse
  ui/           écrans et panneaux partagés (réponse, saisie, paramètres)
```

La V2 (iOS, desktop) peut réutiliser `core/`, `visual/`, `ai/`, `assistant/`
et `ui/` ; seules `system/` et `audio/` sont propres à Android.

## Mises à jour

Chaque envoi sur `main` construit un APK et le publie dans les Releases
(`v1.0.N`, numéro de build N). Au lancement, l'appli compare son numéro de
build à la dernière release, télécharge l'APK et ouvre l'installeur Android
(une confirmation « Installer » reste obligatoire). Tous les APK sont signés
avec `signing/bulle.keystore`, sinon Android refuserait la mise à jour.

## Limites connues de la V1

- **Repli sur le bord en mode flottant** : Android empêche une fenêtre flottante
  de sortir de l'écran. Le repli y est donc fait en réduisant la fenêtre à une
  bande lumineuse, via le menu « Replier sur le bord ». Dans l'application, la
  bulle se replie aussi quand on la pousse contre le bord.
- **Promenade en mode flottant** : la bulle longe verticalement le bord où elle
  est aimantée. Dans l'application, elle se promène sur tout l'écran avec une
  traînée de pixels.
- **Batterie** : si Android coupe la bulle en arrière-plan, mets l'appli en
  « Sans restriction » (Paramètres > Applications > Bulle de Pixel > Batterie).
