# Couch Remote

A Wi-Fi TV remote for Android, built first for **Sony Bravia** TVs (around 2013 to 2016 and later),
with beta support for **Roku**, **LG webOS** and **Samsung** (2016+) TVs.

- Finds every supported TV on your Wi-Fi automatically, or you type an IP address and it works out the brand itself.
- Pairs once with a PIN shown on the TV, or with a pre-shared key.
- Power, volume (also with the phone's own volume buttons), mute, channels, arrows and OK,
  back, home, options, input, info, numbers, and play/pause/stop/rewind/fast-forward.
- Opens straight to the last TV you used.
- Updates itself from this repository's GitHub Releases. It checks on startup, and there's a
  "Check for updates" button in Settings.
- No ads, no analytics, no tracking, no accounts. It only talks to your TV and to GitHub.

---

## 1. Set up your Sony Bravia (one time)

Menu names vary a little between models. On a 2015 Android TV Bravia:

1. Press **Home** on the TV remote and open **Settings**.
2. Go to **Network > Home network setup > Remote device/Renderer** and turn on
   **Renderer function** and **Renderer access permission**.
3. Go to **Network > Home network setup > IP control**:
   - **Authentication**: choose **Normal and Pre-Shared Key**.
   - **Pre-Shared Key**: optional. Pick something like `0000`. A key never expires, so you won't
     ever need to pair again. Without one, you pair with a PIN and may need to pair again every
     few weeks.
4. To switch the TV **on** from your phone: **Settings > Network > Remote start** and turn it **On**.
   (This uses a little more standby power.)
5. Make sure the TV and your phone are on the **same Wi-Fi**.

Tip: give the TV a fixed IP address in your router's settings so the phone always finds it.

## 2. Install the app on your phone

1. On your phone, open this page:
   **https://github.com/aislopworks/TvRemote/releases/latest**
2. Tap the file ending in **.apk** (for example `couch-remote-1.0.12.apk`) to download it.
3. Open the download **from Chrome** (tap "Open" in Chrome's download bar, or Chrome menu > Downloads).
   Opening it from another app, such as Samsung's My Files, can fail with "App not installed".
   Android will ask whether your browser may install apps.
   Tap **Settings**, switch on **Allow from this source**, go back and tap **Install**.
   On a **Xiaomi, Redmi or POCO** phone, see [Installing on Xiaomi](#installing-on-xiaomi-redmi-or-poco) below if it won't install.
4. Open **Couch Remote**, tap **Add your TV**, pick your Bravia from the list and tap **Show PIN on TV**
   (or type your pre-shared key).

### Installing on Xiaomi, Redmi or POCO

Xiaomi's MIUI and HyperOS add extra checks. Needs Android 8 or newer.

1. Download the APK in **Chrome** and open it from Chrome's downloads, not from Xiaomi's File Manager.
2. When asked, allow Chrome to install apps: **Settings > Apps > Manage apps > Chrome > Install unknown apps** (on
   some versions **Settings > Privacy protection > Special permissions > Install unknown apps**) and switch it on.
3. If Xiaomi's installer runs a "security scan" and refuses, tap **Install anyway** if offered. If it says you need
   a Xiaomi account or blocks the install, switch off **Security > (gear) > Install apps > Security scan /
   Enhanced protection** (wording varies), install, then switch it back on.
4. If Google Play Protect says the app is unknown, tap **More details > Install anyway**.
5. If it still says **App not installed**, an older copy signed differently may be on the phone:
   uninstall any existing **Couch Remote** first, then try again.

### Updates

The app checks for a new version each time it opens. When one is ready it asks you, downloads it,
checks it's genuine (same signing key and checksum) and Android asks you to confirm the install.
While the update downloads and installs, the app shows an "Updating" screen and can't be used,
then it restarts on the new version.
The first time, Android also asks you to allow Couch Remote to install updates.
You can check by hand in **Settings > Check for updates**.

## 3. Other TV brands (beta)

| Brand | What to enable on the TV | Pairing |
|---|---|---|
| Roku | Settings > System > Advanced system settings > Control by mobile apps > Network access: Default/Permissive | None |
| LG webOS | Settings > Network > LG Connect Apps: On. To switch on from the phone: Mobile TV On | Accept the prompt on the TV |
| Samsung (2016+) | Settings > General > External Device Manager > Device Connection Manager: allow | Allow the prompt on the TV |

These use the same buttons as the Sony. They're marked beta because they haven't been tested on real TVs yet.

---

## For developers

### Project layout

- `core/` — plain Kotlin library, no Android code: the `TvController` interface, one controller per
  brand (`sony/`, `roku/`, `lg/`, `samsung/`), SSDP discovery, Wake-on-LAN and the GitHub Releases
  reader. Unit-tested with MockWebServer.
- `app/` — the Android app: Jetpack Compose UI, a single `MainViewModel`, encrypted storage for
  paired TVs and the self-updater.

### How the Sony connection works

- **Discovery**: SSDP `M-SEARCH` for `urn:schemas-sony-com:service:ScalarWebAPI:1` (and other brands' targets).
- **Pairing**: `POST /sony/accessControl` with `actRegister`. Without credentials the TV answers 401 and
  shows a PIN; repeating the call with `Authorization: Basic base64(":" + PIN)` returns an `auth` cookie.
  Alternatively every request carries `X-Auth-PSK: <key>`.
- **Buttons**: IRCC-IP. `POST /sony/IRCC` with a SOAP `X_SendIRCC` body. The codes come from the TV's own
  `getRemoteControllerInfo` list, with built-in standard Bravia codes as a fallback.
- **Power**: `getPowerStatus` / `setPowerStatus`, plus a Wake-on-LAN packet when the TV is asleep.

### Build

You need JDK 17 and the Android SDK (Android Studio installs both).

```sh
./gradlew :core:test            # protocol unit tests
./gradlew :app:assembleDebug    # app/build/outputs/apk/debug/app-debug.apk
```

Debug builds install as a separate app (`…tvremote.debug`) and don't self-update.

### Continuous integration and releases

`.github/workflows/build.yml` runs on every push and pull request: unit tests, Android lint and a debug
APK (downloadable from the run's **Artifacts**). On pushes to `main` it also builds a release APK signed
with the release key, writes a `.sha256` file next to it and publishes both as a GitHub Release tagged
`v1.0.<run number>`. That's what the app's updater reads.

### Publishing updates (one-time setup)

Releases need the signing key stored as two repository secrets
(**Settings > Secrets and variables > Actions > New repository secret**):

| Secret | Value |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | the release keystore (`.p12`), base64-encoded on one line |
| `RELEASE_KEYSTORE_PASSWORD` | its password (the key alias is `tvremote`) |

Keep a private backup of the keystore. Android only accepts an update signed with the same key as the
installed app, so if the key is lost, the app has to be uninstalled once and installed again.
Without the secrets, CI still builds and tests everything but doesn't publish a release.

The updater reads releases anonymously, so the repository must be public.

### Privacy and security notes

- No analytics, crash reporting, ads or third-party SDKs. Dependencies are AndroidX, Compose,
  Kotlin coroutines/serialization and OkHttp.
- Paired TVs (including PSKs, cookies and tokens) are stored in an AES-GCM file encrypted with a key that
  stays inside the Android Keystore. App backup is disabled.
- Cleartext HTTP is needed because TVs only speak HTTP on the local network. GitHub is forced to HTTPS.
- LG (port 3001) and Samsung (port 8002) use self-signed certificates. The client that accepts them
  only connects to private/local IP addresses, so it can never be used to reach the internet.
- Updates are verified three ways before install: SHA-256 checksum, same package name and newer
  version, and same signing certificate as the installed app. Android then asks the user to confirm.
