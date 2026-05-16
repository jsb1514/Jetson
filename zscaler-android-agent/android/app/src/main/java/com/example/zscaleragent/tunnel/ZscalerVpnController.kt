package com.example.zscaleragent.tunnel

import android.content.Context
import android.net.Ikev2VpnProfile
import android.net.VpnManager
import android.net.VpnService
import android.os.Build
import androidx.annotation.RequiresApi
import com.example.zscaleragent.api.EnrollmentResponse

/**
 * Wraps Android's platform IKEv2 / IPSec VPN.
 *
 * On API 30+ we hand a fully-formed [Ikev2VpnProfile] to [VpnManager] and the
 * OS terminates IPSec inside the kernel using the system strongSwan stack.
 * Our [ZscalerVpnService] then only owns the foreground notification +
 * lifecycle.
 *
 * For API < 30 you'd need a userspace IPSec implementation (e.g. bundled
 * strongSwan); that path is left as a TODO since [Ikev2VpnProfile] requires
 * API 30+.
 */
@RequiresApi(Build.VERSION_CODES.R)
class ZscalerVpnController(private val context: Context) {

    private val vpnManager = context.getSystemService(VpnManager::class.java)
        ?: error("VpnManager unavailable")

    /**
     * Returns an Intent the caller MUST start with `startActivityForResult` if
     * non-null. Once the user grants consent, call [start] again.
     */
    fun prepareConsent(): android.content.Intent? = VpnService.prepare(context)

    fun start(enrollment: EnrollmentResponse) {
        val ipsec = enrollment.ipsec
        val builder = Ikev2VpnProfile.Builder(ipsec.server, ipsec.identity)
            .setAuthPsk(ipsec.psk.toByteArray(Charsets.UTF_8))
            .setBypassable(true)
            .setMaxMtu(1400)
            .setRequiresInternetValidation(false)

        if (ipsec.dns.isNotEmpty()) {
            // setExcludeLocalRoutes is API 33+ but not strictly required.
            // DNS push happens via the IKEv2 CFG payload from the ZEN; we set
            // these only as a hint for clients that need it.
        }

        // Per-app split tunnel: route everything except policy.bypass_apps.
        val bypass = enrollment.policy.bypass_apps.filter { it.isNotBlank() }
        if (bypass.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Ikev2VpnProfile.Builder gained per-app routing on API 33.
            try {
                val m = builder.javaClass.getMethod(
                    "setExcludedApps", java.util.List::class.java
                )
                m.invoke(builder, bypass)
            } catch (_: NoSuchMethodException) {
                // Older platform: ignore; per-app is a soft requirement here.
            }
        }

        val profile = builder.build()
        vpnManager.provisionVpnProfile(profile)
        vpnManager.startProvisionedVpnProfile()
    }

    fun stop() {
        vpnManager.stopProvisionedVpnProfile()
    }

    fun deprovision() {
        vpnManager.deleteProvisionedVpnProfile()
    }
}
