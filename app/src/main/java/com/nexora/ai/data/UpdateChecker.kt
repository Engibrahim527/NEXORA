package com.nexora.ai.data

import com.nexora.ai.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class UpdateInfo(val version: String, val build: Int, val apkUrl: String, val notes: String)

/** Checks the GitHub Releases published by the CI workflow for a newer build. */
object UpdateChecker {
    private const val LATEST = "https://api.github.com/repos/Engibrahim527/NEXORA/releases/latest"
    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()

    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json").build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val o = Json.parseToJsonElement(r.body!!.string()).jsonObject
                val tag = o["tag_name"]?.jsonPrimitive?.contentOrNull ?: return@use null
                val build = tag.substringAfterLast('.').toIntOrNull() ?: return@use null
                if (build <= BuildConfig.VERSION_CODE) return@use null
                val apk = (o["assets"] as? JsonArray)?.map { it.jsonObject }
                    ?.firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull?.endsWith(".apk") == true }
                    ?.get("browser_download_url")?.jsonPrimitive?.contentOrNull
                    ?: o["html_url"]?.jsonPrimitive?.contentOrNull ?: return@use null
                UpdateInfo(tag, build, apk, o["body"]?.jsonPrimitive?.contentOrNull.orEmpty())
            }
        }.getOrNull()
    }
}
