# Android agent

Kotlin Android Studio project that brings an Android device onto a Zscaler
tenant via Android's built-in IKEv2 / IPSec platform VPN. See
[`../docs/architecture.md`](../docs/architecture.md) for the design and
[`../docs/limitations.md`](../docs/limitations.md) for what this is and isn't.

## Requirements

- Android Studio Giraffe or newer (AGP 8.5.x).
- JDK 17.
- A device or emulator on **Android 11 (API 30) or newer** — `Ikev2VpnProfile`
  is API 30+.
- The `server/` Flask service running and reachable.

## Build

```bash
cd android
./gradlew :app:assembleDebug    # or open in Android Studio
```

(You'll need to run `gradle wrapper` once locally if a wrapper isn't
checked in.)

## Configure

Edit `app/src/main/res/values/strings.xml`:

```xml
<string name="enrollment_base_url">https://your-server.example.com:8443</string>
<string name="enrollment_bearer">your-token</string>
```

For production, replace the static bearer with an OIDC access token obtained
during sign-in, and pin the server certificate via
`network_security_config.xml`.

## What's in the box

| File / class                                     | Purpose                                         |
|--------------------------------------------------|-------------------------------------------------|
| `ui/MainActivity.kt`                             | UI: enroll, connect, disconnect, forget.        |
| `api/EnrollmentApi.kt`                           | OkHttp+Moshi client for the server.             |
| `policy/SecureStore.kt`                          | Encrypted persistence (Android Keystore).       |
| `policy/PolicyRefreshWorker.kt`                  | Periodic policy refresh via WorkManager.        |
| `tunnel/ZscalerVpnController.kt`                 | Builds/starts/stops the platform IKEv2 profile. |
| `tunnel/ZscalerVpnService.kt`                    | `VpnService` lifecycle + foreground notif.      |
