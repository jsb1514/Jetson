package com.example.zscaleragent.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.zscaleragent.R
import com.example.zscaleragent.api.EnrollmentApi
import com.example.zscaleragent.databinding.ActivityMainBinding
import com.example.zscaleragent.policy.PolicyRefreshWorker
import com.example.zscaleragent.policy.SecureStore
import com.example.zscaleragent.tunnel.ZscalerVpnController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var store: SecureStore
    private lateinit var api: EnrollmentApi
    private val vpn by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ZscalerVpnController(this) else null
    }

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            startTunnel()
        } else {
            setStatus(getString(R.string.status_error, "VPN consent denied"))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        store = SecureStore(this)
        api = EnrollmentApi(
            getString(R.string.enrollment_base_url),
            getString(R.string.enrollment_bearer),
        )

        binding.enrollButton.setOnClickListener { enroll() }
        binding.connectButton.setOnClickListener { connect() }
        binding.disconnectButton.setOnClickListener { disconnect() }
        binding.forgetButton.setOnClickListener { forget() }

        renderInitialState()
    }

    private fun renderInitialState() {
        val e = store.enrollment
        binding.connectButton.isEnabled = e != null
        binding.disconnectButton.isEnabled = e != null
        binding.forgetButton.isEnabled = e != null
        setStatus(getString(R.string.status_idle))
    }

    private fun setStatus(text: String) {
        binding.statusText.text = text
    }

    private fun enroll() {
        setStatus(getString(R.string.status_enrolling))
        lifecycleScope.launch {
            try {
                val resp = withContext(Dispatchers.IO) { api.enroll(store.deviceId) }
                store.enrollment = resp
                schedulePolicyRefresh(resp.policy.refresh_seconds)
                renderInitialState()
                Toast.makeText(this@MainActivity, "Enrolled as ${resp.user}", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                setStatus(getString(R.string.status_error, e.message ?: "enroll failed"))
            }
        }
    }

    private fun connect() {
        val controller = vpn ?: run {
            setStatus(getString(R.string.status_error, "Requires Android 11+"))
            return
        }
        setStatus(getString(R.string.status_connecting))
        val consent = controller.prepareConsent()
        if (consent != null) {
            vpnConsentLauncher.launch(consent)
        } else {
            startTunnel()
        }
    }

    private fun startTunnel() {
        val controller = vpn ?: return
        val e = store.enrollment ?: return
        try {
            controller.start(e)
            startService(Intent(this, com.example.zscaleragent.tunnel.ZscalerVpnService::class.java)
                .putExtra(com.example.zscaleragent.tunnel.ZscalerVpnService.EXTRA_SERVER, e.ipsec.server))
            setStatus(getString(R.string.status_connected, e.ipsec.server))
        } catch (ex: Exception) {
            setStatus(getString(R.string.status_error, ex.message ?: "tunnel start failed"))
        }
    }

    private fun disconnect() {
        vpn?.stop()
        stopService(Intent(this, com.example.zscaleragent.tunnel.ZscalerVpnService::class.java))
        setStatus(getString(R.string.status_idle))
    }

    private fun forget() {
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { api.forget(store.deviceId) }
            } catch (_: Exception) { /* best effort */ }
            vpn?.deprovision()
            store.clear()
            WorkManager.getInstance(this@MainActivity).cancelUniqueWork(POLICY_WORK)
            renderInitialState()
        }
    }

    private fun schedulePolicyRefresh(seconds: Int) {
        val interval = seconds.toLong().coerceAtLeast(15L * 60)  // WM minimum 15m
        val req = PeriodicWorkRequestBuilder<PolicyRefreshWorker>(interval, TimeUnit.SECONDS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            POLICY_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            req,
        )
    }

    private companion object {
        const val POLICY_WORK = "zscaler-policy-refresh"
    }
}
