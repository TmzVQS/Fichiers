#!/usr/bin/env bash
# Publie une nouvelle version de Fichiers sur GitHub Releases.
#
#   scripts/release.sh 1.0.1 "Notes de version (facultatif)"
#
# - compile et signe l'APK localement (la clé ne quitte jamais cette machine) ;
# - met à jour fichiersVersion dans gradle.properties, committe et crée le tag v<version> ;
# - pousse sur GitHub et crée la release avec l'APK.
set -euo pipefail

VERSION="${1:-}"
NOTES="${2:-}"
if [[ ! "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "Usage : $0 <version x.y.z> [notes]" >&2
  exit 1
fi

cd "$(dirname "$0")/.."

[[ -f keystore.properties ]] || { echo "keystore.properties manquant : impossible de signer." >&2; exit 1; }
[[ -z "$(git status --porcelain)" ]] || { echo "Des modifications ne sont pas commitées." >&2; exit 1; }
git rev-parse "v$VERSION" >/dev/null 2>&1 && { echo "Le tag v$VERSION existe déjà." >&2; exit 1; }

# Identité git « noreply » uniquement
EMAIL="$(git config user.email)"
[[ "$EMAIL" == *@users.noreply.github.com ]] || { echo "user.email n'est pas une adresse noreply : $EMAIL" >&2; exit 1; }

# JDK 21 (Homebrew) si JAVA_HOME n'est pas défini
if [[ -z "${JAVA_HOME:-}" && -d /opt/homebrew/opt/openjdk@21 ]]; then
  export JAVA_HOME=/opt/homebrew/opt/openjdk@21
  export PATH="$JAVA_HOME/bin:$PATH"
elif [[ -z "${JAVA_HOME:-}" && -d /home/linuxbrew/.linuxbrew/opt/openjdk@21 ]]; then
  export JAVA_HOME=/home/linuxbrew/.linuxbrew/opt/openjdk@21
  export PATH="$JAVA_HOME/bin:$PATH"
fi

# Portable macOS / Linux (sed -i diffère entre BSD et GNU)
sed -E "s/^fichiersVersion=.*/fichiersVersion=$VERSION/" gradle.properties > gradle.properties.tmp && mv gradle.properties.tmp gradle.properties

./gradlew --quiet clean :app:assembleRelease

mkdir -p release
rm -f release/*.apk
cp app/build/outputs/apk/release/app-release.apk "release/Fichiers-$VERSION.apk"

if ! git diff --quiet gradle.properties; then
  git add gradle.properties
  git commit --quiet -m "Version $VERSION"
fi
git tag -a "v$VERSION" -m "Fichiers $VERSION"

# Dernière vérification avant de publier : seuls des e-mails noreply
if git log --format='%ae%n%ce' | grep -vq '@users.noreply.github.com'; then
  echo "Un commit contient une adresse non-noreply : publication annulée." >&2
  exit 1
fi

git push --quiet origin HEAD "v$VERSION"
gh release create "v$VERSION" "release/Fichiers-$VERSION.apk" \
  --title "Fichiers $VERSION" \
  --notes "${NOTES:-Fichiers $VERSION}"

echo "Release v$VERSION publiée."
