package com.example.zscaleragent.policy

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.zscaleragent.api.EnrollmentResponse
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.util.UUID

/**
 * Persists enrollment + policy state in EncryptedSharedPreferences (AES-GCM
 * with a key in the Android Keystore).
 */
class SecureStore(context: Context) {

    private val prefs: SharedPreferences = run {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "zscaler-agent",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val adapter = moshi.adapter(EnrollmentResponse::class.java)

    val deviceId: String
        get() = prefs.getString(KEY_DEVICE_ID, null) ?: run {
            val id = UUID.randomUUID().toString()
            prefs.edit().putString(KEY_DEVICE_ID, id).apply()
            id
        }

    var enrollment: EnrollmentResponse?
        get() = prefs.getString(KEY_ENROLLMENT, null)?.let(adapter::fromJson)
        set(value) {
            prefs.edit().also { e ->
                if (value == null) e.remove(KEY_ENROLLMENT)
                else e.putString(KEY_ENROLLMENT, adapter.toJson(value))
            }.apply()
        }

    fun clear() {
        prefs.edit().remove(KEY_ENROLLMENT).apply()
    }

    private companion object {
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_ENROLLMENT = "enrollment"
    }
}
