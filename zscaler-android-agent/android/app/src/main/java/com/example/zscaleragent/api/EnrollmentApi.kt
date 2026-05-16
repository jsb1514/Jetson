package com.example.zscaleragent.api

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class IpsecConfig(
    val server: String,
    val identity: String,
    val psk: String,
    val dns: List<String> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class PolicyConfig(
    val pac_url: String?,
    val bypass_apps: List<String> = emptyList(),
    val refresh_seconds: Int = 900,
)

@JsonClass(generateAdapter = true)
data class EnrollmentResponse(
    val ipsec: IpsecConfig,
    val policy: PolicyConfig,
    val user: String,
)

@JsonClass(generateAdapter = true)
internal data class EnrollRequest(val device_id: String)

/**
 * Tiny client for the enrollment server. Uses OkHttp + Moshi.
 *
 * In production, replace the static bearer token with an OIDC access token
 * minted at sign-in time, and pin the server certificate.
 */
class EnrollmentApi(
    private val baseUrl: String,
    private val bearer: String,
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val enrollAdapter = moshi.adapter(EnrollmentResponse::class.java)
    private val policyAdapter = moshi.adapter(PolicyConfig::class.java)
    private val enrollReqAdapter = moshi.adapter(EnrollRequest::class.java)

    @Throws(java.io.IOException::class)
    fun enroll(deviceId: String): EnrollmentResponse {
        val body = enrollReqAdapter.toJson(EnrollRequest(deviceId))
            .toRequestBody("application/json".toMediaType())
        val req = Request.Builder()
            .url("$baseUrl/v1/enroll")
            .header("Authorization", "Bearer $bearer")
            .post(body)
            .build()
        http.newCall(req).execute().use { resp ->
            val txt = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("enroll HTTP ${resp.code}: $txt")
            return enrollAdapter.fromJson(txt) ?: error("empty enroll response")
        }
    }

    @Throws(java.io.IOException::class)
    fun fetchPolicy(): PolicyConfig {
        val req = Request.Builder()
            .url("$baseUrl/v1/policy")
            .header("Authorization", "Bearer $bearer")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            val txt = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("policy HTTP ${resp.code}: $txt")
            return policyAdapter.fromJson(txt) ?: error("empty policy response")
        }
    }

    @Throws(java.io.IOException::class)
    fun forget(deviceId: String) {
        val body = enrollReqAdapter.toJson(EnrollRequest(deviceId))
            .toRequestBody("application/json".toMediaType())
        val req = Request.Builder()
            .url("$baseUrl/v1/forget")
            .header("Authorization", "Bearer $bearer")
            .post(body)
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("forget HTTP ${resp.code}")
        }
    }
}
