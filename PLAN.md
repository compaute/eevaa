# PLAN – Bulle de Pixel V1 (Android natif Kotlin)

Fichier de suivi persistant de la boucle (skill autonomous-loops, pattern
« Continuous PR loop » + passes de nettoyage). Source de vérité : la spec
« SPECIFICATION PILOTE … (V1 ANDROID / GITHUB) ».

## Stack retenue (sans Flutter)
- Kotlin, Android natif, Views + Canvas (aucun framework UI tiers).
- Dépendances : `androidx.core` (FileProvider, ServiceCompat) ; écoute hors ligne : Vosk
  (`com.alphacephei:vosk-android` + JNA) ; voix hors ligne : sherpa-onnx 1.13.8 (AAR GitHub
  téléchargé au build, empreinte SHA-256 vérifiée) ; `commons-compress` (modèle .tar.bz2) ;
  tests : JUnit + org.json. Bibliothèques natives limitées à arm64-v8a et armeabi-v7a,
  compressées dans l'APK.
- Overlay : service au premier plan + `WindowManager` (TYPE_APPLICATION_OVERLAY).
- Build : Gradle 8.11 / AGP 8.7 / Kotlin 2.1 sur GitHub Actions ; APK signé avec
  `signing/bulle.keystore`, publié dans les Releases (`v1.0.N`, versionCode N).
- Même `applicationId` que l'ancienne version Flutter : la mise à jour s'installe par-dessus.

## Garde-fous
- Gate de chaque étape = workflow GitHub : `testDebugUnitTest` puis `assembleRelease`.
- 3 itérations de correction CI maximum par étape ; au-delà, blocage documenté ici.
- Aucun TODO / placeholder ; clés API jamais dans le code (Android Keystore).

## Architecture (3 couches)
- A. Moteur visuel `fluid/` : `FluidSwarm` (champ de métaballes + gouttelettes : lancement,
  écoute, réflexion, nappe écrasée, expressions, pseudopode), `LiquidContour` (silhouette
  continue), `LiquidRenderer` (rendu liquide pur), `EyeShape` (yeux vectoriels), `DockSliver`
  (goutte de bord), `BubbleView` (tête qui dépasse), `ScanCornersView` + `Agglutination`
  (gouttelettes qui convergent sur la zone analysée), `FullScreenView` (film liquide).
- B. Système `system/` : `OverlayService`, `CompanionController` (postures, drag,
  aimantation, repli, tête qui dépasse, visite d'une zone), `WanderBrain` (promenade),
  `PostureLayout`, `ScreenCapturer` (MediaProjection),
  `CaptureActivity` (accord / galerie), `Updater` (Releases GitHub).
- C. Audio, vision, IA : `audio/Voice.kt`, `ai/` (OpenAI, Gemini, Claude avec images,
  routage, prompts), `command/CommandParser` (postures et demandes visuelles en local),
  `assistant/AssistantSession`.
- UI `ui/` : `MainActivity` (version, mise à jour, autorisations, galerie, mode intégré),
  `SettingsActivity`, `Panels` (réponse + Copier, menu, saisie).

## Étapes
- [x] 1. Socle Kotlin, PLAN.md, modèles d'états/postures, parseur de commandes (+ tests)
- [x] 2. Fluide de pixels, postures (coin statique, écrasé en haut, repli), coins de scan (+ tests)
  — rendu remplacé par le rendu liquide pur (étape 7).
- [x] 3. Overlay natif, tactile, capture d'écran / image, mise à jour auto, version affichée (+ tests)
- [x] 4. Voix, clés chiffrées, vision et recherche par image, assistant + Claude (+ tests)
- [x] Gate CI verte et APK publié (voir journal ci-dessous)
- [x] 5. Animations vivantes (branche `feat/animations-vivantes`, voir section dédiée)
- [x] 6. Fiabilité : micro continu hors ligne, voix gratuite, vraies actions (branche `feat/fiabilite`)
- [x] 7. Rendu liquide pur (branche `feat/rendu-liquide`, voir section dédiée)

## Fiabilité : micro, voix gratuite, vraies actions (branche `feat/fiabilite`)
Retour utilisateur : micro qui s'active / se désactive sans arrêt, voix Android horrible, voix IA
payante ou limitée, « la moitié des demandes impossibles ». Validation explicite du propriétaire
pour les nouvelles bibliothèques (Vosk, sherpa-onnx, commons-compress) et autorisations (réveil,
contacts ; + état du réseau pour le téléchargement en Wi-Fi seulement).

### Lot 1 — écoute continue hors ligne (`audio/OfflineListener`, `VoiceGate`, `ModelStore`)
- Un seul `AudioRecord` 16 kHz reste ouvert tant que la bulle écoute : plus de relance de la
  reconnaissance d'Android toutes les quelques secondes, plus de bip.
- `VoiceGate` : passages de voix repérés par l'énergie au-dessus du bruit de fond (le moment le
  plus calme des 3 dernières secondes), 400 ms gardées avant l'ouverture ; en silence, aucun calcul.
- Veille : grammaire Vosk réduite (« bulle », « hé / dis / ok bulle » + mots concurrents « boule »,
  « bu », « nul », « bus », « pull »). Mesuré par une sonde CI sur 18 phrases de synthèse : 8 appels
  sur 8, 0 faux réveil sur 10 phrases sans « Bulle » (la grammaire « bulle » seule faisait 3 faux
  réveils). Seuil de confiance réglable (sensibilité basse / normale / haute).
- « Bulle » trouvé → la suite de la phrase est transcrite en dictée libre (à partir de la fin du mot,
  instants Vosk) ; « Bulle » seul → l'écoute de la question démarre aussitôt, sans perte.
- Questions captées hors ligne ; avec une clé Mistral, les vraies questions (pas les ordres) sont
  retranscrites précisément par Voxtral (`MistralStt`), repli sur le texte de Vosk.
- Pendant qu'elle parle : micro ouvert mais son ignoré, 400 ms de garde à la fin (écho).
- Modèles téléchargés une fois (Wi-Fi automatique ou bouton), reprise après coupure (Range),
  empreinte SHA-256 vérifiée, extraction protégée contre les chemins piégés.
- Repli sur la reconnaissance d'Android si le modèle manque ou si l'écoute échoue (nouvel essai
  après une minute) ; option « Question : Google » pour qui préfère sa précision.

### Lot 2 — voix neuronale gratuite (`audio/LocalTts`, `FrenchSpeech`)
- Supertonic 3 (int8, sherpa-onnx) : français, 10 voix (5 féminines, 5 masculines), vitesse réglable.
  Mesuré sur la machine de build : 6 s de voix générées en 1 s (2 cœurs). Phrase par phrase pendant
  la lecture ; moteur chargé pendant que l'IA réfléchit, libéré après 5 min sans parler.
- `FrenchSpeech` écrit en toutes lettres nombres, heures, dates, degrés, pourcentages, euros, unités,
  ordinaux, versions, numéros de téléphone ; retire émojis et liens.
- Moteur par défaut « hors ligne » (migration une fois des réglages existants) ; Mistral / Gemini au
  choix ; ordre de repli : choix → hors ligne → Mistral → Gemini → voix Android.

### Lot 3 — vraies actions (`command/ActionParser`, `TimeParser`, `FrenchNumbers`, `system/PhoneActions`)
- Comprises localement, sans IA : réveils (répétitions), minuteurs, rappels (« rappelle-moi de … à /
  dans … »), appels et SMS / WhatsApp par le nom du contact, itinéraires, musique et touches média,
  YouTube, recherche web, lampe, volume, sonnerie, réglages, heure, date, batterie, météo
  (Open-Meteo, gratuit, sans clé), notes, liste de courses, agenda, photo / vidéo.
- Tolère la dictée hors ligne : nombres en lettres, « appel maman », « ajout du lait », « mais un
  minuteur », « cette heure et demie » (= sept heures et demie).
- Relances : « mets une alarme » → « À quelle heure ? » ; la réponse est complétée et relue.
- Ce qui envoie ou appelle ouvre l'appli concernée pré-remplie : l'utilisateur garde le dernier geste.
- L'IA connaît ces formes (lignes ACTION) et ne doit plus répondre « je ne peux pas ».
- Journal des demandes ratées (`core/FailureLog`) : action impossible, contact introuvable, IA qui
  refuse ; visible dans les paramètres, envoyable en une demande d'amélioration GitHub.

## Animations vivantes (branche `feat/animations-vivantes`)
Palette inchangée (#4B2E83/#2A154B, #1A1A24, #39FF14/#8CE000, #FF6B00, #FF003C).

1. **Tête qui dépasse du bord (peek & call)** – `CompanionController`, `BubbleView.peekLeft`.
   Repliée sur un bord, un appel (« Bulle » ou tap) fait sortir seulement une petite tête
   liquide (fenêtre 84×120 dp collée au bord) : yeux néon, clin d'œil de temps en temps,
   regard vers le centre de l'écran. Elle écoute ainsi ; si elle répond, elle sort en
   entier puis retourne se replier au repos. Glisser la tête la sort comme avant.
2. **Expressions selon le ton** – `ai/ToneDetector` (texte → `Expression`), `FluidSwarm`
   (bounce / sag / tilt / focus lissés), `EyeStyle` (FOCUS, SAD), `LiquidRenderer`.
   - Curieux (écoute, réponse qui relance) : yeux grands ouverts, tête inclinée, ondulations vertes.
   - Enthousiaste : rebond, impulsions vertes et touches orange.
   - Concentré (code, technique) : paupière mi-close, regard droit, rotation et agitation réduites.
   - Perplexe (« je ne sais pas », appli introuvable) : masse affaissée, gouttes qui coulent,
     regard vers le bas, mouvement ralenti. L'alerte rouge reste réservée aux vraies erreurs.
   L'expression tient pendant la réponse puis 3 s, puis revient au neutre.
3. **Promenade vivante** – `system/WanderBrain` (pur, testé) : trajets courbes, départ et
   freinage doux, micro-changements de cap, pauses d'observation (1,2–3,2 s) où le regard
   se balade ; étirement liquide dans le sens de la marche (vitesse → `motionX/Y`).
   Une promenade spontanée retient le poste de départ et y revient en douceur dès qu'on
   l'appelle (écoute / réponse).
4. **Agglutination sur l'écran analysé** – `fluid/Agglutination` (pur, testé),
   `ScanCornersView`, `MessageParser.zone`, `Prompts.VISION_SCREEN`.
   Pendant l'analyse, des gouttelettes naissent sur les bords et coulent vers la masse ; quand
   la réponse arrive, elles convergent et s'étirent sur la zone d'intérêt (les coins viennent
   l'encadrer, un liseré liquide s'y accroche), ondulent 1,6 s, puis se redéploient vers la masse
   et s'estompent. La bulle se place à côté de la zone en la regardant et lui tend un pseudopode
   liquide, puis revient à sa place à la fin de l'échange.

## Campagne V1.1 + V1.2 (50 animations, fiabilité, expressivité)
Suivi détaillé : `docs/CAMPAGNE_V12.md`. Catalogue : `fluid/AnimationCatalog.kt` (enum `Anim`, numéros de
la spec, mode, emplacement dans le code) et `AnimationDirector` (quelles animations jouent pour un état ;
test : les 50 sont atteignables). Paramètre « Afficher les numéros des animations actives » pour
vérifier sur le téléphone.

### Lot A — routeur local et ton
- Commandes locales instantanées (sans IA) : postures, coins, promenade, bord, **plein écran**,
  **mode discret**, **calme-toi**, **lâche-toi**, **reviens à la normale**, **arrête de me taquiner**.
- Ton unifié : `Expression` (NEUTRAL, CURIOUS, HAPPY=ENTHUSIASTIC, FOCUSED=TECHNICAL_FOCUS,
  UNSURE=PERPLEXE_TRISTE, TEASING=RANJOUER_TAQUIN, INTENT=GAZE_LOCK, ALERT=ALERT_ERROR) ; la ligne
  `TON:` accepte les mots français et les noms du protocole.
- Réglages `Liveliness` : intensité Calme / Standard / Hyper-vivant, regards taquins, mode discret
  (paramètres, menu rapide, voix).

### Lot B — énergie, toucher, vision
- `PowerProfile` : 60 i/s en interaction / réflexion / scan / transitions, 24 i/s et particules
  allégées sur le bord, en posture statique, au repos prolongé ou en mode discret, 10 i/s en sommeil
  profond sur le bord ; plus aucune image écran éteint (`SCREEN_OFF`), le mot « Bulle » reste écouté.
- Pass-through tactile : la fenêtre visible ne capte plus rien ; une fenêtre transparente limitée
  au noyau (`touchBox`) reçoit les gestes, le reste passe aux applis du dessous.
- Vision : onde radar pendant l'analyse, onde d'échec rouge si capture / analyse échoue, repli
  honnête vers la masse quand aucune zone n'est connue (voir « Limites Android »).

### Lot C — 50 animations
- Bulle : orbite de gouttelettes (#2), traînée de promenade (#15), impulsions structurées vert/orange
  de la délégation (#14), ancrage dans un coin (#17), reflet néon de la nappe (#18), vibration d'alerte (#20).
- Bord caché (`system/EdgeLife`) : coup d'œil en douce et regard de coin (#23, #24), réveil au
  toucher (#25), voix perçue (#26), curiosité le long d'un bord (#27), clignement de surveillance
  (#28), frisson d'impatience (#29), bouderie (#30), aspiration (#31), extraction (#32),
  notification orange (#33), liseré rouge (#34), sommeil profond (#35).
- Plein écran (`fluid/FullScreenFx`, `FullScreenView`, posture `FullScreen`) : ouverture en essaim
  (#36), cadre d'écoute (#40), champ de réflexion (#41), focus central et lecture des yeux (#42),
  ambiance selon le ton (#43), mise en avant du code (#44), rétractions coin / bord (#46, #47),
  onde d'alerte (#48), mode lecture calme (#49), fermeture en trait puis point (#50).

## Regard expressif (yeux qui jouent avec le texte)
Expressions ajoutées : `TEASING` (taquine) et `INTENT` (« je te regarde »), dans `core/Model.kt`.
- **« Je te regarde » / regard verrouillé** (`FluidSwarm.lock`, 0..1 lissé) : à l'écoute, quand
  le ton est « appuyé », quand on lui pose une question directe (« tu… ») et qu'elle répond
  neutre, ou via `Visuals.gazeLock`. Entrée en ≈ 0,3 s avec une « mise au point » (paupières qui
  se resserrent puis s'ouvrent grand, `MicroLife.squeeze`), yeux plus grands, contour qui s'allume
  et pulse en vert néon, pupilles droit vers toi avec de petits ajustements toutes les 0,25–0,7 s,
  clignements ralentis, plus de coups d'œil ; sortie douce en ≈ 0,6 s.
- **Taquine / ironique / provocatrice** (`FluidSwarm.updateTease`, styles d'yeux `SIDE` et `SMIRK`) :
  cycle « te regarde avec un œil plissé » (1–1,6 s) ↔ « regard en biais », paupières baissées de
  façon asymétrique (0,7–1,1 s, côté parfois inversé) ; à chaque coup d'œil en biais, petit
  sursaut nerveux de la masse et glissement de gouttelettes vert néon / orange du côté du regard ; la
  masse penche légèrement de ce côté.
- **Ton pendant la parole** : l'IA annonce le ton par une ligne cachée `TON: <mot>` (taquin,
  appuye, enthousiaste, curieux, concentre, perplexe, neutre ; `MessageParser.tone`), sinon
  `ToneDetector` le devine. Pendant qu'elle parle, chaque phrase est annoncée au moment où elle est
  dite (`Speaker.onSegment` : début de chaque énoncé en voix Android, moment estimé au prorata des
  caractères en voix IA) et peut changer l'expression (`ToneDetector.forSentence`) : une phrase
  taquine, perplexe ou appuyée au milieu d'une réponse se voit dans les yeux.

## Bip du micro, voix IA constante, capacités
- **Voix Mistral (Voxtral)** (`audio/MistralTts`) : moteur de voix naturelle par défaut si une clé
  Mistral est saisie (sinon Gemini, sinon voix Android ; `Speaker.chooseNatural`). `POST
  https://api.mistral.ai/v1/audio/speech`, modèle `voxtral-mini-tts-2603`, MP3. Voix françaises :
  Marie (émotions : la variante neutre / joyeuse / excitée / curieuse / triste suit l'expression de
  Bulle), Marie, Manon, Léa, Camille (voix fixes).
- **Correctif v1.0.26** : en v1.0.25 la sourdine du bip coupait aussi notifications et système (sur
  Samsung, cela peut basculer en vibreur et rendre la voix muette). Désormais : flux médias seul,
  jamais pendant qu'elle parle ou prépare sa voix (`blocked`), 1,2 s max, son rendu avant chaque
  lecture (`Speaker.beforePlayback`), réparation unique au démarrage (`restoreAll`), relance de
  l'écoute passive espacée (700 ms). Voix IA en échec avant d'avoir rien dit → voix Android (plus
  jamais muette). Paramètres > Voix naturelle : diagnostic (volume médias, sonnerie, dernière erreur)
  et bouton « Rétablir le son ».
- **Bip du micro** (`audio/BeepSilencer`, réglage « Couper le bip », activé) : la reconnaissance de
  Google / Samsung joue un bip au début et à la fin de chaque écoute ; les flux médias,
  notifications et système sont mis en sourdine juste le temps du bip, puis rétablis (et toujours
  avant que Bulle parle). Seuls les flux coupés par Bulle sont rétablis ; si l'appli s'arrête en
  pleine sourdine, le son est rendu au prochain démarrage. Limite : un téléphone en « Ne pas
  déranger » peut refuser la sourdine des notifications.
- **Voix IA constante** : 3 essais (limite de débit 429, 5xx, réseau) avant d'abandonner, au plus
  deux requêtes par réponse (première phrase, puis le reste) pour ménager le quota Gemini. Par
  défaut, plus jamais de bascule sur la voix Android : si la voix IA échoue vraiment, la réponse
  s'affiche en texte (réglage pour revenir à l'ancien comportement).
- **Capacités** (`core/Capabilities`) : liste unique de tout ce que Bulle sait faire et comment le
  demander, injectée dans le prompt principal ; à « de quoi es-tu capable ? » elle présente tout.

## Micro-vie (EEVAA n'a jamais l'air figée)
`fluid/MicroLife` (pur, testé), branché dans `FluidSwarm`, `EyeLook` et `LiquidRenderer` :
- clignements variés : simple, double, **décalé** (un œil après l'autre), **œil plissé** curieux ;
- **coups d'œil** rapides à gauche/droite puis retour (plus discrets en conversation, aucun
  pendant la réflexion ou quand le regard est imposé) ;
- **respiration** lente de la masse (±3 %, plus ample au repos) ;
- **frémissements** : de petites gouttes naissent en permanence au bord de la masse, soulèvent la
  surface (elles entrent dans le champ) et s'y refondent.

## Rendu liquide pur (branche `feat/rendu-liquide`)
Le compagnon n'est plus un tas de pixels carrés : c'est une masse de fluide visqueux continue,
dans la même palette EVA-01 (violet #4B2E83 / #2A154B, métal #1A1A24, vert néon #39FF14 / #8CE000,
orange #FF6B00, alerte #FF003C). Physique, états, postures et expressions sont conservés ; le rendu
change entièrement et quelques gestes liquides s'ajoutent.

- **Silhouette continue** (`fluid/LiquidContour`, pur, testé) : le champ de métaballes de
  `FluidSwarm` est échantillonné sur une grille fine et invisible (pas = rayon / 9, calée sur les
  multiples du pas : pas de scintillement), seulement dans la zone utile (`FluidSwarm.fieldBounds`) ;
  la courbe iso-1 est extraite par « marching squares » (interpolation linéaire, selles tranchées par
  la valeur au centre, boucles toujours fermées) puis lissée en courbes de Bézier par le rendu.
  Plusieurs seuils sur le même échantillonnage : halo (0,55 et 0,78), corps (1), noyau dense (2,3).
- **Matière** (`fluid/LiquidRenderer`) : halo diffus qui épouse la surface ; corps en dégradé violet
  profond → violet sombre → métal sombre éclairé d'en haut à gauche ; noyau plus dense ; courants
  internes qui dérivent ; filaments d'énergie en spirale (discrets au repos, vifs et rapides en
  réflexion, vert → orange → rouge avec la chauffe) ; cœur qui rougeoie en chauffe ; reflet interne
  du bord en bas à droite (citron → orange) ; reflet spéculaire ; liseré lumineux vert néon (orange
  à l'écoute, en chauffe et au flash du lancement, rouge en alerte), plus vif du côté de la lumière.
  Halos en traits translucides superposés (pas de `BlurMaskFilter`, non accéléré avant Android 9).
- **Fluide vivant** : lobes inégaux et gouttes éloignées qui s'étirent, s'étranglent (goulot) et
  fusionnent ; gouttelettes rappelées qui entrent dans le champ et soulèvent la surface avant de s'y
  refondre (`FluidSwarm.selectMerging`, 10 au plus) ; gouttelettes libres en larmes étirées selon
  leur vitesse (gelée violette liserée de néon, ou gouttes de lumière), voilées tant qu'elles sont
  dans la masse ; ondes concentriques (`Ripple`) avec les couronnes de gouttelettes (écoute,
  enthousiasme, flash) ; orbite de gouttelettes ; germe lumineux au lancement.
- **Visage expressif** (`fluid/EyeShape` : `EyeStyle`, `EyeLook`, `MouthShape`, `EyeGeometry`, purs, testés) :
  yeux en amande dans une orbite sombre, blanc ombré sous la paupière, iris lumineux teinté selon
  l'humeur (vert, orange à l'écoute / en chauffe, rouge en alerte, ambré concentrée, terne triste)
  avec pupille et deux reflets, trait de cils avec pointe ; paupières continues (clignements, clin
  d'œil). Sourcils citron qui changent de forme, joues qui rosissent, petite bouche qui change avec
  l'expression et s'ouvre / se ferme quand elle parle. Chaque état a son visage (test
  `expressionsBienDistinctes`) :
  repos (yeux doux, petit sourire) ; écoute (grands yeux ronds, sourcils levés, bouche « o » qui
  s'ouvre avec la voix) ; « je te regarde » (paupière posée à plat, gros iris, pupille serrée,
  sourcils bas, contour néon qui pulse, bouche droite) ; curieuse (un œil grand ouvert sous un
  sourcil très levé, l'autre plissé, petit « o » de côté) ; réflexion (pupilles levées, un sourcil
  haut, bouche en vague) ; joyeuse (^^ avec étincelles, grand sourire ouvert, joues roses) ;
  concentrée (yeux plissés au liseré néon, sourcils froncés, bouche en trait) ; perplexe / triste
  (grands iris mouillés, paupières tombantes, sourcils inquiets, larme qui perle, moue) ; taquine
  (un œil plissé, l'autre en biais sous un sourcil levé, moue en coin) ; erreur (> < rouges,
  sourcils froncés, zigzag). La parole neutre garde les yeux ouverts (^^ réservé à la joie).
- **Postures** : statique dans un coin (respiration contenue, plus de frémissements) ; « écrase-toi
  en haut » : nappe collée au haut de l'écran dont le bas pend en festons visqueux qui ondulent,
  crête vert néon nette, reflet vert néon parallèle au bord libre et éclat qui balaie la nappe, yeux
  dans son épaisseur ; promenade : la masse s'étire en goutte qui glisse et laisse une traînée ;
  repli : goutte aplatie contre le bord (`fluid/DockSliver`, pur, testé : profil épais au milieu,
  vagues, réveil au toucher, voix perçue, frisson, bouderie qui s'affaisse, notification orange qui
  descend le bord, alerte rouge, sommeil) ; tête qui sort du bord avec ses yeux et son clin d'œil.
- **Agglutination** : gouttelettes aspirées des bords vers la masse puis agglutinées sur la zone,
  liseré liquide ondulant accroché autour (`Agglutination.cling`), coins aux angles arrondis,
  balayage en surface liquide ondulante avec traînée en dégradé, onde radar et contour d'échec
  lisses ; la masse tend un **pseudopode** vers la zone visitée (`Visuals.reachX/reachY` envoyés par
  `CompanionController` : goulot puis bout renflé), résorbé à la fin de la visite.
- **Plein écran** (`FullScreenView`) : film liquide le long des bords dont le bord intérieur ondule
  (plus ample à l'écoute, presque immobile en lecture), teinté selon le ton avec des gouttes de la
  teinte secondaire qui le parcourent ; comètes liquides de réflexion ; cadre arrondi du code ;
  essaim de gouttelettes à l'ouverture et à la rétraction ; dernier reflet en goutte qui s'étale.
- **Batterie / cadence** : `PowerProfile` inchangé (60 / 24 / 10 i/s, budget de particules) ; champ
  évalué sans allocation (tableaux compacts, interface `ScalarField` sans lambda), échantillonnage
  limité à la zone utile, tableaux, chemins et dégradés réutilisés d'une image à l'autre. Mesure JVM
  (x86, 2 cœurs) de la partie calcul : ≈ 0,15 ms par image (champ + 4 seuils).
- **Personnalité** : Bulle se décrit comme une créature de fluide visqueux aux reflets vert néon
  (plus de « pixels » dans ses allusions).
- **Aperçu hors appareil** : la géométrie réelle (contours, yeux, gouttelettes) a été exportée pour
  13 états et redessinée en cairo pour vérifier l'allure ; le rendu Android lui-même reste à valider
  sur le téléphone.

À vérifier sur téléphone (rendu liquide) : fluidité à 60 i/s en écoute et en réflexion, à 24 / 10 i/s
au repos et sur le bord ; bords lisses (anticrénelage) d'Android 8 à 15 ; aucune marche ni grille
visible ; nappe écrasée en haut (festons, crête, reflet) ; goutte de bord (toucher, notification,
bouderie) ; yeux (clignements, clin d'œil, taquine, perplexe, « je te regarde ») ; agglutination
(liseré, pseudopode) ; plein écran (film, comètes).

## Écran verrouillé
`ui/LockScreenActivity`, `system/BubbleMirror`, réglage « Écran verrouillé » (activé par défaut).
Dire « Bulle » téléphone verrouillé ou écran éteint : l'écran s'allume et une grande bulle apparaît
au centre (par-dessus le verrouillage, `showWhenLocked` / `turnScreenOn`), elle écoute et répond à
voix haute ; elle se range 5 s après la fin de l'échange, d'un tap ou au déverrouillage. Le téléphone
reste verrouillé. Lancement direct (exemption « Afficher par-dessus d'autres applis ») et, en
secours, notification plein écran (Android 14+ : autorisation « Notifications plein écran »).
Limites : l'écoute du mot « Bulle » écran éteint dépend du constructeur (économie d'énergie,
service de reconnaissance) ; n'importe qui à proximité peut lui parler.

## Auto-amélioration encadrée (GitHub)
Voir `docs/SELF_IMPROVE.md`. « Améliore-toi : … » → Issue `self-improve` (`improve/SelfImprove`,
secrets masqués) → workflow `self-improve.yml` : branche `self-improve/issue-<n>`, spec + journal,
agent Claude Code optionnel (secret `ANTHROPIC_API_KEY`), garde-fous
`scripts/self-improve-guard.sh`, compilation + tests, APK de test, PR brouillon. Jamais de push sur
`main`, fusion manuelle. Règles de l'agent : `CLAUDE.md`.

## Conversation, voix naturelle et personnalité
- **Écoute de relance** (`AssistantSession.listenFollowUp`, réglage « Rester à l'écoute ») : après une
  réponse dite à voix haute à une question posée à la voix, le micro se rouvre tout seul (bulle en
  écoute, curieuse). Silence, « merci », « c'est tout »… (`command/FollowUp`) : retour discret au
  repos, sans message d'erreur. L'historique de la conversation est gardé (20 tours).
- **Voix naturelle** (`audio/GeminiTts`, `Speaker`) : Gemini TTS via l'API Interactions
  (`/v1beta/interactions`, modèles essayés dans l'ordre : `gemini-3.8-flash-tts`,
  `gemini-3.8-flash-lite-tts`, `gemini-3.1-flash-tts-preview`), voix prédéfinie au choix (Leda par
  défaut) et consigne d'intonation = caractère + émotion de la réponse (enjouée, hésitante…).
  La première phrase est synthétisée seule pour parler vite, la suite pendant la lecture.
  Sans clé Gemini, hors ligne ou en cas d'erreur : repli automatique sur la voix Android
  (débit 1,0, petites pauses entre les phrases). La synthèse OpenAI n'est pas utilisée : ses
  modèles TTS (`gpt-4o-mini-tts`…) sont annoncés arrêtés le 6 janvier 2027.
- **Personnalité** (`core/Personality`) : Espiègle et chaleureuse (défaut), Douce et posée, Sobre ;
  plus des traits libres ajoutés par l'utilisateur. Elle remplace l'identité neutre du prompt
  principal (règles ACTION conservées) et colore le ton de la vision et de Claude. Une question
  posée à la voix demande une réponse « orale » (phrases courtes, sans listes).

### Limites Android (documentées aussi dans le code)
- **Capture d'écran (MediaProjection)** : on obtient seulement des pixels, aucune
  information sur les éléments affichés par les autres applis. La zone d'intérêt est donc
  une **estimation de l'IA** (ligne « ZONE: x1,y1,x2,y2 » en millièmes de l'image), qui peut
  être imprécise ; si elle manque, est invalide ou couvre presque tout l'écran, les gouttelettes
  convergent en anneau autour de la masse (comportement de repli fluide).
- **Image importée (galerie)** : elle ne correspond à rien à l'écran, donc pas de zone :
  convergence vers la masse.
- **Service d'accessibilité** : utilisé **seulement en option pour prendre la capture**
  (`system/ScreenshotService`, `takeScreenshot`, Android 11+), sans lecture du contenu des
  fenêtres (`canRetrieveWindowContent=false`). Il donnerait aussi les positions exactes des
  éléments, mais ce n'est pas exploité : la zone reste une estimation de l'IA.

### Capture d'écran : fenêtre « Partager votre écran »
Android affiche obligatoirement cette fenêtre à chaque nouvelle projection MediaProjection et
interdit (Android 14+) de réutiliser un accord. Ordre utilisé (`OverlayService.onCaptureRequested`) :
1. Service d'accessibilité activé par l'utilisateur → capture directe, jamais de fenêtre
   (appli installée hors Play Store : Android 13+ exige « Autoriser les paramètres restreints »).
2. Partage d'écran déjà ouvert (`ScreenCapturer`, réglage « Garder le partage ouvert », par
   défaut) → capture immédiate ; l'accord n'est demandé qu'une fois tant que la bulle tourne.
   Icône de partage visible dans la barre d'état ; s'il est coupé (puce système, verrouillage
   selon la version), l'accord est redemandé à la capture suivante.
3. Sinon → fenêtre d'accord Android.
Une capture demandée à la voix est répondue à la voix, sans fenêtre de texte (texte et
boutons dans « Dernière réponse »).
- Fenêtres : la fenêtre d'effet est plein écran (non tactile) ; la correspondance px de la
  capture ↔ px de la fenêtre est approchée (encoches, barres système).

## Journal CI
- Build 7 (b23b0d4) : tests unitaires OK, `assembleRelease` OK, release v1.0.7
  publiée (APK 1,6 Mo). Itération 1/3, aucune correction nécessaire.
  Avertissements restants : 3 dépréciations Android (statusBarColor,
  SOFT_INPUT_ADJUST_RESIZE), sans effet sur le fonctionnement.

- Campagne fiabilité (`feat/fiabilite`) : 125 tests JVM ; compilation complète vérifiée aussi en
  local (kotlinc 2.1 + android.jar 35) avant chaque envoi ; CI verte à chaque lot.

## À vérifier sur téléphone (non testable en CI)
- Fiabilité : après la mise à jour, en Wi-Fi, Paramètres → « Écoute et voix hors ligne » montre les
  deux téléchargements puis « installée ✓ ». Dire « Bulle » plusieurs fois : le micro ne se coupe plus,
  aucun bip ; « Dernière phrase comprise » montre ce qu'elle entend. Régler la sensibilité si elle se
  réveille trop ou pas assez.
- Voix hors ligne : Tester chaque voix (bouton « Voix hors ligne »), vitesse ; première réponse après
  une pause : délai de chargement du moteur (1 à 2 s).
- Actions : « mets un minuteur de 5 minutes », « réveille-moi demain à 7 h », « appelle maman »
  (autoriser les contacts), « envoie un message à … disant … », « allume la lampe », « météo »,
  « ajoute du lait à la liste de courses » ; vérifier les demandes ratées dans les paramètres.
- Overlay : glisser, aimantation coin/bord, repli, nappe écrasée, promenade.
- Micro depuis la bulle flottante (restrictions Android en arrière-plan).
- Capture d'écran (accord MediaProjection) + bordures de scan + analyse.
- Mise à jour v1.0.6 (Flutter) → v1.0.7 (Kotlin) par-dessus : même identifiant et même clé.
- Repliée sur un bord, dire « Bulle » ou taper : seule la tête sort (clin d'œil, regard vers
  le centre), écoute ; une réponse la fait sortir puis elle retourne se replier.
- Expressions : « je ne sais pas » → masse affaissée, gouttes qui coulent ; réponse enjouée →
  rebond orange/vert ; code → paupière mi-close ; écoute → tête inclinée.
- Promenade (paramètres) : trajets courbes, pauses où elle regarde autour, retour au poste
  quand on l'appelle.
- Capture d'écran : gouttelettes aspirées vers la masse, puis agglutinées sur l'élément cité
  (liseré liquide autour), bulle à côté qui tend un pseudopode ; zone imprécise possible
  (estimation IA). Bouton « Tester le scan et l'agglutination » dans l'appli pour voir l'effet sans clé.
- Conversation : poser une question à la voix, attendre la fin de la réponse, enchaîner
  sans redire « Bulle » ; dire « merci » ou se taire → elle se range.
- Voix naturelle : Paramètres → Voix naturelle → Tester (message si Gemini TTS échoue, avec
  la raison ; la voix Android prend alors le relais). Vérifier le délai avant la première phrase.
- Capture à la voix (« Bulle, analyse l'écran ») : réponse dite sans fenêtre de texte ;
  2e capture sans fenêtre « Partager votre écran » (partage gardé ouvert) ; avec le service
  d'accessibilité activé, plus aucune fenêtre du tout.
- Campagne V1.2 : activer « Afficher les numéros des animations actives » et parcourir
  `docs/CAMPAGNE_V12.md` (scénario de test par animation) ; « plein écran », « mode discret »,
  « calme-toi » ; vérifier que les zones vides autour de la bulle laissent passer les touchers.
- Regard : poser une question directe (« tu préfères quoi ? ») → elle te fixe (contour vert qui
  pulse, petits ajustements) ; la taquiner (« t'es pas cap de… ») → regard en biais, œil plissé,
  petits sursauts orange ; phrase « je ne sais pas » au milieu d'une réponse → yeux perplexes à
  ce moment-là.
- Bip du micro : dire « Bulle » / poser une question → plus de bip au début ni à la fin ; la
  musique et les notifications reviennent bien après.
- Voix : enchaîner plusieurs questions → toujours la voix IA ; couper le réseau → texte affiché.
- « De quoi es-tu capable ? » → elle présente toutes ses fonctions.
- Micro-vie au repos : clignements parfois décalés ou un œil plissé, coups d'œil, respiration,
  surface qui frémit (petites gouttes qui la soulèvent).
- Écran verrouillé : verrouiller, dire « Bulle » → l'écran s'allume, grande bulle, réponse vocale,
  elle se range seule. Tester écran éteint (dépend du téléphone).
- « Améliore-toi : <idée> » → page GitHub pré-remplie (ou Issue directe avec jeton) ; vérifier
  que le workflow crée la branche `self-improve/issue-<n>` et commente l'Issue.
- Personnalité : changer de préréglage, ajouter des traits, vérifier le ton des réponses.
