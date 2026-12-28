# Changelog

## v1.2.1

- Signed with the stable HBoost release key, so future releases install
  as updates without uninstalling first. No functional changes.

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
