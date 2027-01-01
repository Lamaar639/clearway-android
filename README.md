# Clearway

A sleek, dark-mode native Android navigation and live road-network companion app built with **Kotlin**, **Jetpack Compose**, **MapLibre Native Android**, and the **Jetpack Car App Library (Android Auto)**.

## Features

- **Dark Vector Cartography**: Custom charcoal MapLibre style (`clearway_dark_style.json`) backed by OpenFreeMap, with ambient crimson/amber traffic heat glows rendered *beneath* the road network so streets and labels stay sharp.
- **Smooth Minimalist Motion**: `560ms` EaseOutQuart animated route draw-in, inline red/amber traffic segments, 60fps bearing-smoothed vehicle puck interpolation, 3D tilted camera choreography (`0°` overview, `48°` free-drive, `54°` active nav), and critically-damped springs across floating HUD controls.
- **Dynamic Speed Limit & Sliding Red Speeding Card**: Displays the current road section's speed limit (from live OpenStreetMap `maxspeed` tags via Overpass API or dynamic sections in Drive Simulator). When exceeding the limit by at least your configured Settings threshold (`Limit / +0`, `+3`, `+5`, or `+10` mph/km/h), a smaller red current-speed card slides smoothly upward from underneath the speed limit box.
- **Live Road Network & Zero-Key Operation**:
  - Vector tiles: **OpenFreeMap**
  - Geocoding & reverse-geocoding: **Nominatim (OpenStreetMap)**
  - Multi-alternative turn-by-turn routing: **OSRM**
  - Roadworks, closures & speed limits: **Overpass API (OpenStreetMap)**
  - Optional **TomTom Traffic Incidents v5** API key configurable in Settings
  - Built-in **Drive Simulator** for testing Free Drive, turn-by-turn navigation, and reroute alerts from anywhere
- **Full Offline Mode & Persistent Caching**:
  - 250 MB MapLibre ambient vector tile/font/sprite cache + downloadable offline map regions (`Cache Area Offline`)
  - 50 MB OkHttp disk cache + atomic `filesDir` persistence for searches, 250-entry offline place index, reverse geocoding, OSRM routes (re-analyzed against active/user-reported roadworks when offline), situations, user reports, and road speed limits
  - One-tap **Offline Mode** switch in Settings and compact `"Offline · Cached"` HUD indicator
- **Android Auto Support**:
  - Renders the live dark MapLibre map, traffic glow, routes, and native dynamic speed limit / sliding red speeding card onto car radio head units via `VirtualDisplay` + `Presentation`
  - Interactive map movement via `Action.PAN`, touch drag, fling, pinch-to-zoom, and `MapActionStrip` zoom/recenter buttons
  - In-car keyboard/voice destination search (`SearchTemplate`), route alternatives (`RoutePreviewNavigationTemplate`), and roadworks list (`PlaceListNavigationTemplate`) with 1-tap reporting
  - Shared app-scoped `NavViewModel` keeping phone and car display 100% synchronized

## Build & Test

Requires JDK 17+ and Android SDK (`compileSdk 35`, `minSdk 26`).

```bash
gradle testDebugUnitTest testReleaseUnitTest
gradle lintDebug
gradle assembleDebug
```

> **Note**: `settings.gradle.kts` uses Google's official Maven Central mirror (`https://maven-central.storage-download.googleapis.com/maven2/`).

## Installing on Android Auto (Debug Builds)

1. Download the APK from the [Releases](https://github.com/Lamaar639/clearway-android/releases) page and install it on your phone.
2. Open **Android Auto settings** on your phone → tap **Version** 10 times → open **Developer settings** → enable **Unknown sources**.
3. Connect your phone to your car radio head unit or the Android Auto Desktop Head Unit (DHU).
