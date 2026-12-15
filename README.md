# Bulle de Pixel

Compagnon IA Android : une masse de fluide visqueux (violet profond et métal sombre,
reflets vert néon et orange) qui flotte par-dessus les autres applis, se déforme,
s'étire et se rassemble en continu, comprend des commandes de posture, analyse
l'écran ou une image et répond via OpenAI ou Gemini, avec délégation à Claude.

## Installer / mettre à jour
Chaque envoi sur `main` construit l'APK et le publie dans les
[Releases](https://github.com/compaute/eevaa/releases). L'appli vérifie la
dernière release à chaque ouverture, télécharge l'APK et ouvre l'installeur
(confirmation « Installer » obligatoire sous Android). La version installée est
affichée en haut de l'écran principal et dans le menu de la bulle.

## Utilisation
| Geste / phrase | Effet |
|---|---|
| Tap court | Écoute / arrêt (ferme la réponse si affichée) |
| Appui long | Menu : paramètres, promenade, saisie, capture d'écran, image, replier, écraser, masquer, quitter |
| Glisser | Déplace ; relâché, s'aimante au bord ou au coin le plus proche |
| Pousser contre un bord | Se replie : goutte aplatie contre le bord, liseré vert qui respire ; tap pour ressortir |
| Glisser en bas au centre | Ferme la bulle |
| « reste statique en haut à droite » | Coin fixe, sans promenade |
| « écrase-toi en haut » | Nappe liquide collée en haut sur toute la largeur, crête et reflet vert néon |
| « promène-toi » / « reviens au centre » / « cache-toi sur le bord » | Postures |
| « analyse l'écran », « traduis ce qu'il y a à l'écran » | Capture + bordures de scan aux coins + analyse |
| « analyse une image » | Import depuis la galerie + analyse |
| « réveille-moi à 7 h », « minuteur de 10 minutes », « rappelle-moi de … dans 20 minutes » | Réveil / minuteur réglés directement |
| « appelle maman », « envoie un message à Paul disant … » | Appel ou SMS pré-rempli (contacts autorisés) |
| « météo à Lyon demain », « quelle heure est-il », « batterie » | Réponse locale (météo Open-Meteo, gratuite) |
| « allume la lampe », « monte le son », « mets de la musique », « emmène-moi à la gare » | Actions du téléphone |
| « note que … », « ajoute du lait à la liste de courses » | Notes et liste gardées sur le téléphone |

Toute autre phrase part à l'assistant principal ; code, débogage et analyses
longues partent à Claude (routage automatique ou bouton « Envoyer à Claude »).
Les réponses d'analyse d'image proposent « Rechercher » (recherche web) et
« Recherche par image » (partage vers Google Lens ou une autre appli).

## Limites Android (documentées)
- **Capture d'écran** : MediaProjection, accord de l'utilisateur à chaque
  capture (Android 14+), service de type `mediaProjection`. La bulle se cache
  pendant la prise. En mode intégré (sans overlay), seul l'import d'image est possible.
- **Recherche par image** : pas d'API publique Google Lens ; l'image est partagée
  vers l'appli choisie (Google/Lens), et la vision propose une requête web.
- **Micro en arrière-plan** : le service déclare le type `microphone` quand
  l'autorisation est accordée ; certaines surcouches Android peuvent quand même
  bloquer la reconnaissance vocale hors de l'appli : la saisie texte reste disponible.
- **Repli sur le bord** : la fenêtre se réduit à une bande de 24 dp.
  Appelée repliée, seule une petite tête (84×120 dp) sort du bord pour écouter.
- **Agglutination sur l'écran** : la capture ne donne que des pixels, pas la position
  des éléments des autres applis ; la zone d'intérêt est estimée par l'IA (ligne
  `ZONE:`), sinon les gouttelettes convergent autour de la bulle. Pas de service
  d'accessibilité (autorisation trop intrusive). Détails dans `PLAN.md`.

## Voix et personnalité
- Après une réponse à une question posée à la voix, Bulle reste à l'écoute : enchaîne
  directement, ou dis « merci » / ne dis rien pour qu'elle se range.
- Écoute hors ligne (Vosk) : micro ouvert en continu sans bip ni coupure, mot « Bulle »
  reconnu sur le téléphone ; questions transcrites hors ligne (ou par Mistral avec une clé).
- Voix neuronale gratuite hors ligne (Supertonic 3) par défaut, 10 voix ; Mistral ou Gemini
  au choix ; repli automatique sur la voix Android.
- Modèles hors ligne (41 Mo + 129 Mo) téléchargés une fois, automatiquement en Wi-Fi.
- Personnalité au choix dans les paramètres (Espiègle et chaleureuse par défaut) + traits libres.

## Rendu
Rendu liquide pur (`fluid/`) : la silhouette est la courbe d'un champ de métaballes,
extraite par « marching squares » et lissée en courbes de Bézier — aucune grille ni
pixel carré visible. Corps en dégradé violet, liseré et reflets vert néon / orange / rouge
selon l'état, yeux vectoriels, gouttelettes en larmes. Détails dans `PLAN.md`
(section « Rendu liquide pur »).

## Développement
```
gradle testDebugUnitTest   # tests JVM (fluide, postures, parseur, IA, mise à jour)
gradle assembleRelease     # APK signé : app/build/outputs/apk/release/app-release.apk
```
Le workflow `.github/workflows/build.yml` fait les deux et publie la release.
