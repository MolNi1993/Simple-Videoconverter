<p align="center">
  <img src="docs/icon.png" width="112" alt="Simple Videoconverter 应用图标">
</p>

<h1 align="center">Simple Videoconverter</h1>

<p align="center">
  <b>适用于 Android 的离线视频和音频转换器，附带简单的视频剪辑功能。</b><br>
  硬件编码 · FFmpeg 8.1 · 修剪、分割、合并 · 11 种语言
</p>

<p align="center">
  <a href="LICENSE"><img alt="许可证：GPL-3.0" src="https://img.shields.io/badge/License-GPL--3.0-blue"></a>
  <img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84">
  <a href="../../releases/latest"><img alt="版本 2.0" src="https://img.shields.io/badge/Version-2.0-success"></a>
  <img alt="无需联网权限" src="https://img.shields.io/badge/Internet-not%20required-lightgrey">
</p>

<p align="center">
  <a href="README.md">English</a> ·
  <a href="README.fr.md">Français</a> ·
  <a href="README.de.md">Deutsch</a> ·
  <a href="README.ru.md">Русский</a> ·
  <b>中文</b> ·
  <a href="README.hi.md">हिन्दी</a>
</p>

---

Simple Videoconverter（在手机上显示为 **Vidconvert**）完全在设备上转换视频和音频文件。
它尽可能使用手机的硬件编码器，其余工作交给 FFmpeg——无需账号，不上传文件，也没有联网权限。

**下载：** APK 位于 [Releases 页面](../../releases/latest)。需要 Android 8.0 或更高版本。

<p align="center">
  <img src="docs/screenshots/zh/1-convert.png" width="260" alt="带进度条的转换标签页">
  <img src="docs/screenshots/zh/2-queue.png" width="260" alt="包含进行中和已完成任务的队列">
  <img src="docs/screenshots/zh/3-settings.png" width="260" alt="包含语言和工作模式的设置">
</p>

## 功能

- **转换**单个文件、一次转换多个文件或整个文件夹（可包含子文件夹）。
- **剪辑**：修剪、剪除片段、在指定位置或按等长分割、合并文件。
- **三种方式，按文件自动选择**
  | 方式 | 何时 | 如何 |
  |---|---|---|
  | 原生硬件管线 | 硬件模式，目标为 MP4/WebM/3GP，且设备有该编码器 | `MediaCodec` → OpenGL ES → `MediaCodec` → `MediaMuxer`；缩放、旋转和宽高比在 GPU 上处理 |
  | FFmpeg 配合硬件编码器 | 硬件模式，其他所有容器 | `h264/hevc/av1/vp8/vp9/mpeg4_mediacodec` |
  | FFmpeg 使用 CPU | 软件模式、无损编解码器、回退 | libx264、libx265、libaom-av1、libvpx、libxvid、libkvazaar、mpeg2video、wmv2 … |

  *自动* 模式会选择最快的可行方式；硬件方式失败时会用 CPU 重试（可关闭）。
- **进度条**显示百分比、已用时间和预计剩余时间——针对整个队列和当前文件，在应用和通知中都可见。
- **后台运行**：前台服务，可在通知中暂停、跳过和停止。Android 将此类工作限制在约六小时；
  之后队列会暂停，可在应用中继续。
- **11 种语言**：英语、德语、普通话（中文）、印地语、西班牙语、法语、现代标准阿拉伯语、孟加拉语、
  葡萄牙语、俄语、乌尔都语。首次启动时会出现语言选择；之后可随时在设置中更改（列表默认折叠）。
- **调试日志**为 `.txt` 文件（菜单 → 调试日志：查看、分享、另存为、删除）。安装后 24 小时内启用，
  之后仅在每次启动应用后的第一分钟内启用。设置中可选择：*立即启用*（直到关闭应用）、每次启动后的
  分钟数、*始终记录日志*。
- 每个标签页上都有 **重置**（文件列表、剪辑标记、导出选项、队列）和 **退出** 按钮。

## 支持的格式

**视频** – H.264/AVC、H.265/HEVC、AV1、APV、VP9、VP8、MPEG-4 Part 2、MPEG-2、VC-1（仅导入）、
WMV、ProRes、FFV1。APV 由 FFmpeg 解码，但只能由设备的硬件编码器（如有）写入。

**音频** – AAC-LC、HE-AAC、HE-AACv2、Opus、MP3、FLAC、PCM（16/24/32 位）、Vorbis、AC-3、E-AC-3、
ALAC、WMA。HE-AAC 由设备的 AAC 编码器生成，然后无需重新编码放入目标容器。

**容器** – MP4、M4A、MKV、WebM、MOV、3GP、AVI、MPEG-TS、M2TS、OGG、WAV、FLAC、MP3、AAC/ADTS、ASF/WMV。

## 存储访问

获得*所有文件访问权限*后，应用直接使用真实路径：读写最快；未设置输出文件夹时，结果保存在源文件旁边。
没有该权限时，一切都通过系统文件选择器进行；FFmpeg 先写入应用缓存，完成后再复制到所选输出文件夹。

## 构建

要求：JDK 17 或更高版本，Android SDK 36。

```
./gradlew assembleGithubRelease        # 各 ABI 的 APK 位于 app/build/outputs/apk/github/release
./gradlew testGithubDebugUnitTest      # 单元测试和界面测试（Robolectric）
```

如需用自己的密钥签名，请在 `app/` 旁边创建 `Signaturschluessel/` 文件夹，放入密钥库和
`github-signing.properties` 文件：

```
storeFile=your-key.jks
storePassword=…
keyAlias=…
keyPassword=…
```

没有该文件时，发布版本使用调试密钥签名。该文件夹已通过 `.gitignore` 排除。

## 项目结构

```
core/      日志及日志规则、设置、语言、剩余时间估算、存储、格式化
model/     编解码器和容器注册表、导出和剪辑参数
engine/    设备分析、ffprobe、FFmpeg 参数、任务执行、
           HE-AAC 编码器、MediaCodec 管线、OpenGL 桥接
queue/     任务模型、带计时的队列、前台服务
ui/        Compose 界面（进度面板、语言选择、各页面）
```

## 许可证

[GNU 通用公共许可证 v3.0](LICENSE)。本应用包含 GPL 版本的 FFmpeg（`ffmpeg-kit-full-gpl`），
因此整个应用以 GPL-3.0 发布。
