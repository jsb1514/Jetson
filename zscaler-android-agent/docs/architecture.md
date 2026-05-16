# Architecture

## Components

### 1. Enrollment Server (`server/`)

A small Flask app. Three responsibilities:

- **`POST /v1/enroll`** — given a user identity (bearer token in this scaffold;
  swap for OIDC in production), return a JSON body containing:
  - `ipsec.server`          — FQDN/IP of the user's assigned ZIA ZEN.
  - `ipsec.identity`        — the UFQDN identifier (e.g. `alice@vpn.acme.com`).
  - `ipsec.psk`             — the IPSec pre-shared key from ZIA.
  - `ipsec.dns`             — DNS servers to push (Zscaler resolvers).
  - `policy.pac_url`        — PAC URL from ZCC forwarding profile.
  - `policy.bypass_apps`    — list of Android package names to exclude from the
    tunnel (split-tunnel allowlist).
  - `policy.refresh_seconds`— how often the agent should re-poll `/v1/policy`.

- **`GET /v1/policy`** — returns just the policy block above, for refresh.

- **`POST /v1/forget`** — best-effort: removes the device from ZCC and (if it
  was server-provisioned) deletes the ZIA VPN credential.

The server uses `zscaler-sdk-python`:

```python
from zscaler import ZIA, ZCC

zia = ZIA(api_key=..., cloud="zscaler.net", username=..., password=...)
zcc = ZCC(client_id=..., client_secret=..., cloud="zscaler.net")

# Provision UFQDN credential (idempotent).
cred = zia.vpn_credentials.add_vpn_credential(
    type="UFQDN",
    fqdn=f"{user}@vpn.acme.com",
    pre_shared_key=secrets.token_urlsafe(24),
)

# List devices that ZCC already knows about for this user.
for d in zcc.devices.list_devices(username=user):
    ...
```

### 2. Android Agent (`android/`)

A single-activity Kotlin app, plus a `VpnService` subclass. Flow:

1. `MainActivity` → "Sign in" → calls `EnrollmentApi.enroll()` against the
   server.
2. The returned `EnrollmentResponse` is persisted in `EncryptedSharedPreferences`.
3. The user taps "Connect". The app calls
   `VpnService.prepare(this)` and, on consent, builds an
   `Ikev2VpnProfile`:
   ```kotlin
   val profile = Ikev2VpnProfile.Builder(server, identity)
       .setAuthPsk(psk.toByteArray())
       .setBypassable(true)                       // user can still bypass
       .setExcludeLocalRoutes(true)
       .setRequiresInternetValidation(false)
       .setMaxMtu(1400)
       .build()
   vpnManager.provisionVpnProfile(profile)
   vpnManager.startProvisionedVpnProfile()
   ```
4. `ZscalerVpnService` is the `android.net.VpnService` subclass that the OS
   binds to. For platform IKEv2 profiles the OS does the actual IPSec; the
   service mostly handles lifecycle, posture pings, and policy refresh.
5. A `WorkManager` periodic worker hits `/v1/policy` to refresh PAC + bypass.

### 3. Per-app split tunneling

Zscaler typically wants you to bypass the tunnel for things like Play Services,
device-vendor telemetry, and trusted enterprise apps. The agent reads
`policy.bypass_apps` and applies them via
`VpnService.Builder.addDisallowedApplication()`. (For platform IKEv2 profiles
this is exposed via `Ikev2VpnProfile.Builder` on Android 13+; we fall back to a
custom `VpnService` tunnel mode on older devices — left as a TODO in this
scaffold.)

## Sequence diagram

```
Android                 EnrollmentServer            Zscaler APIs (ZCC/ZIA)
   │   POST /v1/enroll        │                              │
   │ ─────────────────────────►                              │
   │                          │  add_vpn_credential(UFQDN)   │
   │                          │ ────────────────────────────►│
   │                          │ ◄────────────────────────────│
   │                          │  list_devices / forwarding   │
   │                          │ ────────────────────────────►│
   │                          │ ◄────────────────────────────│
   │ ◄─────────────────────────                              │
   │   { server, psk, pac, …} │                              │
   │                          │                              │
   │ provisionVpnProfile()    │                              │
   │ startProvisionedVpnProfile()                            │
   │                                                         │
   │ ═══════════════ IKEv2 / IPSec ═════════════════════════► ZIA ZEN
   │ ◄═══════════════ inspected egress ═══════════════════════
```
