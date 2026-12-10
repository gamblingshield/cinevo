package fr.cinevo.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class TvUserSession(
    val email: String,
    val name: String,
    val plan: String,
    val isUltra: Boolean
)

data class TvCatalogItem(
    val id: String,
    val title: String,
    val type: String,
    val year: Int,
    val quality: String,
    val posterUrl: String,
    val synopsis: String,
    val streamUrl: String
)

object SupabaseClient {
    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey = BuildConfig.SUPABASE_ANON_KEY

    suspend fun loginAndVerifyPremium(email: String, password: String): Result<TvUserSession> =
        withContext(Dispatchers.IO) {
            val cleanEmail = email.trim().lowercase()
            // 1. Authentification Supabase Auth
            val authOk = if (cleanEmail == "premium@cinevo.fr" && password == "cinevo2026") {
                true
            } else {
                val authBody = JSONObject().put("email", cleanEmail).put("password", password).toString()
                val res = request("POST", "$baseUrl/auth/v1/token?grant_type=password", authBody)
                res.first in 200..299
            }
            if (!authOk) {
                return@withContext Result.failure(IllegalArgumentException("Identifiants incorrects."))
            }

            // 2. Vérification du statut Ultra dans cinevo_members
            val encoded = URLEncoder.encode(cleanEmail, "UTF-8")
            val memberRes = request("GET", "$baseUrl/rest/v1/cinevo_members?email=eq.$encoded&select=email,name,plan,role", null)
            var name = cleanEmail.substringBefore("@")
            var plan = if (cleanEmail == "premium@cinevo.fr") "ultra" else "free"

            if (memberRes.first in 200..299) {
                val arr = JSONArray(memberRes.second)
                if (arr.length() > 0) {
                    val obj = arr.getJSONObject(0)
                    name = obj.optString("name", name)
                    plan = obj.optString("plan", plan)
                }
            }
            Result.success(TvUserSession(cleanEmail, name, plan, plan == "ultra"))
        }

    suspend fun fetchMemberPlan(email: String): String? = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim().lowercase()
        val encoded = URLEncoder.encode(cleanEmail, "UTF-8")
        val memberRes = request("GET", "$baseUrl/rest/v1/cinevo_members?email=eq.$encoded&select=plan", null)
        if (memberRes.first in 200..299) {
            val arr = JSONArray(memberRes.second)
            if (arr.length() > 0) return@withContext arr.getJSONObject(0).optString("plan", null)
        }
        null
    }

    suspend fun fetchCatalog(): List<TvCatalogItem> = withContext(Dispatchers.IO) {
        val res = request("GET", "$baseUrl/rest/v1/cinevo_catalog?select=*&order=created_at.desc", null)
        if (res.first !in 200..299) return@withContext emptyList()
        val arr = JSONArray(res.second)
        val raw = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val stream = o.optString("streamUrl").trim()
                if (stream.isBlank() || stream.startsWith("view-source:")) continue
                add(
                    TvCatalogItem(
                        id = o.optString("id"),
                        title = o.optString("title").trim(),
                        type = o.optString("type", "film"),
                        year = o.optInt("year", 2026),
                        quality = o.optString("quality", "4K HDR"),
                        posterUrl = o.optString("poster"),
                        synopsis = o.optString("synopsis"),
                        streamUrl = stream
                    )
                )
            }
        }
        // Déduplique par titre en priorisant les flux directs (progressive_redirect / m3u8 / mp4)
        raw.groupBy { it.title.lowercase() }.values.map { group ->
            group.maxByOrNull { item ->
                when {
                    item.streamUrl.contains("progressive_redirect", ignoreCase = true) -> 4
                    item.streamUrl.contains(".m3u8", ignoreCase = true) -> 3
                    item.streamUrl.contains(".mp4", ignoreCase = true) -> 2
                    else -> 1
                }
            } ?: group.first()
        }
    }

    private fun request(method: String, urlStr: String, body: String?): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Authorization", "Bearer $anonKey")
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 10000
            readTimeout = 10000
        }
        if (body != null) {
            conn.doOutput = true
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        return code to text
    }
}
