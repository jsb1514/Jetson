# Zscaler Android Agent (open scaffold)

An open-source scaffold for an Android "client connector"-style agent that brings
Android devices onto a Zscaler tenant in a way analogous to the official Windows /
macOS Zscaler Client Connector (ZCC).

This project is **not** an official Zscaler product and **does not** reimplement
ZCC's proprietary `Z-Tunnel 2.0` protocol. See
[`docs/limitations.md`](docs/limitations.md) for an honest discussion of what is
and isn't possible.

## What this repo gives you

```
zscaler-android-agent/
├── server/    Python enrollment / policy service that uses zscaler-sdk-python
│              to talk to ZCC + ZIA management APIs.
├── android/   Kotlin Android Studio project. Uses Android's built-in IKEv2
│              platform VPN (Ikev2VpnProfile + VpnService) to terminate into a
│              Zscaler ZIA IPSec ZEN node.
└── docs/      Architecture notes and limitations.
```

The architecture is:

```
   ┌──────────────────┐    HTTPS    ┌─────────────────────────────┐
   │  Android Agent   │ ──────────► │  Enrollment Server (Python) │
   │  (this repo)     │   /enroll   │  zscaler-sdk-python          │
   │                  │   /policy   │   ├── ZCC  (devices, posture)│
   │                  │   /forget   │   ├── ZIA  (VPN creds, PAC)  │
   └────────┬─────────┘             │   └── ZPA  (app segments)    │
            │                       └────────────┬────────────────┘
            │                                    │ REST
            │                                    ▼
            │                       ┌─────────────────────────────┐
            │                       │   Zscaler Cloud (admin)     │
            │                       └─────────────────────────────┘
            │
            │  IKEv2 / IPSec  (Android platform VPN)
            ▼
   ┌─────────────────────────────────────────────────────────────┐
   │                Zscaler ZIA Public Service Edge (ZEN)        │
   │                user traffic inspected & forwarded           │
   └─────────────────────────────────────────────────────────────┘
```

## Why a server in the middle?

The Zscaler management APIs require partner / admin credentials (ZCC API key,
ZIA admin user, ZPA client secret). Those must **never** ship inside the Android
app. The server in `server/` holds those credentials and exposes a small, scoped
HTTPS API that the Android agent calls during enrollment and policy refresh.

## Quick start

### 1. Run the enrollment server

```bash
cd server
python -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
cp config.example.yaml config.yaml   # fill in ZIA/ZCC/ZPA credentials
python app.py
```

### 2. Open the Android project

Open `android/` in Android Studio (Giraffe or newer, AGP 8.x, JDK 17). Edit
`android/app/src/main/res/values/strings.xml` to point at your enrollment
server. Build and run on a device with Android 10+ (API 29+, IKEv2 platform VPN
APIs require API 30+).

## License

MIT. See `LICENSE` files in subdirectories.
