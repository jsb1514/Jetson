package com.example.zscaleragent.tunnel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.zscaleragent.R

/**
 * VpnService subclass declared in AndroidManifest with BIND_VPN_SERVICE.
 *
 * For platform IKEv2 profiles ([android.net.Ikev2VpnProfile]) the OS performs
 * tunnel I/O in-kernel and only invokes us for lifecycle. We use this service
 * to publish a foreground notification while the tunnel is up.
 */
class ZscalerVpnService : VpnService() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        val title = getString(R.string.vpn_notification_title)
        val text = getString(R.string.vpn_notification_text, intent?.getStringExtra(EXTRA_SERVER) ?: "ZIA")
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_vpn_ic)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .build()
        startForeground(NOTIF_ID, notif)
        return START_STICKY
    }

    override fun onRevoke() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onRevoke()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.vpn_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = getString(R.string.vpn_channel_desc)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "zscaler-tunnel"
        const val NOTIF_ID = 0x5A
        const val EXTRA_SERVER = "server"
    }
}
