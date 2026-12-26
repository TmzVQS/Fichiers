<div align="center">

# 📁 Fichiers

**Un explorateur de fichiers complet, rapide et respectueux : rien ne quitte ton téléphone.**

[![Dernière version](https://img.shields.io/github/v/release/TmzVQS/Fichiers?label=version&color=3557d6)](../../releases/latest)
![Android 11+](https://img.shields.io/badge/Android-11%2B-3ddc84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff?logo=kotlin&logoColor=white)
[![Licence GPL-3.0](https://img.shields.io/badge/licence-GPL--3.0-blue)](LICENSE)

<img src="docs/screenshots/1-accueil.png" width="200" alt="Accueil" />
<img src="docs/screenshots/2-dossier.png" width="200" alt="Dossier" />
<img src="docs/screenshots/6-nettoyer.png" width="200" alt="Nettoyer" />
<img src="docs/screenshots/7-coffre.png" width="200" alt="Coffre-fort" />

</div>

---

Pensé pour GrapheneOS (et tout Android 11+), en remplacement de « Files by Google » : même confort, sans aucun service Google ni envoi de données.

## ✨ Fonctions

### Parcourir
| | |
|---|---|
| 🏠 **Accueil** | Catégories (images, vidéos, audio, documents, téléchargés, archives, applications) avec leur taille, stockages (interne, carte SD, clé USB), favoris, fichiers récents, corbeille. |
| 📂 **Dossiers** | Liste ou grille avec vignettes (photos, vidéos, PDF, pochettes, icônes d'applis), tri par nom (naturel : « 2 » avant « 10 »), date, taille ou type, fil d'Ariane cliquable, fichiers cachés à la demande, mise à jour en direct. |
| 🔎 **Recherche** | Dans tout le téléphone, instantanée grâce à l'index d'Android, complétée par un parcours du stockage (dossiers, fichiers cachés). Filtres par type. |
| 📑 **Recherche dans le contenu** | Facultative, éteinte au départ : tape « facture EDF » et le document sort, même s'il s'appelle `IMG_2031.jpg`. PDF, scans, photos et captures (même penchés), docx, odt, xlsx, txt, csv, html…, avec le passage trouvé. Tout est lu sur le téléphone, appli ouverte, fermée (avec une notification discrète, au choix ; coupée par Android, l'analyse repart seule) ou en charge ; dossiers au choix, pause, index effaçable. |
| 🏖️ **Retrouver une photo** | Facultatif : tape « plage », « chien » ou « voiture rouge » et les photos qui en montrent sortent, même sans aucun texte ni nom parlant. Reconnaissance faite sur le téléphone, avec un modèle de 90 Mo téléchargé une seule fois quand tu allumes l'option : il continue si tu quittes l'appli, avec une notification, et reprend où il en était après une coupure. |
| ✋ **Sélection** | Appui long, puis partager, copier, déplacer, supprimer en bas de l'écran ; dans « ••• » : renommer (un ou plusieurs d'un coup, avec aperçu), compresser, extraire, ouvrir avec…, favoris, raccourci sur l'écran d'accueil, propriétés (taille, contenu, empreinte SHA-256). |
| 📋 **Copier, déplacer** | En arrière-plan avec progression et annulation (notification), conflits gérés (remplacer, garder les deux, ignorer, fusionner les dossiers, « pour tous »). Un déplacement sur le même stockage est instantané. |
| 🗑️ **Corbeille** | Ce que tu supprimes y reste 30 jours ; « Annuler » juste après, restauration à l'emplacement d'origine. |
| 🗜️ **Archives** | Contenu des zip, 7z (même protégés par mot de passe), rar, tar, tar.gz/xz/bz2, gz… ; tout extraire ou seulement une partie ; création de zip. Protégé contre les archives piégées. |
| 📝 **Visionneuses** | Éditeur de texte (enregistrement sûr), visionneuse de photos (balayer, zoomer), installation d'APK avec la version installée. |
| 🎵 **Musique et vidéos** | Lecteur intégré : un appui et ça joue, avec la pochette du morceau ; précédent / suivant parmi les fichiers du dossier. Mis en pause quand l'écran s'éteint. |
| 📄 **PDF** | Lecteur intégré : pages les unes sous les autres, numéro de page, pincer ou double-toucher pour zoomer. Pour un PDF protégé par mot de passe, « Ouvrir avec » une autre appli. |
| 🌗 **Apparence** | Claire, sombre ou comme le téléphone (Réglages › Apparence). Sur tablette ou pliant ouvert, les onglets passent à gauche. |
| 📎 **Joindre un fichier** | Les autres applis peuvent utiliser Fichiers pour choisir un fichier (filtré par type). |

### Nettoyer
| | |
|---|---|
| 📊 **Stockage** | Ce qui occupe la place : images, vidéos, audio, documents, archives, applis et système. |
| 🧹 **Suggestions** | Fichiers en double (comparés au contenu, pas au nom), gros fichiers, anciennes captures d'écran, anciens téléchargements, APK d'applis déjà installées, dossiers vides. À revoir et cocher avant de supprimer. |
| 📦 **Dossiers les plus lourds** | Pour voir d'un coup d'œil où va la place. |

### Coffre-fort
| | |
|---|---|
| 🔐 **Chiffré** | Tes fichiers sensibles chiffrés en AES-256-GCM, protégés par un code (et ton empreinte si tu veux), invisibles des autres applis, des galeries et des sauvegardes. |
| 🖼️ **Pratique** | Vignettes, photos affichées sans être écrites en clair, ajout depuis Parcourir ou le sélecteur d'Android, sortie à l'emplacement d'origine. Se verrouille dès que tu quittes l'appli. |

<div align="center">
<img src="docs/screenshots/3-selection.png" width="200" alt="Sélection" />
<img src="docs/screenshots/4-recherche.png" width="200" alt="Recherche" />
<img src="docs/screenshots/5-archive.png" width="200" alt="Archive" />
<img src="docs/screenshots/8-sombre.png" width="200" alt="Thème sombre" />
</div>

## 🔒 Vie privée

- **Aucune donnée envoyée, aucun compte, aucune publicité, aucun pistage.**
- Internet sert à vérifier et télécharger les mises à jour de Fichiers (releases GitHub de ce dépôt) et, seulement si tu allumes « Reconnaître les photos », à télécharger une fois son modèle (GitHub aussi). Aucune photo n'est envoyée. Tu peux désactiver la vérification, ou couper l'accès réseau de l'appli dans les réglages de GrapheneOS : tout le reste fonctionne.
- Fichiers demande « Accès à tous les fichiers » : c'est ce qui lui permet d'être un vrai gestionnaire de fichiers. Comme pour toute appli, Android lui interdit `Android/data` et `Android/obb`.
- Recherche dans le contenu (si tu l'allumes) : le texte lu et ce que montrent les photos restent dans la mémoire privée de Fichiers, hors des sauvegardes. Le coffre-fort, la corbeille, les fichiers cachés et les dossiers `.nomedia` ne sont jamais lus ; un fichier supprimé ou mis au coffre en sort aussitôt.
- Coffre-fort : une clé maîtresse aléatoire chiffre tout ; elle est protégée par ton code (PBKDF2, 210 000 itérations) et, en option, par une clé du coffre matériel d'Android liée à ton empreinte. Après 5 codes faux, l'attente augmente. **Sans le code, personne (pas même toi) ne peut récupérer le contenu**, et désinstaller Fichiers efface le coffre.

## 📥 Installer

Télécharge `Fichiers-x.y.z.apk` dans la [dernière version](../../releases/latest) et ouvre-le sur le téléphone. Ensuite, Fichiers se met à jour tout seul (Réglages › Mises à jour de Fichiers).

## 🛠️ Compiler

```bash
./gradlew assembleDebug        # appli de test
./gradlew testDebugUnitTest    # tests (copies, conflits, corbeille, archives, chiffrement, doublons…)
```

JDK 21, Android SDK 37. Publication : `scripts/release.sh <version> "notes"` (APK signé localement).

## Licence

[GPL-3.0](LICENSE). Bibliothèques : Apache Commons Compress, XZ for Java, junrar, Coil, OkHttp, AndroidX, Tesseract (Apache 2.0, par Tesseract4Android) et ses données françaises « tessdata_fast » (Apache 2.0), Leptonica (BSD), ONNX Runtime (MIT). Reconnaissance des photos : modèle MobileCLIP S0, avec sa [licence](licenses/MobileCLIP-LICENSE.txt).
