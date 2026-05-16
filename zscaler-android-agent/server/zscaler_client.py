"""Thin wrapper around zscaler-sdk-python.

We isolate every call to the SDK here so the Flask app stays small and so we
can stub the SDK out in unit tests.

The SDK exposes top-level clients ``ZIA``, ``ZPA`` and ``ZCC`` (see
https://github.com/zscaler/zscaler-sdk-python). Each has product-specific
sub-resources (``zia.vpn_credentials``, ``zia.locations``,
``zcc.devices``, ...).
"""
from __future__ import annotations

import logging
import secrets
from dataclasses import dataclass
from typing import Any, Iterable

log = logging.getLogger(__name__)


@dataclass
class IpsecConfig:
    server: str
    identity: str          # the UFQDN, e.g. alice@vpn.example.com
    psk: str
    dns: list[str]


@dataclass
class PolicyConfig:
    pac_url: str | None
    bypass_apps: list[str]
    refresh_seconds: int


class ZscalerClient:
    """Wraps ZIA + ZCC. ZPA is exposed but not actually used by the Android
    agent (see docs/limitations.md)."""

    def __init__(self, cfg: dict[str, Any]):
        self._cfg = cfg
        self._zia = None
        self._zcc = None

    # ------------------------------------------------------------------ ZIA
    @property
    def zia(self):
        if self._zia is None:
            from zscaler import ZIA  # imported lazily so tests don't need network
            zia_cfg = self._cfg["zia"]
            self._zia = ZIA(
                username=zia_cfg["username"],
                password=zia_cfg["password"],
                api_key=zia_cfg["api_key"],
                cloud=zia_cfg["cloud"],
            )
        return self._zia

    # ------------------------------------------------------------------ ZCC
    @property
    def zcc(self):
        if self._zcc is None:
            from zscaler import ZCC
            zcc_cfg = self._cfg["zcc"]
            self._zcc = ZCC(
                client_id=zcc_cfg["client_id"],
                client_secret=zcc_cfg["client_secret"],
                cloud=zcc_cfg["cloud"],
            )
        return self._zcc

    # =====================================================================
    # Operations used by the enrollment server
    # =====================================================================

    def ensure_vpn_credential(self, user: str) -> IpsecConfig:
        """Idempotently ensure a UFQDN VPN credential exists for ``user`` and
        return everything the Android agent needs to bring up an IKEv2 tunnel.

        ZIA UFQDN credentials are documented under:
            POST /vpnCredentials  with type=UFQDN
        """
        zia_cfg = self._cfg["zia"]
        ipsec_cfg = self._cfg.get("ipsec", {})
        domain = zia_cfg.get("ufqdn_domain", "vpn.example.com")
        fqdn = f"{user}@{domain}"

        existing = self._find_ufqdn(fqdn)
        if existing is not None:
            psk = existing.get("pre_shared_key") or existing.get("preSharedKey")
            if not psk:
                # Some ZIA tenants don't echo the PSK back; rotate to get a fresh one.
                psk = self._rotate_psk(existing["id"])
            log.info("Reusing existing UFQDN credential id=%s for %s", existing.get("id"), fqdn)
        else:
            psk = secrets.token_urlsafe(24)
            self.zia.vpn_credentials.add_vpn_credential(
                type="UFQDN",
                fqdn=fqdn,
                pre_shared_key=psk,
                comments=f"Provisioned by zscaler-android-agent for {user}",
            )
            log.info("Provisioned new UFQDN credential for %s", fqdn)

        zen = ipsec_cfg.get("default_zen") or self._lookup_nearest_zen()
        return IpsecConfig(
            server=zen,
            identity=fqdn,
            psk=psk,
            dns=list(ipsec_cfg.get("dns", [])),
        )

    def fetch_policy(self, user: str) -> PolicyConfig:
        """Build the policy block for ``user``. PAC URL + bypass list come from
        the ZCC forwarding profile when available."""
        pac_url = None
        bypass: list[str] = list(self._cfg.get("policy", {}).get("default_bypass_apps", []))

        try:
            for fp in self.zcc.forwarding_profile.list_forwarding_profiles():
                fp_pac = fp.get("pac_url") or fp.get("pacUrl")
                if fp_pac:
                    pac_url = fp_pac
                    break
        except Exception as exc:  # pragma: no cover - depends on tenant capability
            log.warning("Unable to fetch ZCC forwarding profile: %s", exc)

        return PolicyConfig(
            pac_url=pac_url,
            bypass_apps=bypass,
            refresh_seconds=int(self._cfg.get("policy", {}).get("refresh_seconds", 900)),
        )

    def forget_device(self, user: str, device_id: str | None = None) -> None:
        """Best-effort: remove the device from ZCC and delete the user's
        ZIA UFQDN credential."""
        try:
            for d in self._iter_user_devices(user):
                if device_id and d.get("udid") != device_id:
                    continue
                self.zcc.devices.remove_devices(udids=[d["udid"]])
                log.info("Removed ZCC device udid=%s", d["udid"])
        except Exception as exc:  # pragma: no cover
            log.warning("ZCC remove failed: %s", exc)

        try:
            zia_cfg = self._cfg["zia"]
            fqdn = f"{user}@{zia_cfg.get('ufqdn_domain', 'vpn.example.com')}"
            cred = self._find_ufqdn(fqdn)
            if cred is not None:
                self.zia.vpn_credentials.delete_vpn_credential(credential_id=cred["id"])
                log.info("Deleted UFQDN credential id=%s", cred["id"])
        except Exception as exc:  # pragma: no cover
            log.warning("ZIA UFQDN delete failed: %s", exc)

    # ------------------------------------------------------------------
    # Internals
    # ------------------------------------------------------------------
    def _find_ufqdn(self, fqdn: str) -> dict | None:
        for c in self.zia.vpn_credentials.list_vpn_credentials():
            if c.get("fqdn") == fqdn or c.get("type") == "UFQDN" and c.get("fqdn") == fqdn:
                return c
        return None

    def _rotate_psk(self, credential_id: str) -> str:
        psk = secrets.token_urlsafe(24)
        self.zia.vpn_credentials.update_vpn_credential(
            credential_id=credential_id,
            pre_shared_key=psk,
        )
        return psk

    def _lookup_nearest_zen(self) -> str:
        # ZIA doesn't expose "nearest ZEN" via API; production deployments
        # typically pin a regional ZEN per location. We fall back to the
        # config-supplied default in :meth:`ensure_vpn_credential`.
        raise RuntimeError(
            "No ipsec.default_zen configured and no automatic ZEN discovery; "
            "set ipsec.default_zen in config.yaml."
        )

    def _iter_user_devices(self, user: str) -> Iterable[dict]:
        try:
            yield from self.zcc.devices.list_devices(username=user)
        except TypeError:
            # Older SDK versions don't accept username kwarg; filter client-side.
            for d in self.zcc.devices.list_devices():
                if d.get("user") == user or d.get("username") == user:
                    yield d
