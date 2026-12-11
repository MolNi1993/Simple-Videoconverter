<p align="center">
  <img src="docs/icon.png" width="112" alt="Icône de l’application Simple Videoconverter">
</p>

<h1 align="center">Simple Videoconverter</h1>

<p align="center">
  <b>Convertisseur vidéo et audio hors ligne avec un montage vidéo simple pour Android.</b><br>
  Encodage matériel · FFmpeg 8.1 · Rogner, diviser, fusionner · 11 langues
</p>

<p align="center">
  <a href="LICENSE"><img alt="Licence : GPL-3.0" src="https://img.shields.io/badge/License-GPL--3.0-blue"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84">
  <a href="../../releases/latest"><img alt="Version 2.0" src="https://img.shields.io/badge/Version-2.0-success"></a>
  <img alt="Aucune autorisation Internet" src="https://img.shields.io/badge/Internet-not%20required-lightgrey">
</p>

<p align="center">
  <a href="README.md">English</a> ·
  <b>Français</b> ·
  <a href="README.de.md">Deutsch</a> ·
  <a href="README.ru.md">Русский</a> ·
  <a href="README.zh.md">中文</a> ·
  <a href="README.hi.md">हिन्दी</a>
</p>

---

Simple Videoconverter (affichée sur le téléphone sous le nom **Vidconvert**) convertit les
fichiers vidéo et audio entièrement sur l’appareil. Elle utilise si possible les encodeurs
matériels du téléphone et FFmpeg pour tout le reste – sans compte, sans envoi, sans autorisation
Internet.

**Téléchargement :** l’APK se trouve sur la [page Releases](../../releases/latest). Android 8.0 ou plus récent requis.

<p align="center">
  <img src="docs/screenshots/fr/1-convert.png" width="260" alt="Onglet Convertir avec barre de progression">
  <img src="docs/screenshots/fr/2-queue.png" width="260" alt="File d’attente avec tâches en cours et terminées">
  <img src="docs/screenshots/fr/3-settings.png" width="260" alt="Paramètres avec langue et mode de travail">
</p>

## Fonctions

- **Convertir** un fichier, plusieurs fichiers à la fois ou des dossiers entiers (sous-dossiers
  inclus si souhaité).
- **Montage** : rogner, découper des plages, diviser à des points choisis ou en parts égales,
  fusionner des fichiers.
- **Trois voies, choisies pour chaque fichier**
  | Voie | Quand | Comment |
  |---|---|---|
  | Chaîne matérielle native | Mode matériel, cible MP4/WebM/3GP, codec avec encodeur de l’appareil | `MediaCodec` → OpenGL ES → `MediaCodec` → `MediaMuxer` ; mise à l’échelle, rotation et format d’image sur le GPU |
  | FFmpeg avec encodeur matériel | Mode matériel, tous les autres conteneurs | `h264/hevc/av1/vp8/vp9/mpeg4_mediacodec` |
  | FFmpeg sur le CPU | Mode logiciel, codecs sans perte, repli | libx264, libx265, libaom-av1, libvpx, libxvid, libkvazaar, mpeg2video, wmv2 … |

  *Automatique* choisit la voie la plus rapide qui fonctionne et relance sur le CPU si la voie
  matérielle échoue (désactivable).
- **Barre de progression** avec pourcentage, temps écoulé et temps restant estimé – pour toute la
  file d’attente et pour le fichier en cours, dans l’application et dans la notification.
- **Travail en arrière-plan** dans un service de premier plan avec pause, passer et arrêter dans
  la notification. Android limite ce travail à environ six heures ; ensuite la file s’interrompt
  et peut être reprise dans l’application.
- **11 langues** : anglais, allemand, chinois mandarin, hindi, espagnol, français, arabe standard,
  bengali, portugais, russe, ourdou. Un écran de choix de la langue apparaît au premier
  démarrage ; la langue se change à tout moment dans les paramètres (liste repliée par défaut).
- **Journal de débogage** en `.txt` (menu → Journal de débogage : afficher, partager, enregistrer
  sous, supprimer). Actif 24 heures après l’installation, ensuite seulement pendant la première
  minute après chaque démarrage. Dans les paramètres : *Activer immédiatement* (jusqu’à la
  fermeture de l’application), minutes après chaque démarrage, *Journaliser en permanence*.
- Boutons **Réinitialiser** (liste de fichiers, repères de montage, options d’export, file
  d’attente) et **Quitter** sur chaque onglet.

## Formats pris en charge

**Vidéo** – H.264/AVC, H.265/HEVC, AV1, APV, VP9, VP8, MPEG-4 Part 2, MPEG-2, VC-1 (import
uniquement), WMV, ProRes, FFV1. L’APV est décodé par FFmpeg mais ne peut être écrit que par un
encodeur matériel de l’appareil, s’il en possède un.

**Audio** – AAC-LC, HE-AAC, HE-AACv2, Opus, MP3, FLAC, PCM (16/24/32 bits), Vorbis, AC-3, E-AC-3,
ALAC, WMA. Le HE-AAC est produit par l’encodeur AAC de l’appareil puis placé sans réencodage dans
le conteneur cible.

**Conteneurs** – MP4, M4A, MKV, WebM, MOV, 3GP, AVI, MPEG-TS, M2TS, OGG, WAV, FLAC, MP3,
AAC/ADTS, ASF/WMV.

## Accès au stockage

Avec l’*accès à tous les fichiers*, l’application travaille sur de vrais chemins : lecture et
écriture les plus rapides, et sans dossier de sortie le résultat est enregistré à côté du fichier
source. Sans cet accès, tout passe par le sélecteur de fichiers du système ; FFmpeg écrit d’abord
dans le cache de l’application, puis le fichier terminé est copié dans le dossier de sortie choisi.

## Compilation

Prérequis : JDK 17 ou plus récent, Android SDK 36.

```
./gradlew assembleGithubRelease        # APK par ABI dans app/build/outputs/apk/github/release
./gradlew testGithubDebugUnitTest      # tests unitaires et d’interface (Robolectric)
```

Pour signer avec votre propre clé, créez à côté de `app/` un dossier `Signaturschluessel/` avec le
keystore et un fichier `github-signing.properties` :

```
storeFile=your-key.jks
storePassword=…
keyAlias=…
keyPassword=…
```

Sans ce fichier, la version release est signée avec la clé de débogage. Le dossier est exclu par
`.gitignore`.

## Structure du projet

```
core/      journal et règles du journal, paramètres, langue, temps restant, stockage, formats
model/     registre des codecs et conteneurs, paramètres d’export et de montage
engine/    analyse de l’appareil, ffprobe, arguments FFmpeg, exécution des tâches,
           encodeur HE-AAC, chaîne MediaCodec, pont OpenGL
queue/     modèle de tâche, file d’attente avec chronométrage, service de premier plan
ui/        interface Compose (progression, choix de la langue, écrans)
```

## Licence

[GNU General Public License v3.0](LICENSE). L’application intègre une version GPL de FFmpeg
(`ffmpeg-kit-full-gpl`) ; l’application dans son ensemble est donc distribuée sous GPL-3.0.
