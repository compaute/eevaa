#!/usr/bin/env bash
# Garde-fous de l'auto-amélioration : vérifie le diff d'une branche self-improve/* contre main.
# Usage : scripts/self-improve-guard.sh <ref-de-base> [security-approved: true|false]
# Code de sortie 0 = autorisé, 1 = refusé (rapport détaillé sur la sortie standard).
set -euo pipefail

base="${1:?ref de base manquante (ex. origin/main)}"
approved="${2:-false}"
problems=0
report() { echo "❌ $*"; problems=$((problems + 1)); }

branch="$(git rev-parse --abbrev-ref HEAD)"
if [ "$branch" = "main" ] || [ "$branch" = "master" ]; then
  report "Interdit de travailler directement sur $branch : utiliser une branche self-improve/… ou feat/…"
fi

changed="$(git diff --name-only "$base"...HEAD)"
deleted="$(git diff --name-only --diff-filter=D "$base"...HEAD)"
echo "Fichiers modifiés :"
echo "${changed:-  (aucun)}" | sed 's/^/  /'

# 1. Toujours interdits (même avec security-approved) : CI, signature, ce script, wrapper Gradle.
while IFS= read -r f; do
  [ -z "$f" ] && continue
  case "$f" in
    .github/*|signing/*|*.keystore|*.jks|scripts/self-improve-guard.sh|gradle/wrapper/*)
      report "Fichier protégé (jamais modifiable automatiquement) : $f" ;;
  esac
done <<< "$changed"

# 2. Sensibles (clés API, chiffrement, autorisations, mise à jour, build) : étiquette security-approved obligatoire.
if [ "$approved" != "true" ]; then
  while IFS= read -r f; do
    [ -z "$f" ] && continue
    case "$f" in
      */core/SecureKeys.kt|*/core/AppSettings.kt|*/AndroidManifest.xml|*/system/Updater.kt|*/system/ScreenshotService.kt|\
      */res/xml/accessibility_screenshot.xml|*/improve/*|*build.gradle.kts|settings.gradle.kts|gradle.properties|CLAUDE.md)
        report "Fichier sensible modifié sans l'étiquette security-approved : $f" ;;
    esac
  done <<< "$changed"
  while IFS= read -r f; do
    [ -z "$f" ] && continue
    case "$f" in
      *Test.kt) report "Test supprimé sans l'étiquette security-approved : $f" ;;
    esac
  done <<< "$deleted"
fi

# 3. Aucun secret dans les lignes ajoutées.
added="$(git diff "$base"...HEAD --unified=0 | grep -E '^\+[^+]' || true)"
if echo "$added" | grep -Eq '(sk-ant-[A-Za-z0-9_-]{10,}|sk-mel-[A-Za-z0-9_-]{10,}|sk-[A-Za-z0-9_-]{20,}|AIza[0-9A-Za-z_-]{30,}|gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{20,}|-----BEGIN [A-Z ]*PRIVATE KEY-----)'; then
  report "Ce qui ressemble à une clé API / un jeton / une clé privée a été ajouté au code."
fi

# 4. Pas de trous laissés dans le code Kotlin.
kt_added="$(git diff "$base"...HEAD --unified=0 -- '*.kt' | grep -E '^\+[^+]' || true)"
if echo "$kt_added" | grep -Eq '(//\s*TODO|TODO\(|FIXME)'; then
  report "TODO / FIXME ajouté dans le code Kotlin (placeholders interdits)."
fi

# 5. Taille raisonnable (relecture humaine possible).
lines="$(git diff --numstat "$base"...HEAD | awk '{a += $1 + $2} END {print a + 0}')"
echo "Lignes modifiées : $lines"
if [ "$lines" -gt 3000 ]; then
  report "Changement trop gros pour une relecture ($lines lignes > 3000) : découper la demande."
fi

if [ "$problems" -gt 0 ]; then
  echo "Garde-fous : $problems problème(s), modifications refusées."
  exit 1
fi
echo "✅ Garde-fous respectés."
