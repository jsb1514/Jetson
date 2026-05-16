# Enrollment server

Small Flask service that brokers between the Android agent and Zscaler's
ZIA / ZCC management APIs using
[`zscaler-sdk-python`](https://github.com/zscaler/zscaler-sdk-python).

## Setup

```bash
python -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
cp config.example.yaml config.yaml
# edit config.yaml: ZIA admin creds, ZCC client id/secret, default ZEN, etc.
python app.py
```

## Endpoints

All endpoints require `Authorization: Bearer <token>` where `<token>` is in
`auth.bearer_tokens` of `config.yaml`. Replace the bearer-token check with a
real OIDC validator before going to production.

| Method | Path          | Description                                                |
|--------|---------------|------------------------------------------------------------|
| GET    | `/healthz`    | Liveness check.                                            |
| POST   | `/v1/enroll`  | Returns `{ ipsec: {...}, policy: {...} }` for the agent.   |
| GET    | `/v1/policy`  | Returns just the latest policy block.                      |
| POST   | `/v1/forget`  | Removes the device from ZCC and revokes its UFQDN cred.    |

## How it talks to Zscaler

```python
from zscaler import ZIA, ZCC
zia = ZIA(api_key=..., username=..., password=..., cloud="zscaler.net")
zcc = ZCC(client_id=..., client_secret=..., cloud="zscaler.net")
```

See `zscaler_client.py` for the exact calls (`zia.vpn_credentials.*`,
`zcc.devices.*`, `zcc.forwarding_profile.*`).
