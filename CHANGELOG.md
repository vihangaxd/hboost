# Changelog

## v1.3.0

- **Custom ping URL:** set any site to ping instead of
  `selfcare.hutch.lk` (bare domains like `google.com` work; https:// is
  added automatically), with a one-tap reset back to Hutch. Changing the
  URL while running switches the target immediately, and each log line
  now shows which host was pinged — handy for testing whether the boost
  needs the Hutch site specifically or just any keep-alive traffic.
- **Logo-only header:** the top of the main screen is now just the
  HBoost logo, no title/subtitle text.
- **Heartbeat splash:** opening the app plays a brief logo heartbeat
  wiggle before revealing the main screen.
- **Themed app icon:** the home-screen icon now follows the system
  theme — white logo on a near pitch-black background in dark theme,
  near-black logo with an orange pulse on white in light theme. (Some
  launchers cache icons or only theme the monochrome icon, so it may
  need a launcher restart/reinstall to refresh.)

## v1.2

- **Lighter on battery:** light mode reuses the keep-alive connection
  instead of a fresh DNS/TCP/TLS handshake every ping; exact timing
  (continuous wake lock) is now off by default; the notification updates
  less often; new 2m interval option.
- **Full page load mode:** new Mode toggle — Light ping (tiny HEAD
  request, default) or Full page load (GET that downloads the whole page
  body, with the downloaded size shown in the log and stats).
- **Hutch-style icon and UI:** new adaptive icon (bold white H with a
  pulse line on Hutch orange, plus a monochrome themed-icon version) and
  an orange/black/white UI with an HBOOST header banner.

## v1.1

- Quick Settings tile to start/stop pinging from the notification shade,
  showing running state and interval.

## v1.0

- First release: background foreground-service ping to
  selfcare.hutch.lk with status, counts, recent-pings log, interval
  options, exact timing, start-after-reboot, and battery-exemption
  helper.
