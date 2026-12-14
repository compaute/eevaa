# PLAN – Bulle de Pixel V1 (Android natif Kotlin)

Fichier de suivi persistant de la boucle (skill autonomous-loops, pattern
« Continuous PR loop » + passes de nettoyage). Source de vérité : la spec
« SPECIFICATION PILOTE … (V1 ANDROID / GITHUB) ».

## Stack retenue (sans Flutter)
- Kotlin, Android natif, Views + Canvas (aucun framework UI tiers).
- Dépendances : `androidx.core` (FileProvider, ServiceCompat) ; tests : JUnit + org.json.
- Overlay : service au premier plan + `WindowManager` (TYPE_APPLICATION_OVERLAY).
- Build : Gradle 8.11 / AGP 8.7 / Kotlin 2.1 sur GitHub Actions ; APK signé avec
  `signing/bulle.keystore`, publié dans les Releases (`v1.0.N`, versionCode N).
- Même `applicationId` que l'ancienne version Flutter : la mise à jour s'installe par-dessus.

## Garde-fous
- Gate de chaque étape = workflow GitHub : `testDebugUnitTest` puis `assembleRelease`.
- 3 itérations de correction CI maximum par étape ; au-delà, blocage documenté ici.
- Aucun TODO / placeholder ; clés API jamais dans le code (Android Keystore).

## Architecture (3 couches)
- A. Moteur visuel `fluid/` : `FluidSwarm` (métaballes pixelisées, lancement, écoute,
  réflexion, nappe écrasée), `SwarmRenderer`, `BubbleView`, `ScanCornersView`.
- B. Système `system/` : `OverlayService`, `CompanionController` (postures, drag,
  aimantation, repli, promenade), `PostureLayout`, `ScreenCapturer` (MediaProjection),
  `CaptureActivity` (accord / galerie), `Updater` (Releases GitHub).
- C. Audio, vision, IA : `audio/Voice.kt`, `ai/` (OpenAI, Gemini, Claude avec images,
  routage, prompts), `command/CommandParser` (postures et demandes visuelles en local),
  `assistant/AssistantSession`.
- UI `ui/` : `MainActivity` (version, mise à jour, autorisations, galerie, mode intégré),
  `SettingsActivity`, `Panels` (réponse + Copier, menu, saisie).

## Étapes
- [x] 1. Socle Kotlin, PLAN.md, modèles d'états/postures, parseur de commandes (+ tests)
- [x] 2. Fluide de pixels, postures (coin statique, écrasé en haut, repli), coins de scan (+ tests)
- [x] 3. Overlay natif, tactile, capture d'écran / image, mise à jour auto, version affichée (+ tests)
- [x] 4. Voix, clés chiffrées, vision et recherche par image, assistant + Claude (+ tests)
- [x] Gate CI verte et APK publié (voir journal ci-dessous)

## Journal CI
- Build 7 (b23b0d4) : tests unitaires OK, `assembleRelease` OK, release v1.0.7
  publiée (APK 1,6 Mo). Itération 1/3, aucune correction nécessaire.
  Avertissements restants : 3 dépréciations Android (statusBarColor,
  SOFT_INPUT_ADJUST_RESIZE), sans effet sur le fonctionnement.

## À vérifier sur téléphone (non testable en CI)
- Overlay : glisser, aimantation coin/bord, repli, nappe écrasée, promenade.
- Micro depuis la bulle flottante (restrictions Android en arrière-plan).
- Capture d'écran (accord MediaProjection) + bordures de scan + analyse.
- Mise à jour v1.0.6 (Flutter) → v1.0.7 (Kotlin) par-dessus : même identifiant et même clé.
