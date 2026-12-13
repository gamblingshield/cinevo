package fr.cinevo.tv

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class TvBannerItem(
    val id: String,
    val mediaId: String,
    val targetRoute: String,
    val bannerUrl: String,
    val sortOrder: Int,
    val active: Boolean
)

data class TvAppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String
)

data class TvMaintenanceStatus(
    val enabled: Boolean,
    val title: String,
    val message: String,
    val requiredVersionCode: Int = Int.MAX_VALUE
)

data class TvUserSession(
    val email: String,
    val name: String,
    val plan: String,
    val isUltra: Boolean,
    val accessToken: String = "",
    val avatarId: String = "avatar-m1",
    val refreshToken: String = ""
) {
    val isTvAllowed: Boolean get() = plan.equals("ultra", ignoreCase = true) || plan.equals("premium", ignoreCase = true)
}

data class TvCatalogItem(
    val id: String,
    val title: String,
    val type: String,
    val typeLabel: String,
    val platform: String,
    val year: Int,
    val duration: String,
    val rating: String,
    val quality: String,
    val genres: List<String>,
    val director: String,
    val cast: List<String>,
    val posterUrl: String,
    val backdropUrl: String,
    val synopsis: String,
    val streamUrl: String,
    val trailerUrl: String,
    val stream720: String = "",
    val stream1080: String = "",
    val stream4k: String = "",
    val rawJsonStream: Boolean = false,
    val clicks: Int = 0
) {
    fun streamForPlan(plan: String): String {
        if (!rawJsonStream) return streamUrl
        return when (plan.lowercase()) {
            "ultra" -> stream4k
            "premium" -> stream1080
            else -> stream720
        }
    }
}

object SupabaseClient {
    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey = BuildConfig.SUPABASE_ANON_KEY
    private const val TMDB_API_KEY = "fb7f554719d35d6aaa90d0ff9259e0e0"
    private val MAINTENANCE_API_URL = BuildConfig.CINEVO_MAINTENANCE_API.trimEnd('/')

    val websiteAvatars = listOf(
        "avatar-f1" to "https://gamblingshield.github.io/cinevo/assets/avatars/avatar-f1.jpg",
        "avatar-f2" to "https://gamblingshield.github.io/cinevo/assets/avatars/avatar-f2.jpg",
        "avatar-f3" to "https://gamblingshield.github.io/cinevo/assets/avatars/avatar-f3.jpg",
        "avatar-f4" to "https://gamblingshield.github.io/cinevo/assets/avatars/avatar-f4.jpg",
        "avatar-m1" to "https://gamblingshield.github.io/cinevo/assets/avatars/avatar-m1.jpg",
        "avatar-m2" to "https://gamblingshield.github.io/cinevo/assets/avatars/avatar-m2.jpg",
        "avatar-m3" to "https://gamblingshield.github.io/cinevo/assets/avatars/avatar-m3.jpg",
        "avatar-m4" to "https://gamblingshield.github.io/cinevo/assets/avatars/avatar-m4.jpg"
    )

    fun avatarUrlFor(avatarId: String?): String {
        return websiteAvatars.firstOrNull { it.first == avatarId }?.second
            ?: websiteAvatars[4].second
    }

    fun platformLogoUrl(platformName: String): String? {
        val slug = when (platformName.trim().lowercase()) {
            "netflix" -> "netflix.png"
            "prime video", "prime", "amazon prime" -> "prime.png"
            "disney+", "disney" -> "disney.png"
            "apple tv+", "apple tv" -> "appletv.png"
            "max (hbo)", "max", "hbo max" -> "max.png"
            "paramount+", "paramount" -> "paramount.png"
            "canal+", "canal" -> "canal.png"
            "ocs" -> "ocs.png"
            "tf1+", "tf1" -> "tf1plus.png"
            "m6+", "m6" -> "m6plus.png"
            "france.tv", "francetv" -> "francetv.png"
            "arte" -> "arte.png"
            "crunchyroll" -> "crunchyroll.png"
            "anime digital network", "adn" -> "adn.png"
            "mubi" -> "mubi.png"
            "rakuten tv", "rakuten" -> "rakuten.png"
            else -> null
        } ?: return null
        return "https://gamblingshield.github.io/cinevo/assets/platforms/$slug"
    }

    suspend fun fetchMaintenanceStatus(): TvMaintenanceStatus? = withContext(Dispatchers.IO) {
        if (MAINTENANCE_API_URL.isBlank()) return@withContext null
        val raw = simpleGet("$MAINTENANCE_API_URL/status") ?: return@withContext null
        runCatching {
            val json = JSONObject(raw)
            if (json.optInt("version", 0) != 2) return@withContext null
            TvMaintenanceStatus(
                enabled = json.optBoolean("enabled", true),
                title = json.optString("title", "Maintenance en cours"),
                message = json.optString(
                    "message",
                    "Le service est temporairement indisponible. Merci de réessayer ultérieurement."
                ),
                requiredVersionCode = json.optInt("requiredVersionCode", Int.MAX_VALUE)
            )
        }.getOrNull()
    }

    suspend fun incrementCatalogClick(itemId: String, newClicks: Int) = withContext(Dispatchers.IO) {
        if (itemId.isBlank()) return@withContext
        runCatching {
            val encodedId = URLEncoder.encode(itemId, "UTF-8")
            val body = JSONObject().put("clicks", newClicks).toString()
            request("PATCH", "$baseUrl/rest/v1/cinevo_catalog?id=eq.$encodedId", body)
        }
    }

    suspend fun findTmdbBackdrop(title: String, type: String): String? = withContext(Dispatchers.IO) {
        val media = if (type == "serie") "tv" else "movie"
        val q = URLEncoder.encode(title, "UTF-8")
        val searchUrl = "https://api.themoviedb.org/3/search/$media?api_key=$TMDB_API_KEY&language=fr-FR&query=$q"
        val searchRes = simpleGet(searchUrl) ?: return@withContext null
        val results = JSONObject(searchRes).optJSONArray("results") ?: return@withContext null
        if (results.length() == 0) return@withContext null
        val backdropPath = results.getJSONObject(0).optString("backdrop_path", "")
        if (backdropPath.isNotBlank() && backdropPath != "null") {
            "https://image.tmdb.org/t/p/w1280$backdropPath"
        } else null
    }

    suspend fun loginAndVerifyPremium(email: String, password: String): Result<TvUserSession> =
        withContext(Dispatchers.IO) {
            val cleanEmail = email.trim().lowercase()
            val authBody = JSONObject().put("email", cleanEmail).put("password", password).toString()
            val authRes = request("POST", "$baseUrl/auth/v1/token?grant_type=password", authBody)
            if (authRes.first !in 200..299) {
                return@withContext Result.failure(IllegalArgumentException("Identifiants incorrects."))
            }
            val accessToken = runCatching {
                JSONObject(authRes.second).optString("access_token", "")
            }.getOrDefault("")
            if (accessToken.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Session Supabase invalide."))
            }

            val encoded = URLEncoder.encode(cleanEmail, "UTF-8")
            val memberRes = request(
                "GET",
                "$baseUrl/rest/v1/cinevo_members?email=eq.$encoded&select=email,name,plan,role",
                null,
                bearerToken = accessToken
            )
            var name = cleanEmail.substringBefore("@")
            var plan = "free"

            if (memberRes.first in 200..299) {
                val arr = JSONArray(memberRes.second)
                if (arr.length() > 0) {
                    val obj = arr.getJSONObject(0)
                    name = obj.optString("name", name)
                    plan = obj.optString("plan", plan)
                }
            }
            val refreshToken = runCatching {
                JSONObject(authRes.second).optString("refresh_token", "")
            }.getOrDefault("")
            Result.success(
                TvUserSession(
                    cleanEmail,
                    name,
                    plan,
                    plan == "ultra",
                    accessToken = accessToken,
                    refreshToken = refreshToken
                )
            )
        }

    suspend fun refreshMemberSession(session: TvUserSession): TvUserSession? = withContext(Dispatchers.IO) {
        if (session.refreshToken.isBlank()) return@withContext null
        val refreshBody = JSONObject().put("refresh_token", session.refreshToken).toString()
        val refreshRes = request(
            "POST",
            "$baseUrl/auth/v1/token?grant_type=refresh_token",
            refreshBody
        )
        if (refreshRes.first !in 200..299) return@withContext null
        val auth = runCatching { JSONObject(refreshRes.second) }.getOrNull()
            ?: return@withContext null
        val accessToken = auth.optString("access_token", "")
        val refreshToken = auth.optString("refresh_token", session.refreshToken)
        if (accessToken.isBlank()) return@withContext null

        val encoded = URLEncoder.encode(session.email.trim().lowercase(), "UTF-8")
        val memberRes = request(
            "GET",
            "$baseUrl/rest/v1/cinevo_members?email=eq.$encoded&select=email,name,plan",
            null,
            bearerToken = accessToken
        )
        if (memberRes.first !in 200..299) return@withContext null
        val arr = JSONArray(memberRes.second)
        val member = if (arr.length() > 0) arr.getJSONObject(0) else null
        val plan = member?.optString("plan", "free") ?: "free"
        session.copy(
            name = member?.optString("name", session.name) ?: session.name,
            plan = plan,
            isUltra = plan == "ultra",
            accessToken = accessToken,
            refreshToken = refreshToken
        )
    }

    suspend fun registerTvLinkCode(code: String): Boolean = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("code", code)
            .put("verified", false)
            .toString()
        val res = request("POST", "$baseUrl/rest/v1/cinevo_tv_codes", body)
        res.first in 200..299
    }

    suspend fun pollTvLinkCode(code: String): TvUserSession? = withContext(Dispatchers.IO) {
        val res = request("GET", "$baseUrl/rest/v1/cinevo_tv_codes?code=eq.$code&verified=eq.true&select=email,name,plan", null)
        if (res.first !in 200..299) return@withContext null
        val arr = JSONArray(res.second)
        if (arr.length() == 0) return@withContext null
        val obj = arr.getJSONObject(0)
        val email = obj.optString("email", "").trim().lowercase()
        if (email.isBlank()) return@withContext null
        val name = obj.optString("name", email.substringBefore("@"))
        val plan = obj.optString("plan", "free")
        TvUserSession(email = email, name = name, plan = plan, isUltra = plan == "ultra")
    }

    suspend fun measureNetworkStatus(): Pair<Boolean, Long> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val res = runCatching { request("GET", "$baseUrl/rest/v1/cinevo_catalog?select=id&limit=1", null) }.getOrNull()
        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        ((res?.first ?: 0) in 200..299) to elapsed
    }

    suspend fun updateAccountProfile(
        session: TvUserSession,
        newName: String,
        newEmail: String,
        newPassword: String
    ): Result<TvUserSession> = withContext(Dispatchers.IO) {
        val cleanName = newName.trim().ifEmpty { session.name }
        val cleanEmail = newEmail.trim().lowercase().ifEmpty { session.email }
        val cleanPass = newPassword.trim()

        if (cleanPass.isNotEmpty() && cleanPass.length < 6) {
            return@withContext Result.failure(IllegalArgumentException("Le mot de passe doit contenir au moins 6 caractères."))
        }

        if (session.accessToken.isNotBlank() && (cleanEmail != session.email || cleanPass.isNotEmpty())) {
            val authPayload = JSONObject()
            if (cleanEmail != session.email) authPayload.put("email", cleanEmail)
            if (cleanPass.isNotEmpty()) authPayload.put("password", cleanPass)
            val authRes = request(
                method = "PUT",
                urlStr = "$baseUrl/auth/v1/user",
                body = authPayload.toString(),
                bearerToken = session.accessToken
            )
            if (authRes.first !in 200..299) {
                val msg = runCatching { JSONObject(authRes.second).optString("msg", "") }.getOrDefault("")
                    .ifBlank { "Impossible de mettre à jour les identifiants Supabase." }
                return@withContext Result.failure(IllegalStateException(msg))
            }
        }

        val encodedOld = URLEncoder.encode(session.email, "UTF-8")
        val memberPatch = JSONObject()
            .put("name", cleanName)
            .put("email", cleanEmail)
            .toString()
        request("PATCH", "$baseUrl/rest/v1/cinevo_members?email=eq.$encodedOld", memberPatch, bearerToken = session.accessToken)

        Result.success(session.copy(name = cleanName, email = cleanEmail))
    }

    private val wsClient = OkHttpClient.Builder()
        .pingInterval(25, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    fun observeCatalogRealtime(onCatalogUpdated: (List<TvCatalogItem>) -> Unit): () -> Unit {
        val stopped = AtomicBoolean(false)
        val refCounter = AtomicInteger(1)
        val rtScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var currentSocket: WebSocket? = null
        var heartbeatJob: Job? = null
        var debounceJob: Job? = null

        fun triggerFetch() {
            debounceJob?.cancel()
            debounceJob = rtScope.launch {
                delay(120)
                if (!stopped.get()) {
                    val fresh = fetchCatalog()
                    withContext(Dispatchers.Main) {
                        if (!stopped.get()) onCatalogUpdated(fresh)
                    }
                }
            }
        }

        fun connect() {
            if (stopped.get()) return
            val wsBase = baseUrl.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
            val wsUrl = "$wsBase/realtime/v1/websocket?apikey=${URLEncoder.encode(anonKey, "UTF-8")}&vsn=1.0.0"
            val req = Request.Builder().url(wsUrl).build()
            currentSocket = wsClient.newWebSocket(req, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val joinPayload = JSONObject()
                        .put("topic", "realtime:public:cinevo_catalog")
                        .put("event", "phx_join")
                        .put(
                            "payload",
                            JSONObject().put(
                                "config",
                                JSONObject()
                                    .put("broadcast", JSONObject().put("self", false))
                                    .put("presence", JSONObject().put("key", ""))
                                    .put(
                                        "postgres_changes",
                                        JSONArray().put(
                                            JSONObject()
                                                .put("event", "*")
                                                .put("schema", "public")
                                                .put("table", "cinevo_catalog")
                                        )
                                    )
                            )
                        )
                        .put("ref", refCounter.getAndIncrement().toString())
                        .toString()
                    webSocket.send(joinPayload)
                    heartbeatJob?.cancel()
                    heartbeatJob = rtScope.launch {
                        while (isActive && !stopped.get()) {
                            delay(25_000)
                            val hb = JSONObject()
                                .put("topic", "phoenix")
                                .put("event", "heartbeat")
                                .put("payload", JSONObject())
                                .put("ref", refCounter.getAndIncrement().toString())
                                .toString()
                            webSocket.send(hb)
                        }
                    }
                    triggerFetch()
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val ev = runCatching { JSONObject(text).optString("event", "") }.getOrDefault("")
                    if (ev == "postgres_changes") {
                        triggerFetch()
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    heartbeatJob?.cancel()
                    if (!stopped.get()) {
                        rtScope.launch {
                            delay(3000)
                            connect()
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    heartbeatJob?.cancel()
                    if (!stopped.get()) {
                        rtScope.launch {
                            delay(3000)
                            connect()
                        }
                    }
                }
            })
        }

        connect()
        return {
            stopped.set(true)
            heartbeatJob?.cancel()
            debounceJob?.cancel()
            runCatching { currentSocket?.close(1000, "closed") }
        }
    }

    suspend fun fetchBanners(): List<TvBannerItem> = withContext(Dispatchers.IO) {
        val res = runCatching {
            request("GET", "$baseUrl/rest/v1/cinevo_banners?select=*&order=sort_order.asc", null)
        }.getOrNull() ?: return@withContext emptyList()
        if (res.first !in 200..299) return@withContext emptyList()
        val arr = JSONArray(res.second)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    TvBannerItem(
                        id = o.optString("id"),
                        mediaId = o.optString("media_id"),
                        targetRoute = o.optString("target_route", "accueil"),
                        bannerUrl = o.optString("banner_url", ""),
                        sortOrder = o.optInt("sort_order", 99),
                        active = o.optBoolean("active", true)
                    )
                )
            }
        }
    }

    suspend fun checkAppUpdate(currentVersionCode: Int): Result<TvAppUpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL("https://gamblingshield.github.io/cinevo/tv-version.json?t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 10000
                useCaches = false
            }
            val httpCode = conn.responseCode
            if (httpCode !in 200..299) {
                throw IllegalStateException("manifest HTTP $httpCode")
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val obj = JSONObject(text)
            val remoteCode = obj.optInt("versionCode", 0)
            val remoteName = obj.optString("versionName", "")
            val apkUrl = obj.optString("apkUrl", "")
            if (remoteCode <= 0) throw IllegalStateException("versionCode absent ou invalide")
            if (apkUrl.isBlank()) throw IllegalStateException("URL APK absente")
            if (remoteCode > currentVersionCode) {
                TvAppUpdateInfo(remoteCode, remoteName, apkUrl)
            } else {
                null
            }
        }
    }

    suspend fun downloadUpdateApk(apkUrl: String, destFile: java.io.File): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            destFile.parentFile?.mkdirs()
            val req = Request.Builder().url(apkUrl).build()
            wsClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext false
                val body = resp.body ?: return@withContext false
                body.byteStream().use { input ->
                    destFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            }
            destFile.exists() && destFile.length() > 100_000L
        }.getOrDefault(false)
    }

    suspend fun fetchCatalog(): List<TvCatalogItem> = withContext(Dispatchers.IO) {
        val res = request("GET", "$baseUrl/rest/v1/cinevo_catalog?select=*&order=created_at.desc", null)
        if (res.first !in 200..299) return@withContext emptyList()
        val arr = JSONArray(res.second)
        val raw = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val rawStream = o.optString("streamUrl").trim()
                if (rawStream.isBlank() || rawStream.startsWith("view-source:")) continue
                var s720 = ""
                var s1080 = ""
                var s4k = ""
                var resolvedDefault = rawStream
                var isJsonMap = false
                if (rawStream.startsWith("{")) {
                    isJsonMap = true
                    runCatching {
                        val obj = JSONObject(rawStream)
                        s720 = obj.optString("720p", "").trim()
                        s1080 = obj.optString("1080p", "").trim()
                        s4k = obj.optString("4k", "").trim()
                        resolvedDefault = s4k.ifBlank { s1080 }.ifBlank { s720 }
                    }
                }
                if (resolvedDefault.isBlank()) continue
                val typeLabel = o.optString("typeLabel", "Film • Cinevo")
                val platform = typeLabel.substringAfter("•", "").trim().ifEmpty { "Cinevo Original" }
                val genresArr = o.optJSONArray("genres")
                val genresList = buildList {
                    if (genresArr != null) {
                        for (g in 0 until genresArr.length()) {
                            val gv = genresArr.optString(g).trim()
                            if (gv.isNotEmpty()) add(gv)
                        }
                    }
                }
                val castArr = o.optJSONArray("cast")
                val castList = buildList {
                    if (castArr != null) {
                        for (c in 0 until castArr.length()) {
                            val cv = castArr.optString(c).trim()
                            if (cv.isNotEmpty()) add(cv)
                        }
                    }
                }
                val poster = o.optString("poster")
                val backdrop = o.optString("backdrop").ifBlank { poster }
                add(
                    TvCatalogItem(
                        id = o.optString("id"),
                        title = o.optString("title").trim(),
                        type = o.optString("type", "film"),
                        typeLabel = typeLabel,
                        platform = platform,
                        year = o.optInt("year", 2026),
                        duration = o.optString("duration", "2h 00"),
                        rating = o.optString("rating", "16+"),
                        quality = o.optString("quality", "4K UHD • Dolby Vision & Atmos"),
                        genres = genresList,
                        director = o.optString("director", "Distribution Cinevo"),
                        cast = castList,
                        posterUrl = poster,
                        backdropUrl = backdrop,
                        synopsis = o.optString("synopsis"),
                        streamUrl = resolvedDefault,
                        trailerUrl = o.optString("trailerUrl", ""),
                        stream720 = s720,
                        stream1080 = s1080,
                        stream4k = s4k,
                        rawJsonStream = isJsonMap,
                        clicks = o.optInt("clicks", 0)
                    )
                )
            }
        }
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

    suspend fun findTmdbTrailerEmbed(title: String, type: String): String? = withContext(Dispatchers.IO) {
        val media = if (type == "serie") "tv" else "movie"
        val q = URLEncoder.encode(title, "UTF-8")
        val searchUrl = "https://api.themoviedb.org/3/search/$media?api_key=$TMDB_API_KEY&language=fr-FR&query=$q"
        val searchRes = simpleGet(searchUrl) ?: return@withContext null
        val results = JSONObject(searchRes).optJSONArray("results") ?: return@withContext null
        if (results.length() == 0) return@withContext null
        val tmdbId = results.getJSONObject(0).optInt("id", 0)
        if (tmdbId <= 0) return@withContext null
        val videosFr = "https://api.themoviedb.org/3/$media/$tmdbId/videos?api_key=$TMDB_API_KEY&language=fr-FR"
        val videosAny = "https://api.themoviedb.org/3/$media/$tmdbId/videos?api_key=$TMDB_API_KEY"
        for (videosUrl in listOf(videosFr, videosAny)) {
            val vidRes = simpleGet(videosUrl) ?: continue
            val vArr = JSONObject(vidRes).optJSONArray("results") ?: continue
            for (i in 0 until vArr.length()) {
                val v = vArr.getJSONObject(i)
                if (v.optString("site").equals("YouTube", ignoreCase = true)) {
                    val key = v.optString("key")
                    if (key.isNotBlank()) return@withContext "https://www.youtube.com/embed/$key?autoplay=1&rel=0"
                }
            }
        }
        null
    }

    private fun simpleGet(urlStr: String): String? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
            }
            if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().readText() else null
        }.getOrNull()
    }

    private fun request(
        method: String,
        urlStr: String,
        body: String?,
        bearerToken: String = anonKey
    ): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Authorization", "Bearer $bearerToken")
            setRequestProperty("Content-Type", "application/json")
            if (body != null) {
                doOutput = true
                outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        return code to text
    }
}
