# SoulBrowser

A light Android browser with the ad blocking built into the app instead of outside it.

## Why

Chrome is heavy on a 4 GB phone, and a DNS- or VPN-level filter is visible to sites: they see a
filtered connection and refuse to work until it is turned off. SoulBrowser blocks inside its own
WebView, so there is no VPN, no DNS change and no external app for a site to notice.

## How the blocking works

1. **Network layer.** Every request a page makes passes through `shouldInterceptRequest` in
   `SoulWebViewClient`. A request whose host (or a parent of it) is on the bundled list, or whose
   path matches a path rule, never leaves the phone: the app answers it itself with an empty
   response carrying the content type the page asked for. No failed request, no 204.
2. **Element rules.** After the page loads, `Cosmetic` empties the ad containers instead of
   hiding or removing them, and leaves bait elements (`adsbox`, `ad-banner`, ...) off-screen with a
   real size, so the checks most sites run see an unfilled ad slot rather than a blocker.
3. **No identity.** No extension surface, no injected blocker header, no custom user agent that
   announces a blocker.

The filter data is compiled from EasyList and EasyPrivacy (`filters_src/build_filters.py`) into
`app/src/main/assets/filters/soulbrowser-filters.txt`, and can be updated from the network in
Settings.

## Limits, honestly

* A site that verifies its own ad script actually executed (checking for a global the script
  defines) can still tell the request came back empty.
* Server-side ad insertion cannot be blocked at all.
* Google sign-in refuses WebView-based browsers, so some Google flows will not work.
* Nothing is 100%: this defeats the common checks, not every site in the world.

## Build

```bash
gradle :app:testDebugUnitTest
gradle :app:assembleRelease
```

CI signs the release APK with the repository's keystore secrets; a `v*` tag publishes the APK.

## Credits

AHMED ADEL · Soul Technologies

## Licence

SoulBrowser is free software under the GNU General Public License, version 3. The full text is in
`LICENSE`.

It includes [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor), also GPLv3, which
resolves the streams for the built-in YouTube search and player. Its licence and credit are shown in
the app's About screen.
