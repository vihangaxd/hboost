# HBoost

Lightweight Android app that pings Hutch websites to get better network
speed on Hutch SIMs. It runs in the background and pings
**https://selfcare.hutch.lk/** on an interval you choose (default: every
30 seconds). Since v1.3.0 the ping URL is editable, so you can point it
at any other site (e.g. `google.com`) to compare.

> Not affiliated with Hutch. Use at your own risk; pinging uses a small
> amount of data and battery.

## What it does

- **Custom ping URL** (v1.3.0): type any site under **Ping URL** (a bare
  domain like `google.com` is fine — https:// is added for you) and tap
  **Apply URL**, or **Reset to Hutch** for the default
  `selfcare.hutch.lk`. Applying while running switches the target
  immediately, and each log line shows the host that was pinged. This
  makes it easy to test whether the speed boost needs the Hutch site
  specifically or just any keep-alive traffic.
- **Light ping mode (default):** a lightweight HTTPS `HEAD` request to
  the ping URL over a reused keep-alive connection, so most pings
  skip the DNS/TCP/TLS handshake entirely — very light on data and battery.
- **Full page load mode:** a `GET` request that downloads the full page
  body every ping (size shown in the log). More data and battery, but the
  strongest traffic. Toggle it in the app under **Mode**.
- Runs as a **foreground service**, which is how Android allows reliable
  background work. That means a persistent notification stays visible while
  it runs, showing the last result (HTTP code + latency) with a **Stop**
  button.
- The app screen shows live status, total/OK/failed counts, last ping, and
  a recent-pings log.
- Interval options: 10s, 30s, 1m, 2m, 5m.
- **Themed app icon** (v1.3.0): follows the system theme — white logo
  on near pitch-black in dark theme, near-black logo with an orange
  pulse on white in light theme. Some launchers cache icons or only
  theme the monochrome icon, so a launcher restart/reinstall may be
  needed for it to refresh.
- **Quick Settings tile** (v1.1): add the HBoost tile via the shade's
  edit button to start/stop pinging without opening the app. The tile
  shows whether it's running and the current interval.
- Options:
  - **Exact timing** (off by default since v1.2): holds a partial wake
    lock so pings keep firing on schedule with the screen off. Heavy on
    battery — leave it off unless pings are being delayed while the
    phone sleeps.
  - **Start automatically after reboot** (off by default).
  - **Allow unrestricted battery use** button: recommended, so Android /
    your phone maker doesn't kill HBoost in the background.

A ping counts as OK when the server replies with HTTP 200–399. Any other
HTTP code, or a network error, is logged as failed with the reason.

## Install

1. Download `HBoost.apk` from the
   [Releases page](https://github.com/vihangaxd/hboost/releases), copy it
   to your phone, and open it.
2. Allow installing from that source when Android asks ("Install unknown
   apps"). This is a personally signed debug build, not a Play Store app.
3. Open HBoost, tap **Allow unrestricted battery use**, then
   **Start pinging**. Allow notifications when asked so you can see the
   status/Stop control.
4. Leave it — it keeps pinging with the screen off until you tap Stop
   (in the app or in the notification).

Requires Android 8.0 (API 26) or newer.

## Privacy

HBoost has no account, no analytics, and no server of its own. The only
network traffic it makes is the ping to the URL you set
(`selfcare.hutch.lk` by default). Stats and the log are stored only on
the phone.

## Build from source

Option A — Android Studio: open this folder, let it sync, Run / Build APK.

Option B — command line (JDK 17 + Android SDK with `platforms;android-34`
and `build-tools;34.0.0`):

```bash
export ANDROID_SDK_ROOT="$HOME/Android/Sdk"
./build-apk.sh   # produces ./HBoost.apk
```

Package: `lk.vihanga.hboost` · Version 1.3.0 (5) · minSdk 26 · targetSdk 34

## License

[MIT](LICENSE)
