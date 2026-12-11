<p align="center">
  <img src="docs/icon.png" width="112" alt="Simple Videoconverter app icon">
</p>

<h1 align="center">Simple Videoconverter</h1>

<p align="center">
  <b>Offline video and audio converter with a simple video editor for Android.</b><br>
  Hardware encoding · FFmpeg 8.1 · Trim, split, join · 11 languages
</p>

<p align="center">
  <a href="LICENSE"><img alt="License: GPL-3.0" src="https://img.shields.io/badge/License-GPL--3.0-blue"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84">
  <a href="../../releases/latest"><img alt="Version 2.0" src="https://img.shields.io/badge/Version-2.0-success"></a>
  <img alt="No internet permission" src="https://img.shields.io/badge/Internet-not%20required-lightgrey">
</p>

<p align="center">
  <b>English</b> ·
  <a href="README.fr.md">Français</a> ·
  <a href="README.de.md">Deutsch</a> ·
  <a href="README.ru.md">Русский</a> ·
  <a href="README.zh.md">中文</a> ·
  <a href="README.hi.md">हिन्दी</a>
</p>

---

Simple Videoconverter (shown on the phone as **Vidconvert**) converts video and audio files
completely on the device. It uses the phone's hardware encoders where possible and FFmpeg for
everything else – no account, no upload, no internet permission.

**Download:** the APK is on the [Releases page](../../releases/latest). Requires Android 8.0 or later.

<p align="center">
  <img src="docs/screenshots/en/1-convert.png" width="260" alt="Convert tab with progress bar">
  <img src="docs/screenshots/en/2-queue.png" width="260" alt="Queue with running and finished jobs">
  <img src="docs/screenshots/en/3-settings.png" width="260" alt="Settings with language and work mode">
</p>

## Features

- **Convert** single files, many files at once or whole folders (optionally with subfolders).
- **Edit**: trim, cut out ranges, split at chosen points or into equal parts, join files.
- **Three routes, chosen per file**
  | Route | When | How |
  |---|---|---|
  | Native hardware pipeline | Hardware mode, target MP4/WebM/3GP, codec with a device encoder | `MediaCodec` → OpenGL ES → `MediaCodec` → `MediaMuxer`; scaling, rotation and aspect ratio on the GPU |
  | FFmpeg with hardware encoder | Hardware mode, all other containers | `h264/hevc/av1/vp8/vp9/mpeg4_mediacodec` |
  | FFmpeg on the CPU | Software mode, lossless codecs, fallback | libx264, libx265, libaom-av1, libvpx, libxvid, libkvazaar, mpeg2video, wmv2 … |

  *Automatic* picks the fastest working route and retries on the CPU if the hardware route fails
  (can be turned off).
- **Progress bar** with percentage, elapsed time and estimated remaining time – for the whole
  queue and for the current file, in the app and in the notification.
- **Background work** in a foreground service with pause, skip and stop in the notification.
  Android limits this kind of work to about six hours; afterwards the queue pauses and can be
  resumed in the app.
- **11 languages**: English, German, Mandarin Chinese, Hindi, Spanish, French, Modern Standard
  Arabic, Bengali, Portuguese, Russian, Urdu. A language screen appears on first start; the
  language can be changed at any time in the settings (the list is collapsed by default).
- **Debug log** as `.txt` (menu → Debug log: view, share, save as, delete). Active for 24 hours
  after installation, afterwards only during the first minute after each app start. In the
  settings: *Activate now* (until the app is closed), minutes after each start, *Log permanently*.
- **Reset** (file list, edit marks, export options, queue) and **Exit** buttons on every tab.

## Supported formats

**Video** – H.264/AVC, H.265/HEVC, AV1, APV, VP9, VP8, MPEG-4 Part 2, MPEG-2, VC-1 (import only),
WMV, ProRes, FFV1. APV is decoded by FFmpeg but can only be written by a hardware encoder of the
device, if it has one.

**Audio** – AAC-LC, HE-AAC, HE-AACv2, Opus, MP3, FLAC, PCM (16/24/32-bit), Vorbis, AC-3, E-AC-3,
ALAC, WMA. HE-AAC is produced with the device's AAC encoder and then placed into the target
container without re-encoding.

**Containers** – MP4, M4A, MKV, WebM, MOV, 3GP, AVI, MPEG-TS, M2TS, OGG, WAV, FLAC, MP3,
AAC/ADTS, ASF/WMV.

## Storage access

With *All files access* the app works on real paths: fastest reading and writing, and without an
output folder the result is saved next to the input. Without it, everything goes through the
system file picker; FFmpeg first writes to the app cache and the finished file is copied to the
chosen output folder.

## Build

Requirements: JDK 17 or newer, Android SDK 36.

```
./gradlew assembleGithubRelease        # APKs per ABI in app/build/outputs/apk/github/release
./gradlew testGithubDebugUnitTest      # unit and UI tests (Robolectric)
```

To sign the release with your own key, create a folder `Signaturschluessel/` next to `app/` with
the keystore and a file `github-signing.properties`:

```
storeFile=your-key.jks
storePassword=…
keyAlias=…
keyPassword=…
```

Without it the release build is signed with the debug key. The folder is excluded by `.gitignore`.

## Project structure

```
core/      log and log rules, settings, language, remaining-time estimate, storage, formatting
model/     codec and container registry, export and edit parameters
engine/    device analysis, ffprobe, FFmpeg arguments, job execution,
           HE-AAC encoder, MediaCodec pipeline, OpenGL bridge
queue/     job model, queue with timing, foreground service
ui/        Compose UI (progress panel, language picker, screens)
```

## License

[GNU General Public License v3.0](LICENSE). The app bundles a GPL build of FFmpeg
(`ffmpeg-kit-full-gpl`), so the app as a whole is distributed under the GPL-3.0.
