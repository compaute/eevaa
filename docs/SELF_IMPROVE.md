# Auto-amélioration encadrée via GitHub

Bulle peut **demander** ses propres améliorations, mais elle ne modifie jamais son code elle-même
et rien n'arrive sur le téléphone sans validation humaine.

## Le circuit
1. **Demande** – sur le téléphone : « Améliore-toi : <idée> » (à la voix ou au clavier).
   - Avec un jeton GitHub (Paramètres > Auto-amélioration, chiffré sur le téléphone) : Bulle crée
     l'Issue étiquetée `self-improve` directement.
   - Sans jeton : la page « nouvelle Issue » s'ouvre pré-remplie, il reste à appuyer sur *Submit*.
   - Tout ce qui ressemble à une clé ou un jeton est masqué dans le texte avant envoi.
   - On peut aussi créer l'Issue à la main avec le modèle « Auto-amélioration ».
2. **Préparation** – `.github/workflows/self-improve.yml` se déclenche (seulement si le propriétaire
   du dépôt a écrit l'Issue et posé l'étiquette) :
   - crée ou reprend la branche **`self-improve/issue-<n>`** depuis `main` ;
   - écrit la spécification `docs/self-improve/issue-<n>.md` (demande + journal des passages) ;
   - si le secret `ANTHROPIC_API_KEY` est configuré : l'agent Claude Code implémente la demande
     en suivant `CLAUDE.md`, avec des outils limités (pas de push, pas de réseau, pas de commit) ;
   - **garde-fous** (`scripts/self-improve-guard.sh`) sur le diff complet ;
   - **compilation + tests unitaires** et APK de test en artefact (14 jours) ;
   - push de la branche dédiée uniquement, **Pull Request en brouillon** vers `main`, compte rendu
     sur l'Issue.
3. **Validation** (humaine) – relire la PR, installer l'APK de test, vérifier sur le téléphone, puis
   fusionner. La fusion dans `main` déclenche la release et la mise à jour normale de l'appli.

## Garde-fous appliqués par le script
| Règle | Effet |
|---|---|
| Travail sur `main` | refusé |
| `.github/`, `signing/`, clés de signature, wrapper Gradle, le script lui-même | toujours refusé |
| `SecureKeys.kt`, `AppSettings.kt` (clés), manifeste, `Updater.kt`, accessibilité, `improve/`, build Gradle, `CLAUDE.md`, suppression de tests | refusé sans l'étiquette `security-approved` posée par le propriétaire |
| Clé API / jeton / clé privée dans les lignes ajoutées | toujours refusé |
| `TODO` / `FIXME` ajoutés en Kotlin | refusé |
| Plus de 3000 lignes modifiées | refusé (découper la demande) |
En cas de refus, rien n'est poussé et la raison est écrite sur l'Issue.

## Automatisable côté GitHub / agent vs à valider sur l'appareil
- **Automatique** : création d'Issue, branche, spécification, implémentation par l'agent (si clé),
  contrôle du diff, compilation, tests unitaires (logique pure : moteur de pixels, parseurs, mise en
  page, voix, prompts…), APK de test, PR brouillon, journal.
- **Sur le téléphone, par toi** : rendu et fluidité des animations, fenêtres flottantes, micro et mot
  « Bulle », voix, capture d'écran, écran verrouillé, autorisations Android, comportement réel des
  fournisseurs d'IA, puis la **fusion** de la PR.

## Réglages GitHub à faire une fois (non automatisables depuis le code)
- Créer l'étiquette `self-improve` (et `security-approved`) : Issues > Labels.
- Optionnel, pour l'agent : Settings > Secrets and variables > Actions > `ANTHROPIC_API_KEY`.
- Settings > Actions > General : cocher « Allow GitHub Actions to create and approve pull requests »
  (sinon la branche est poussée mais la PR est à ouvrir à la main).
- Recommandé : protéger `main` (Settings > Branches : Pull Request obligatoire). Attention : les
  envois directs sur `main` seront alors refusés pour tout le monde, y compris Claude dans le chat.
- Jeton pour l'appli : jeton « fine-grained » limité au dépôt `compaute/eevaa`, permission
  **Issues : Read and write** uniquement.

## Repli rapide en cas de régression
- **Animation gênante tout de suite, sans rien recompiler** : « calme-toi » ou « mode discret » (voix),
  menu rapide « Animation : … » / « Mode discret », ou Paramètres > Animation et expressivité.
- **Revenir au code précédent** (après une fusion qui pose problème) — à lancer par le propriétaire :
  ```bash
  git checkout main && git pull
  git log --oneline -5                 # repérer le commit fusionné fautif
  git revert --no-edit <commit>        # (ajouter -m 1 si c'est un commit de fusion)
  git push origin main                 # la CI publie une nouvelle release avec l'ancien code
  ```
  Android refuse d'installer une version plus ancienne : le repli passe toujours par une
  **nouvelle** release qui contient l'ancien code.
- Les branches `self-improve/*` ne sont jamais fusionnées automatiquement : fermer la PR suffit à
  abandonner une amélioration.
