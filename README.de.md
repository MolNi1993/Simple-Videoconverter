<p align="center">
  <img src="docs/icon.png" width="112" alt="App-Symbol von Simple Videoconverter">
</p>

<h1 align="center">Simple Videoconverter</h1>

<p align="center">
  <b>Offline-Konverter für Video und Audio mit einfachem Videoschnitt für Android.</b><br>
  Hardware-Kodierung · FFmpeg 8.1 · Trimmen, Teilen, Zusammenfügen · 11 Sprachen
</p>

<p align="center">
  <a href="LICENSE"><img alt="Lizenz: GPL-3.0" src="https://img.shields.io/badge/License-GPL--3.0-blue"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84">
  <a href="../../releases/latest"><img alt="Version 2.0" src="https://img.shields.io/badge/Version-2.0-success"></a>
  <img alt="Keine Internet-Berechtigung" src="https://img.shields.io/badge/Internet-not%20required-lightgrey">
</p>

<p align="center">
  <a href="README.md">English</a> ·
  <a href="README.fr.md">Français</a> ·
  <b>Deutsch</b> ·
  <a href="README.ru.md">Русский</a> ·
  <a href="README.zh.md">中文</a> ·
  <a href="README.hi.md">हिन्दी</a>
</p>

---

Simple Videoconverter (auf dem Gerät als **Vidconvert** angezeigt) wandelt Video- und
Audiodateien vollständig auf dem Gerät um. Wo es geht, nutzt die App die Hardware-Encoder des
Telefons, für alles andere FFmpeg – ohne Konto, ohne Upload, ohne Internet-Berechtigung.

**Download:** Die APK liegt auf der [Releases-Seite](../../releases/latest). Benötigt Android 8.0 oder neuer.

<p align="center">
  <img src="docs/screenshots/de/1-convert.png" width="260" alt="Reiter Konvertieren mit Fortschrittsleiste">
  <img src="docs/screenshots/de/2-queue.png" width="260" alt="Warteschlange mit laufenden und fertigen Aufträgen">
  <img src="docs/screenshots/de/3-settings.png" width="260" alt="Einstellungen mit Sprache und Arbeitsmodus">
</p>

## Funktionen

- **Konvertieren**: einzelne Dateien, viele Dateien auf einmal oder ganze Ordner (auf Wunsch mit
  Unterordnern).
- **Schnitt**: trimmen, Bereiche herausschneiden, an gewählten Punkten oder gleichmäßig teilen,
  Dateien zusammenfügen.
- **Drei Wege, pro Datei gewählt**
  | Weg | Wann | Womit |
  |---|---|---|
  | Native Hardware-Pipeline | Hardware-Modus, Ziel MP4/WebM/3GP, Codec mit Geräte-Encoder | `MediaCodec` → OpenGL ES → `MediaCodec` → `MediaMuxer`; Skalierung, Drehung und Seitenverhältnis auf der GPU |
  | FFmpeg mit Hardware-Encoder | Hardware-Modus, alle übrigen Container | `h264/hevc/av1/vp8/vp9/mpeg4_mediacodec` |
  | FFmpeg auf der CPU | Software-Modus, verlustfreie Codecs, Rückfallebene | libx264, libx265, libaom-av1, libvpx, libxvid, libkvazaar, mpeg2video, wmv2 … |

  *Automatisch* wählt den schnellsten funktionierenden Weg und wiederholt den Auftrag auf der
  CPU, wenn der Hardware-Weg scheitert (abschaltbar).
- **Fortschrittsleiste** mit Prozent, vergangener Zeit und geschätzter Restzeit – für die ganze
  Warteschlange und für die aktuelle Datei, in der App und in der Benachrichtigung.
- **Hintergrundarbeit** in einem Vordergrunddienst mit Pause, Überspringen und Stopp in der
  Benachrichtigung. Android begrenzt diese Arbeit auf etwa sechs Stunden; danach hält die
  Warteschlange an und lässt sich in der App fortsetzen.
- **11 Sprachen**: Englisch, Deutsch, Mandarin (Chinesisch), Hindi, Spanisch, Französisch,
  Hocharabisch, Bengali, Portugiesisch, Russisch, Urdu. Beim ersten Start erscheint eine
  Sprachauswahl; in den Einstellungen lässt sich die Sprache jederzeit ändern (die Liste ist
  standardmäßig eingeklappt).
- **Debug-Protokoll** als `.txt` (Menü → Debug-Protokoll: anzeigen, teilen, speichern unter,
  löschen). Nach der Installation 24 Stunden aktiv, danach nur in der ersten Minute nach jedem
  App-Start. In den Einstellungen: *Jetzt sofort aktivieren* (bis zum Beenden der App), Minuten
  nach jedem Start, *Dauerhaft protokollieren*.
- Knöpfe **Zurücksetzen** (Dateiliste, Schnittmarken, Exporteinstellungen, Warteschlange) und
  **Beenden** auf jedem Reiter.

## Unterstützte Formate

**Video** – H.264/AVC, H.265/HEVC, AV1, APV, VP9, VP8, MPEG-4 Part 2, MPEG-2, VC-1 (nur Import),
WMV, ProRes, FFV1. APV wird von FFmpeg dekodiert, aber nur über einen Hardware-Encoder des Geräts
geschrieben, sofern vorhanden.

**Audio** – AAC-LC, HE-AAC, HE-AACv2, Opus, MP3, FLAC, PCM (16/24/32 Bit), Vorbis, AC-3, E-AC-3,
ALAC, WMA. HE-AAC entsteht über den AAC-Encoder des Geräts und wird ohne Neukodierung in den
Zielcontainer übernommen.

**Container** – MP4, M4A, MKV, WebM, MOV, 3GP, AVI, MPEG-TS, M2TS, OGG, WAV, FLAC, MP3,
AAC/ADTS, ASF/WMV.

## Speicherzugriff

Mit *Zugriff auf alle Dateien* arbeitet die App auf echten Pfaden: schnellstes Lesen und
Schreiben, und ohne Ausgabeordner landet das Ergebnis neben der Eingabe. Ohne diesen Zugriff läuft
alles über die Dateiauswahl des Systems; FFmpeg schreibt zuerst in den App-Cache, die fertige
Datei wird in den gewählten Ausgabeordner kopiert.

## Bauen

Voraussetzungen: JDK 17 oder neuer, Android SDK 36.

```
./gradlew assembleGithubRelease        # APKs je ABI in app/build/outputs/apk/github/release
./gradlew testGithubDebugUnitTest      # Unit- und Oberflächentests (Robolectric)
```

Zum Signieren mit einem eigenen Schlüssel neben `app/` einen Ordner `Signaturschluessel/` mit dem
Keystore und einer Datei `github-signing.properties` anlegen:

```
storeFile=your-key.jks
storePassword=…
keyAlias=…
keyPassword=…
```

Ohne diese Datei wird der Release-Build mit dem Debug-Schlüssel signiert. Der Ordner ist per
`.gitignore` ausgeschlossen.

## Projektstruktur

```
core/      Protokoll und Protokollregeln, Einstellungen, Sprache, Restzeit, Speicher, Formate
model/     Codec- und Containerregistry, Export- und Schnittparameter
engine/    Geräteanalyse, ffprobe, FFmpeg-Argumente, Auftragsausführung,
           HE-AAC-Encoder, MediaCodec-Pipeline, OpenGL-Brücke
queue/     Auftragsmodell, Warteschlange mit Zeitmessung, Vordergrunddienst
ui/        Compose-Oberfläche (Fortschritt, Sprachwahl, Bildschirme)
```

## Lizenz

[GNU General Public License v3.0](LICENSE). Die App enthält eine GPL-Fassung von FFmpeg
(`ffmpeg-kit-full-gpl`); die App als Ganzes steht daher unter der GPL-3.0.
