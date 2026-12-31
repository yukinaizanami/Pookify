<p align="center">
  <img src="docs/assets/pookify-banner.jpg" alt="Pookify" width="380" />
</p>

<h1 align="center">Pookify</h1>
<p align="center">
  Sakura-themed open-source music player for <strong>Android (.apk)</strong> · Desktop builds available at <a href="https://github.com/yukinaizanami/Pookify-Desktop"><strong>Pookify-Desktop</strong></a><br />
  By <strong>Yukina Izanami</strong> · <a href="https://discord.gg/jstD5Xfpen">Pookify Support (Discord)</a> · <a href="https://github.com/yukinaizanami/Pookify">GitHub</a> · <a href="https://github.com/yukinaizanami/Pookify/releases">Releases</a> · <a href="https://www.instagram.com/yukinaizanami">@yukinaizanami</a> · <a href="https://kinioto-anime.com/en/">kinioto-anime.com/en/</a> · <a href="https://buymeacoffee.com/yukinaizanami">Buy Me a Coffee</a>
</p>

---

## ✨ Features

- **Sakura Base Theme & Custom Pookify Logo** — Soft sakura pink (`#F9A8D4` → `#C4B5FD`) default theme, Pure Black OLED toggle, custom color picker, and custom Pookify icons across the entire app.
- **No Startup Guide** — Opens straight into the music player with legacy onboarding / tour popups bypassed.
- **Poweramp-Style Audio Engine & Fidelity Score**
  - Live **0–100 Fidelity Score** with codec, bit depth, sample rate, bitrate, channels, and anti-clip headroom readout.
  - Compact tappable **Fidelity Badge** directly on the **Now Playing** screen (e.g., `FLAC 24/96 • 96`).
  - Interactive **Bass & Treble rotary knobs** (drag vertically, double-tap to reset to `0.0 dB`).
  - **32-bit Float / Hi-Res DSP**, **Preamp Anti-Clip Limiter**, and **Auto-EQ per Output Device** toggles.
  - Quick **Stereo Width**, **Sub Bass**, **Reverb**, and **Crossfeed** chips + one-tap **Clarity / Hi-Fi / Punch / Bit-Exact** presets.
- **Legal FLAC / Lossless Mode** — Detects local `.flac`, `.alac`, `.wav`, and `.aiff` files via Media3 & `MediaExtractor`, with a curated directory of legal DRM-free FLAC stores (Bandcamp, Qobuz Store, 7digital, HDtracks, Internet Archive, Free Music Archive).
- **Spotify Playlist Import & Track ID Caching** — Extracts official Spotify track IDs from imported playlists and stores them for Discord Rich Presence.
- **Discord Rich Presence (Spotify Song ID & Name)** — Toggle **Use Spotify Song Name & ID**, toggle **Show Spotify Song ID**, manually link any playing track via Spotify URL/ID (oEmbed lookup), and use `{spotify.id}`, `{spotify.name}`, and `{spotify.url}` in templates.
- **Fixed YouTube / Google Login** — Enables DOM storage & third-party cookies, cleans WebView User-Agent, safely guards JS reads, merges cross-subdomain YouTube cookies, and mirrors `__Secure-3PAPISID` / `__Secure-1PAPISID` into `SAPISID`.
- **Pookify Together & Pookify Wrap** — Fully rebranded UI labels across all 65 localized string packs, plus automatic server fallback for Pookify Together.
- **Custom Download Folder (SAF)** — Choose your own folder in **Settings → Storage** to save downloaded songs directly.
- **Discord Listen Button Platform** — Choose **YouTube Music**, **Spotify**, or **Apple Music** for your Discord Rich Presence listen button, plus optional Token Login and custom Discord App ID support.
- **Android Auto** — Built-in media browse tree and playback support for Android Auto.

---

## 🎬 Demo

<p align="center">
  <video src="https://github.com/yukinaizanami/Pookify/raw/main/docs/assets/pookify-demo.mp4" width="320" controls="controls" muted="muted"></video>
</p>

> [Watch / Download Pookify Demo (`docs/assets/pookify-demo.mp4`)](docs/assets/pookify-demo.mp4)

---

## 📸 Screenshots

| Home | Now Playing | Equalizer & Fidelity Score | Settings |
| :---: | :---: | :---: | :---: |
| <img src="docs/assets/home.png" alt="Home" width="200" /> | <img src="docs/assets/player.png" alt="Now Playing" width="200" /> | <img src="docs/assets/equalizer.png" alt="Equalizer" width="200" /> | <img src="docs/assets/settings.png" alt="Settings" width="200" /> |

---

## 🛠️ Build From Source

### Android (`.apk`)
Requires **OpenJDK 21** and **Android SDK 37.0** (`platforms;android-37.0`, `build-tools;36.0.0`).
```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk
./gradlew assembleFossDebug
```
Output: `app/build/outputs/apk/foss/debug/app-foss-debug.apk`

---

## ☕ Support & Links

- **Pookify Support (Discord):** [discord.gg/jstD5Xfpen](https://discord.gg/jstD5Xfpen)
- **GitHub (Android APK):** [yukinaizanami/Pookify](https://github.com/yukinaizanami/Pookify)
- **GitHub (Desktop — DMG / EXE / AppImage / DEB / RPM / TAR.GZ):** [yukinaizanami/Pookify-Desktop](https://github.com/yukinaizanami/Pookify-Desktop)
- **Releases:** [Download latest APK](https://github.com/yukinaizanami/Pookify/releases)
- **Instagram:** [@yukinaizanami](https://www.instagram.com/yukinaizanami)
- **Website:** [kinioto-anime.com/en/](https://kinioto-anime.com/en/)
- **Buy Me a Coffee:** [buymeacoffee.com/yukinaizanami](https://buymeacoffee.com/yukinaizanami)

---

## 📄 License

Free and open source under the **GNU General Public License v3.0** — see [LICENSE](LICENSE) and [NOTICE](NOTICE) for full license terms and upstream open-source copyright notices.

---

<p align="center">
  <img src="docs/assets/pookify-promo-2.jpg" alt="Pookify Promo" width="360" />
</p>
