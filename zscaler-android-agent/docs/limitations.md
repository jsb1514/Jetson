# Honest limitations

This project is a scaffold. Read this before assuming it is a drop-in replacement
for the official Zscaler Client Connector (ZCC) on Android.

## What `zscaler-sdk-python` is and is not

`zscaler-sdk-python` (https://github.com/zscaler/zscaler-sdk-python) is a Python
client for Zscaler's **administrative REST APIs**:

- ZIA  – Zscaler Internet Access admin API (locations, VPN credentials, URL
  categories, users, policies, sandbox, etc.).
- ZPA  – Zscaler Private Access admin API (app segments, server groups,
  connector groups, access policy, etc.).
- ZCC  – Zscaler Mobile Admin Portal API (list / forget enrolled devices,
  download device posture and forwarding profiles as JSON, etc.).
- ZDX / ZTW / ZWA – analytics and management surfaces.

It does **not** contain:

- The ZCC tunneling protocol (`Z-Tunnel 1.0` HTTPS-CONNECT, `Z-Tunnel 2.0`
  DTLS / proprietary framing).
- The ZCC enrollment / IdP-bound device-token exchange.
- The kernel / packet-capture driver used by Windows and macOS ZCC.

These are closed-source components of Zscaler's commercial product. Reproducing
them is outside what this project — or any third-party project — can responsibly
do.

## What this Android agent therefore actually does

Instead of pretending to be ZCC, it stands up a **standards-based** path:

1. **Enrollment** is a thin REST flow that the Android app speaks to a Python
   server you run. The server uses `zscaler-sdk-python` to:
   - Provision (or look up) a ZIA **VPN credential** of type `UFQDN` for the
     user, returning the FQDN + IPSec PSK.
   - Resolve the user's nearest ZIA **Public Service Edge** (ZEN) IPSec
     endpoint.
   - Optionally fetch the assigned **PAC URL** and forwarding profile from ZCC.
   - Optionally register a synthetic device record in ZCC.
2. **Tunneling** uses Android's first-party **IKEv2 / IPSec platform VPN**
   (`android.net.Ikev2VpnProfile`, `VpnManager.provisionVpnProfile`,
   `VpnService`). Android API 30+ ships a hardened, kernel-backed strongSwan
   tunnel. We hand it the ZEN endpoint + UFQDN + PSK that the server returned.
3. **Policy** is refreshed periodically from the server (forwarding profile,
   bypass list, posture).

Compared to ZCC this gives you:

| Capability                              | ZCC (official)              | This scaffold              |
|-----------------------------------------|-----------------------------|----------------------------|
| Per-user IdP-bound enrollment           | Yes (SAML/OIDC to ZCC)      | Out of scope (server's job)|
| Z-Tunnel 2.0 (DTLS, MASQUE-like)        | Yes                         | No                         |
| IKEv2/IPSec to ZIA ZEN                  | Optional fallback           | **Yes — the primary path** |
| Per-app routing (split tunnel)          | Yes                         | Yes (via VpnService allowed/disallowed apps) |
| PAC-driven forwarding                   | Yes                         | Partial (PAC is fetched and applied to system proxy where supported) |
| ZPA app-segment access                  | Yes                         | No (ZPA needs Z-Connector; not feasible from a third-party client) |
| Kernel packet driver                    | Yes (Win/Mac)               | N/A (Android delegates to its built-in VPN stack) |
| Device posture (compliance, jailbreak…) | Yes                         | Stub hooks only            |

## ZPA on Android

ZPA traffic requires the Zscaler Private Service Edge / Z-Connector handshake.
That handshake is proprietary and is **not** in `zscaler-sdk-python`. Do **not**
expect this scaffold to give you ZPA application access — for ZPA you must use
the official Zscaler Client Connector for Android from the Play Store.

## Production hardening still required

This is a scaffold. Before any real deployment you must:

- Put the enrollment server behind mTLS or a hardened OAuth/OIDC flow tied to
  your IdP (Okta, Entra ID, Ping). The example uses a static bearer token.
- Store the IPSec PSK in the Android Keystore, not in shared prefs.
- Implement device attestation (Play Integrity API) before the server hands out
  a ZIA credential.
- Rotate UFQDN PSKs on a schedule via the ZIA API.
- Add proper crash reporting, logging redaction, and OTA config delivery.
