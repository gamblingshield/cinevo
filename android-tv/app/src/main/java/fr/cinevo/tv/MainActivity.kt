package fr.cinevo.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.core.content.FileProvider
import java.io.File
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.VideoSize
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import androidx.tv.material3.*
import coil.Coil
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private val CinevoBg = Color(0xFF070608)
private val CinevoSurface = Color(0xFF141219)
private val CinevoTopBarBg = Color(0xFF0E0C13)
private val CinevoCrimson = Color(0xFFE50914)
private val CinevoMuted = Color(0xFFB8B3C5)
private val CinevoGold = Color(0xFFFFD984)
private val CinevoGreen = Color(0xFF7CE8A6)

enum class TvTab { SEARCH, HOME, SERIES, FILMS, MY_LIST, SETTINGS }
enum class SettingsSection { SETTINGS, SUBSCRIPTION }

data class TvProfile(
    val id: String,
    val name: String,
    val avatarId: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val displayInfo = DisplayCapabilities.detect(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = CinevoCrimson,
                    onPrimary = Color.White,
                    secondary = CinevoCrimson,
                    background = CinevoBg,
                    surface = CinevoSurface,
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                CinevoTvApp(displayInfo)
            }
        }
    }

}

private fun loadProfiles(prefs: android.content.SharedPreferences, fallbackName: String, fallbackAvatar: String): List<TvProfile> {
    val raw = prefs.getString("tv_profiles_json", null)
    if (!raw.isNullOrBlank()) {
        val list = runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(TvProfile(o.optString("id"), o.optString("name"), o.optString("avatarId", "avatar-m1")))
                }
            }
        }.getOrDefault(emptyList())
        if (list.isNotEmpty()) return list
    }
    return listOf(TvProfile("p-main", fallbackName.ifBlank { "Principal" }, fallbackAvatar))
}

private fun saveProfiles(prefs: android.content.SharedPreferences, profiles: List<TvProfile>) {
    val arr = JSONArray()
    profiles.forEach { p ->
        arr.put(JSONObject().put("id", p.id).put("name", p.name).put("avatarId", p.avatarId))
    }
    prefs.edit().putString("tv_profiles_json", arr.toString()).apply()
}

@Composable
fun CinevoTvApp(displayInfo: TvDisplayInfo) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("cinevo_tv_prefs", Context.MODE_PRIVATE) }
    var maintenanceStatus by remember { mutableStateOf<TvMaintenanceStatus?>(null) }
    var maintenanceChecked by remember { mutableStateOf(false) }
    var showIntro by remember { mutableStateOf(true) }
    var session by remember {
        mutableStateOf(
            prefs.getString("email", null)?.let { savedEmail ->
                val savedPlan = prefs.getString("plan", "free") ?: "free"
                TvUserSession(
                    email = savedEmail,
                    name = prefs.getString("name", savedEmail.substringBefore("@")) ?: savedEmail.substringBefore("@"),
                    plan = savedPlan,
                    isUltra = savedPlan == "ultra",
                    accessToken = prefs.getString("accessToken", "") ?: "",
                    avatarId = prefs.getString("avatarId", "avatar-m1") ?: "avatar-m1",
                    refreshToken = prefs.getString("refreshToken", "") ?: ""
                )
            }
        )
    }
    var profiles by remember {
        mutableStateOf(
            loadProfiles(
                prefs,
                prefs.getString("name", "Principal") ?: "Principal",
                prefs.getString("avatarId", "avatar-m1") ?: "avatar-m1"
            )
        )
    }
    var activeProfile by remember { mutableStateOf<TvProfile?>(null) }
    var showProfilePicker by remember { mutableStateOf(false) }

    var catalog by remember { mutableStateOf<List<TvCatalogItem>>(emptyList()) }
    var activeTab by remember { mutableStateOf(TvTab.HOME) }
    var settingsSection by remember { mutableStateOf(SettingsSection.SETTINGS) }
    var favorites by remember {
        mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet())
    }
    var clickCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var showUltraQrModal by remember { mutableStateOf(false) }
    var detailItem by remember { mutableStateOf<TvCatalogItem?>(null) }
    var playingItem by remember { mutableStateOf<TvCatalogItem?>(null) }
    var trailerUrl by remember { mutableStateOf<String?>(null) }

    // Sur Android TV, empêcher Ambient Mode uniquement pendant une session de lecture
    // lancée par l'utilisateur, pas sur les écrans statiques (maintenance, menus, catalogue).
    val playbackActive = playingItem != null || trailerUrl != null
    DisposableEffect(playbackActive) {
        val window = (context as? Activity)?.window
        if (playbackActive) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val topNavFocusRequester = remember { FocusRequester() }
    val contentFocusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    // La maintenance reste active pour toutes les versions tant que le propriétaire ne la désactive pas.
    // Publier une nouvelle APK ne doit jamais lever automatiquement le blocage.
    val maintenanceRequired = maintenanceStatus?.enabled ?: true
    var maintenanceUpdateStatus by remember { mutableStateOf<String?>(null) }
    var maintenanceUpdating by remember { mutableStateOf(false) }

    fun startMaintenanceUpdate() {
        if (maintenanceUpdating) return
        maintenanceUpdating = true
        maintenanceUpdateStatus = "Diagnostic : vérification du serveur…"
        scope.launch {
            try {
                val updateResult = SupabaseClient.checkAppUpdate(BuildConfig.VERSION_CODE)
                val update = updateResult.getOrElse { error ->
                    maintenanceUpdateStatus = "ERREUR VÉRIFICATION : ${error.message ?: "connexion impossible"}"
                    return@launch
                }
                if (update == null) {
                    maintenanceUpdateStatus = "Aucune mise à jour proposée. Version installée : ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})."
                    return@launch
                }

                maintenanceUpdateStatus = "Mise à jour trouvée : v${update.versionName} (code ${update.versionCode}). Téléchargement…"
                val apkFile = File(context.cacheDir, "updates/CinevoTV.apk")
                val ok = SupabaseClient.downloadUpdateApk(update.apkUrl, apkFile)
                if (!ok) {
                    maintenanceUpdateStatus = "ERREUR TÉLÉCHARGEMENT : fichier inaccessible ou incomplet. Réessayez."
                    return@launch
                }
                maintenanceUpdateStatus = "Téléchargement OK (${apkFile.length() / 1024} Ko). Préparation de l’installation…"

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                    maintenanceUpdateStatus = "AUTORISATION REQUISE : autorisez l’installation de Cinevo TV, puis revenez ici et réessayez."
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.onFailure { error ->
                        maintenanceUpdateStatus = "Impossible d’ouvrir les paramètres d’autorisation : ${error.message}"
                    }
                    return@launch
                }

                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(installIntent)
                maintenanceUpdateStatus = "INSTALLATEUR ANDROID OUVERT — confirmez l’installation à l’écran."
            } catch (error: Exception) {
                maintenanceUpdateStatus = "ERREUR BOUTON : ${error.javaClass.simpleName} — ${error.message ?: "cause inconnue"}"
            } finally {
                maintenanceUpdating = false
            }
        }
    }

    fun effectiveClicks(item: TvCatalogItem): Int {
        val local = clickCounts[item.id] ?: prefs.getInt("clicks_${item.id}", 0)
        return maxOf(item.clicks, local)
    }

    fun recordItemClick(item: TvCatalogItem) {
        val next = effectiveClicks(item) + 1
        prefs.edit().putInt("clicks_${item.id}", next).apply()
        clickCounts = clickCounts + (item.id to next)
        scope.launch { SupabaseClient.incrementCatalogClick(item.id, next) }
    }

    fun saveSession(s: TvUserSession?, openPicker: Boolean = false) {
        session = s
        prefs.edit().apply {
            if (s == null) {
                remove("email")
                remove("name")
                remove("plan")
                remove("isUltra")
                remove("accessToken")
                remove("refreshToken")
                activeProfile = null
                showProfilePicker = false
            } else {
                putString("email", s.email)
                putString("name", s.name)
                putString("plan", s.plan)
                putBoolean("isUltra", s.isUltra)
                putString("accessToken", s.accessToken)
                putString("refreshToken", s.refreshToken)
                putString("avatarId", s.avatarId)
                if (profiles.isEmpty()) {
                    val p = TvProfile("p-main", s.name.ifBlank { "Principal" }, s.avatarId)
                    profiles = listOf(p)
                    saveProfiles(prefs, profiles)
                }
                if (openPicker) showProfilePicker = true
                if (activeProfile == null) activeProfile = profiles.firstOrNull()
            }
        }.apply()
    }

    // Le statut de maintenance TV est indépendant de celui du site Web.
    // En cas d'échec de vérification, l'accès reste suspendu par sécurité.
    LaunchedEffect(Unit) {
        while (true) {
            val remoteStatus = SupabaseClient.fetchMaintenanceStatus()
            maintenanceStatus = remoteStatus ?: TvMaintenanceStatus(
                enabled = true,
                title = "Maintenance en cours",
                message = "Une intervention est actuellement en cours sur nos services. Merci de votre patience."
            )
            maintenanceChecked = true
            delay(30_000)
        }
    }

    LaunchedEffect(maintenanceChecked, maintenanceRequired) {
        if (!maintenanceChecked || maintenanceRequired) return@LaunchedEffect
        val current = session
        if (current != null) {
            if (activeProfile == null) activeProfile = profiles.firstOrNull()
            launch {
                val refreshed = SupabaseClient.refreshMemberSession(current)
                if (refreshed == null) {
                    saveSession(null)
                } else {
                    saveSession(refreshed)
                    if (refreshed.isTvAllowed) catalog = SupabaseClient.fetchCatalog()
                }
            }
        }
        delay(1900)
        showIntro = false
        if (session != null && session!!.isTvAllowed && activeProfile == null) {
            showProfilePicker = true
        }
    }

    // Synchronisation temps réel instantanée via Supabase Realtime WebSocket
    DisposableEffect(session?.email, session?.plan, maintenanceRequired) {
        val current = session
        val stopRealtime = if (!maintenanceRequired && current != null && current.isTvAllowed) {
            SupabaseClient.observeCatalogRealtime { fresh ->
                catalog = fresh
            }
        } else null
        onDispose {
            stopRealtime?.invoke()
        }
    }

    // Vérification périodique du statut d'abonnement
    LaunchedEffect(session?.email, maintenanceRequired) {
        if (maintenanceRequired) return@LaunchedEffect
        while (true) {
            delay(30_000)
            val current = session ?: return@LaunchedEffect
            val refreshed = SupabaseClient.refreshMemberSession(current)
            if (refreshed == null) {
                saveSession(null)
                return@LaunchedEffect
            }
            saveSession(refreshed)
        }
    }

    val rankedCatalog = remember(catalog, clickCounts) {
        catalog.sortedByDescending { effectiveClicks(it) }
    }

    Box(modifier = Modifier.fillMaxSize().background(CinevoBg)) {
        when {
            !maintenanceChecked -> TvStreamIntroSplash()
            maintenanceRequired -> {
                BackHandler { (context as? Activity)?.finish() }
                TvMaintenanceScreen(
                    title = maintenanceStatus!!.title,
                    message = maintenanceStatus!!.message,
                    updating = maintenanceUpdating,
                    updateStatus = maintenanceUpdateStatus,
                    onUpdate = { startMaintenanceUpdate() }
                )
            }
            showIntro -> TvStreamIntroSplash()
            session == null -> {
                TvLoginScreen { loggedIn ->
                    val avatar = prefs.getString("avatarId", "avatar-m1") ?: "avatar-m1"
                    val withAvatar = loggedIn.copy(avatarId = avatar)
                    profiles = loadProfiles(prefs, withAvatar.name, avatar)
                    saveSession(withAvatar, openPicker = withAvatar.isTvAllowed)
                    if (withAvatar.isTvAllowed) {
                        scope.launch { catalog = SupabaseClient.fetchCatalog() }
                    }
                }
            }
            !session!!.isTvAllowed -> {
                TvUltraRequiredScreen(
                    email = session!!.email,
                    plan = session!!.plan,
                    onRefreshPlan = {
                        scope.launch {
                            val refreshed = SupabaseClient.refreshMemberSession(session!!)
                            if (refreshed != null) {
                                saveSession(refreshed, openPicker = refreshed.isUltra)
                                if (refreshed.isTvAllowed) catalog = SupabaseClient.fetchCatalog()
                            } else {
                                saveSession(null)
                            }
                        }
                    },
                    onLogout = { saveSession(null) }
                )
            }
            showProfilePicker -> {
                TvProfilePickerScreen(
                    profiles = profiles,
                    onSelectProfile = { chosen ->
                        activeProfile = chosen
                        saveSession(session!!.copy(name = chosen.name, avatarId = chosen.avatarId))
                        showProfilePicker = false
                    },
                    onUpdateProfileAvatar = { prof, newAvatar ->
                        val nextList = profiles.map { if (it.id == prof.id) it.copy(avatarId = newAvatar) else it }
                        profiles = nextList
                        saveProfiles(prefs, nextList)
                        if (activeProfile?.id == prof.id) {
                            activeProfile = prof.copy(avatarId = newAvatar)
                            saveSession(session!!.copy(name = prof.name, avatarId = newAvatar))
                        }
                    },
                    onAddProfile = { newName, newAvatar ->
                        if (profiles.size < 5 && newName.isNotBlank()) {
                            val created = TvProfile("p-${System.currentTimeMillis()}", newName.trim(), newAvatar)
                            val updated = profiles + created
                            profiles = updated
                            saveProfiles(prefs, updated)
                        }
                    }
                )
            }
            showUltraQrModal -> {
                BackHandler { (context as? Activity)?.finish() }
                TvUltraUpgradeQrOverlay(
                    onRefreshPlan = {
                        scope.launch {
                            val refreshed = SupabaseClient.refreshMemberSession(session!!)
                            if (refreshed != null) {
                                saveSession(refreshed)
                                if (refreshed.isUltra) showUltraQrModal = false
                            } else {
                                saveSession(null)
                            }
                        }
                    },
                    onBack = { showUltraQrModal = false }
                )
            }
            trailerUrl != null -> {
                BackHandler { (context as? Activity)?.finish() }
                TvTrailerWebViewScreen(
                    url = trailerUrl!!,
                    title = detailItem?.title ?: "Bande-annonce",
                    onBack = { trailerUrl = null }
                )
            }
            playingItem != null -> {
                TvExoPlayerScreen(
                    item = playingItem!!,
                    plan = session!!.plan,
                    displayInfo = displayInfo,
                    onBack = { playingItem = null }
                )
            }
            detailItem != null -> {
                BackHandler { (context as? Activity)?.finish() }
                TvDetailsScreen(
                    item = detailItem!!,
                    isFav = favorites.contains(detailItem!!.id),
                    onToggleFav = { id ->
                        val next = if (favorites.contains(id)) favorites - id else favorites + id
                        favorites = next
                        prefs.edit().putStringSet("favorites", next).apply()
                    },
                    onPlay = {
                        recordItemClick(detailItem!!)
                        playingItem = detailItem
                    },
                    onWatchTrailer = { preloadedUrl ->
                        val openTrailer: (String) -> Unit = { u ->
                            val intent = Intent(context, TrailerActivity::class.java)
                                .putExtra("url", u)
                                .putExtra("title", detailItem?.title ?: "Bande-annonce")
                            context.startActivity(intent)
                        }
                        if (preloadedUrl.isNotBlank()) {
                            openTrailer(preloadedUrl)
                        } else {
                            scope.launch {
                                val tUrl = detailItem!!.trailerUrl.ifBlank {
                                    SupabaseClient.findTmdbTrailerEmbed(detailItem!!.title, detailItem!!.type) ?: ""
                                }
                                if (tUrl.isNotBlank()) openTrailer(tUrl)
                            }
                        }
                    },
                    onBack = { detailItem = null }
                )
            }
            else -> {
                // Le bouton Retour de la télécommande ferme l'application depuis tous les écrans.
                BackHandler {
                    (context as? Activity)?.finish()
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        TvMainContent(
                            tab = activeTab,
                            settingsSection = settingsSection,
                            onChangeSettingsSection = { settingsSection = it },
                            session = session!!,
                            activeProfile = activeProfile ?: profiles.first(),
                            catalog = rankedCatalog,
                            favorites = favorites,
                            topNavFocusRequester = topNavFocusRequester,
                            contentFocusRequester = contentFocusRequester,
                            onRequireUltra = { showUltraQrModal = true },
                            onToggleFav = { id ->
                                val next = if (favorites.contains(id)) favorites - id else favorites + id
                                favorites = next
                                prefs.edit().putStringSet("favorites", next).apply()
                            },
                            onOpenDetails = {
                                recordItemClick(it)
                                detailItem = it
                            },
                            onPlayDirect = {
                                recordItemClick(it)
                                playingItem = it
                            },
                            onSwitchProfile = { showProfilePicker = true },
                            onRefreshCatalog = {
                                scope.launch { catalog = SupabaseClient.fetchCatalog() }
                            },
                            onRefreshSessionPlan = {
                                scope.launch {
                                    val refreshed = SupabaseClient.refreshMemberSession(session!!)
                                    if (refreshed != null) {
                                        saveSession(refreshed)
                                    } else {
                                        saveSession(null)
                                    }
                                }
                            },
                            onUpdateSession = { updated ->
                                val curProf = activeProfile
                                if (curProf != null) {
                                    val nextList = profiles.map {
                                        if (it.id == curProf.id) it.copy(name = updated.name, avatarId = updated.avatarId) else it
                                    }
                                    profiles = nextList
                                    saveProfiles(prefs, nextList)
                                    activeProfile = nextList.firstOrNull { it.id == curProf.id }
                                }
                                saveSession(updated)
                            },
                            onLogout = { saveSession(null) }
                        )
                    }
                    TvTopNavBar(
                        activeTab = activeTab,
                        activeProfile = activeProfile ?: profiles.first(),
                        focusRequester = topNavFocusRequester,
                        contentFocusRequester = contentFocusRequester,
                        onSelectTab = { tab ->
                            activeTab = tab
                            if (tab == TvTab.SETTINGS) settingsSection = SettingsSection.SETTINGS
                        },
                        onOpenProfileShortcut = {
                            showProfilePicker = true
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun TvStreamIntroSplash() {
    val progress = remember { Animatable(0f) }
    val logoAlpha = remember { Animatable(0f) }
    val logoScale = remember { Animatable(0.82f) }

    LaunchedEffect(Unit) {
        launch { progress.animateTo(1f, tween(1700, easing = FastOutSlowInEasing)) }
        delay(250)
        launch { logoAlpha.animateTo(1f, tween(550)) }
        launch { logoScale.animateTo(1.06f, tween(1100, easing = FastOutSlowInEasing)) }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val p = progress.value
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(CinevoCrimson.copy(alpha = 0.35f * logoAlpha.value), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = 440f * (0.6f + p * 0.4f)
                ),
                radius = 440f,
                center = Offset(cx, cy)
            )
        }
        Text(
            text = "CINEVO TV+",
            color = CinevoCrimson,
            fontSize = 62.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 7.sp,
            modifier = Modifier.scale(logoScale.value).alpha(logoAlpha.value)
        )
    }
}

@Composable
fun TvLoginScreen(onSuccess: (TvUserSession) -> Unit) {
    var linkCode by remember { mutableStateOf((100000 + Random.nextInt(900000)).toString()) }
    var codeRegistered by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val encodedSiteUrl = remember(linkCode) {
        URLEncoder.encode("https://gamblingshield.github.io/cinevo/?tvcode=$linkCode", "UTF-8")
    }
    val qrImageUrl = "https://api.qrserver.com/v1/create-qr-code/?size=240x240&bgcolor=FFFFFF&color=070608&data=$encodedSiteUrl"

    LaunchedEffect(linkCode) {
        codeRegistered = SupabaseClient.registerTvLinkCode(linkCode)
        if (!codeRegistered) return@LaunchedEffect
        while (true) {
            delay(2500)
            val linkedSession = SupabaseClient.pollTvLinkCode(linkCode)
            if (linkedSession != null) {
                onSuccess(linkedSession)
                break
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(CinevoCrimson.copy(alpha = 0.22f), CinevoBg), radius = 1000f)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.dp)) {
            Text("CINEVO TV+", color = CinevoCrimson, fontSize = 36.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                // Carte 1 : Connexion rapide par Code & QR Code (façon Netflix TV)
                Column(
                    modifier = Modifier
                        .width(420.dp)
                        .background(CinevoSurface, RoundedCornerShape(18.dp))
                        .border(1.dp, CinevoCrimson.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
                        .padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Connexion rapide par Code", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Scannez le QR Code ou entrez ce code sur le site Cinevo (Paramètres → Connecter ma TV) :",
                        color = CinevoMuted,
                        fontSize = 13.sp
                    )
                    AsyncImage(
                        model = qrImageUrl,
                        contentDescription = "QR Code Cinevo TV",
                        modifier = Modifier
                            .size(148.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .padding(6.dp)
                    )
                    Text(
                        text = "${linkCode.substring(0, 3)} ${linkCode.substring(3, 6)}",
                        color = CinevoGold,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 6.sp
                    )
                    Text(
                        text = if (codeRegistered) "En attente de validation sur votre téléphone/PC…" else "Association rapide temporairement indisponible pendant la sécurisation",
                        color = if (codeRegistered) CinevoGreen else CinevoMuted,
                        fontSize = 11.sp
                    )
                    Button(
                        onClick = { linkCode = (100000 + Random.nextInt(900000)).toString() },
                        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                    ) { Text("Générer un nouveau code", fontSize = 12.sp) }
                }

                // Carte 2 : Connexion classique E-mail & Mot de passe
                Column(
                    modifier = Modifier
                        .width(420.dp)
                        .background(CinevoSurface, RoundedCornerShape(18.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                        .padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Connexion Offre Ultra", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Adresse e-mail", color = Color(0xFFFF7A85)) },
                        singleLine = true,
                        colors = cinevoFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Mot de passe", color = Color(0xFFFF7A85)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        colors = cinevoFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (errorMsg != null) {
                        Text(errorMsg!!, color = Color(0xFFFF8596), fontSize = 13.sp)
                    }
                    Button(
                        onClick = {
                            loading = true
                            errorMsg = null
                            scope.launch {
                                val res = SupabaseClient.loginAndVerifyPremium(email, password)
                                loading = false
                                res.onSuccess(onSuccess).onFailure { errorMsg = it.message }
                            }
                        },
                        enabled = !loading,
                        colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(if (loading) "Connexion..." else "Se connecter", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TvPencilIcon(color: Color, modifier: Modifier = Modifier.size(14.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.12f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val body = Path().apply {
            moveTo(w * 0.68f, h * 0.14f)
            lineTo(w * 0.86f, h * 0.32f)
            lineTo(w * 0.34f, h * 0.84f)
            lineTo(w * 0.14f, h * 0.86f)
            lineTo(w * 0.16f, h * 0.66f)
            close()
        }
        drawPath(body, color = color, style = stroke)
        drawLine(
            color = color,
            start = Offset(w * 0.56f, h * 0.26f),
            end = Offset(w * 0.74f, h * 0.44f),
            strokeWidth = sw,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun TvProfilePickerScreen(
    profiles: List<TvProfile>,
    onSelectProfile: (TvProfile) -> Unit,
    onUpdateProfileAvatar: (TvProfile, String) -> Unit,
    onAddProfile: (String, String) -> Unit
) {
    var adding by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<TvProfile?>(null) }
    var newName by remember { mutableStateOf("") }
    var newAvatar by remember { mutableStateOf("avatar-m2") }

    Box(modifier = Modifier.fillMaxSize().background(CinevoBg), contentAlignment = Alignment.Center) {
        if (editingProfile != null) {
            val target = editingProfile!!
            var chosenAvatar by remember(target.id) { mutableStateOf(target.avatarId) }
            Column(
                modifier = Modifier
                    .width(720.dp)
                    .background(CinevoSurface, RoundedCornerShape(20.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp))
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Text("Profil : ${target.name}", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Choisissez un nouvel avatar", color = CinevoMuted, fontSize = 14.sp)
                LazyRow(
                    contentPadding = PaddingValues(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    items(SupabaseClient.websiteAvatars) { (id, url) ->
                        val isSelected = chosenAvatar == id
                        Card(
                            onClick = { chosenAvatar = id },
                            colors = CardDefaults.colors(containerColor = CinevoBg, focusedContainerColor = CinevoBg),
                            border = CardDefaults.border(
                                border = if (isSelected) Border(BorderStroke(3.dp, CinevoCrimson)) else Border.None,
                                focusedBorder = Border(BorderStroke(3.dp, Color.White))
                            ),
                            shape = CardDefaults.shape(RoundedCornerShape(16.dp)),
                            modifier = Modifier.padding(4.dp).size(92.dp)
                        ) {
                            AsyncImage(model = url, contentDescription = id, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Button(
                        onClick = {
                            onUpdateProfileAvatar(target, chosenAvatar)
                            editingProfile = null
                        },
                        colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                    ) { Text("Enregistrer l'avatar", fontWeight = FontWeight.Bold) }
                    Button(
                        onClick = { editingProfile = null },
                        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                    ) { Text("← Retour") }
                }
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(28.dp)) {
                Text("Qui regarde Cinevo TV+ ?", color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                if (!adding) {
                    LazyRow(
                        contentPadding = PaddingValues(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        items(profiles) { prof ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Card(
                                    onClick = { onSelectProfile(prof) },
                                    colors = CardDefaults.colors(containerColor = CinevoSurface, focusedContainerColor = CinevoSurface),
                                    shape = CardDefaults.shape(RoundedCornerShape(14.dp)),
                                    border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White))),
                                    modifier = Modifier.padding(4.dp).size(136.dp)
                                ) {
                                    AsyncImage(
                                        model = SupabaseClient.avatarUrlFor(prof.avatarId),
                                        contentDescription = prof.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Text(prof.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                Button(
                                    onClick = { editingProfile = prof },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.colors(
                                        containerColor = Color.White.copy(alpha = 0.12f),
                                        focusedContainerColor = Color.White,
                                        contentColor = Color.White,
                                        focusedContentColor = CinevoBg
                                    )
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TvPencilIcon(color = LocalContentColor.current, modifier = Modifier.size(14.dp))
                                        Text("Modifier", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                        if (profiles.size < 5) {
                            item {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Card(
                                        onClick = { adding = true },
                                        colors = CardDefaults.colors(containerColor = CinevoSurface, focusedContainerColor = Color.White.copy(alpha = 0.16f)),
                                        shape = CardDefaults.shape(RoundedCornerShape(14.dp)),
                                        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, CinevoCrimson))),
                                        modifier = Modifier.padding(4.dp).size(136.dp)
                                    ) {
                                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Text("+", color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Light)
                                        }
                                    }
                                    Text("Ajouter un profil", color = CinevoMuted, fontSize = 15.sp)
                                }
                            }
                        }
                    }
                } else {
                Column(
                    modifier = Modifier.width(480.dp).background(CinevoSurface, RoundedCornerShape(16.dp)).padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("Nouveau profil (Offre Ultra : jusqu'à 5)", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Prénom du profil", color = Color(0xFFFF7A85)) },
                        singleLine = true,
                        colors = cinevoFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(SupabaseClient.websiteAvatars) { (id, url) ->
                            val sel = newAvatar == id
                            Card(
                                onClick = { newAvatar = id },
                                colors = CardDefaults.colors(containerColor = CinevoBg, focusedContainerColor = CinevoBg),
                                border = CardDefaults.border(
                                    border = if (sel) Border(BorderStroke(3.dp, CinevoCrimson)) else Border.None,
                                    focusedBorder = Border(BorderStroke(3.dp, Color.White))
                                ),
                                shape = CardDefaults.shape(CircleShape),
                                modifier = Modifier.size(58.dp)
                            ) {
                                AsyncImage(model = url, contentDescription = id, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = {
                                onAddProfile(newName, newAvatar)
                                newName = ""
                                adding = false
                            },
                            colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                        ) { Text("Créer le profil") }
                        Button(
                            onClick = { adding = false },
                            colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                        ) { Text("Annuler") }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun cinevoFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color(0xFFFF4D5A),
    unfocusedTextColor = Color(0xFFFF4D5A),
    cursorColor = CinevoCrimson,
    focusedBorderColor = CinevoCrimson,
    unfocusedBorderColor = CinevoCrimson.copy(alpha = 0.6f),
    focusedLabelColor = CinevoCrimson,
    unfocusedLabelColor = Color(0xFFFF7A85),
    focusedContainerColor = Color(0xFF0A090D),
    unfocusedContainerColor = Color(0xFF0A090D)
)

@Composable
fun TvTopIcon(kind: String, color: Color, modifier: Modifier = Modifier.size(18.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.11f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            "search" -> {
                drawCircle(color = color, radius = w * 0.27f, center = Offset(w * 0.42f, h * 0.42f), style = stroke)
                drawLine(color = color, start = Offset(w * 0.62f, h * 0.62f), end = Offset(w * 0.86f, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            "home" -> {
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.46f); lineTo(w * 0.50f, h * 0.14f); lineTo(w * 0.86f, h * 0.46f)
                    moveTo(w * 0.24f, h * 0.42f); lineTo(w * 0.24f, h * 0.84f); lineTo(w * 0.76f, h * 0.84f); lineTo(w * 0.76f, h * 0.42f)
                }
                drawPath(p, color = color, style = stroke)
            }
            "series" -> {
                drawRoundRect(color = color, topLeft = Offset(w * 0.12f, h * 0.20f), size = Size(w * 0.76f, h * 0.50f), cornerRadius = CornerRadius(w * 0.08f), style = stroke)
                drawLine(color = color, start = Offset(w * 0.30f, h * 0.82f), end = Offset(w * 0.70f, h * 0.82f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            "films" -> {
                drawRoundRect(color = color, topLeft = Offset(w * 0.12f, h * 0.18f), size = Size(w * 0.76f, h * 0.64f), cornerRadius = CornerRadius(w * 0.10f), style = stroke)
                val play = Path().apply { moveTo(w * 0.42f, h * 0.35f); lineTo(w * 0.66f, h * 0.50f); lineTo(w * 0.42f, h * 0.65f); close() }
                drawPath(play, color = color)
            }
            "list" -> {
                drawLine(color = color, start = Offset(w * 0.18f, h * 0.28f), end = Offset(w * 0.82f, h * 0.28f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(color = color, start = Offset(w * 0.18f, h * 0.52f), end = Offset(w * 0.82f, h * 0.52f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(color = color, start = Offset(w * 0.18f, h * 0.76f), end = Offset(w * 0.62f, h * 0.76f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            "settings" -> {
                val cx = w * 0.50f; val cy = h * 0.50f; val outerR = w * 0.41f; val innerR = w * 0.30f
                val gear = Path()
                for (i in 0 until 8) {
                    val b = i * (2.0 * Math.PI / 8)
                    val a1 = b - 0.16; val a2 = b + 0.16; val a3 = b + (Math.PI / 8) - 0.18; val a4 = b + (Math.PI / 8) + 0.18
                    if (i == 0) gear.moveTo((cx + cos(a1) * outerR).toFloat(), (cy + sin(a1) * outerR).toFloat())
                    else gear.lineTo((cx + cos(a1) * outerR).toFloat(), (cy + sin(a1) * outerR).toFloat())
                    gear.lineTo((cx + cos(a2) * outerR).toFloat(), (cy + sin(a2) * outerR).toFloat())
                    gear.lineTo((cx + cos(a3) * innerR).toFloat(), (cy + sin(a3) * innerR).toFloat())
                    gear.lineTo((cx + cos(a4) * innerR).toFloat(), (cy + sin(a4) * innerR).toFloat())
                }
                gear.close()
                drawPath(gear, color = color, style = Stroke(width = w * 0.085f, join = StrokeJoin.Round))
                drawCircle(color = color, radius = w * 0.14f, center = Offset(cx, cy), style = Stroke(width = w * 0.085f))
            }
            "power" -> {
                drawArc(color = color, startAngle = -52f, sweepAngle = 284f, useCenter = false, topLeft = Offset(w * 0.16f, h * 0.20f), size = Size(w * 0.68f, h * 0.68f), style = Stroke(width = w * 0.12f, cap = StrokeCap.Round))
                drawLine(color = color, start = Offset(w * 0.50f, h * 0.12f), end = Offset(w * 0.50f, h * 0.48f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
fun TvTopNavBar(
    activeTab: TvTab,
    activeProfile: TvProfile,
    focusRequester: FocusRequester,
    contentFocusRequester: FocusRequester,
    onSelectTab: (TvTab) -> Unit,
    onOpenProfileShortcut: () -> Unit
) {
    val navItems = listOf(
        Triple(TvTab.SEARCH, "search", "Rechercher"),
        Triple(TvTab.HOME, "home", "Accueil"),
        Triple(TvTab.SERIES, "series", "Séries"),
        Triple(TvTab.FILMS, "films", "Films"),
        Triple(TvTab.MY_LIST, "list", "Ma Liste & Reprise")
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(20f)
            .background(Color(0xFF0A090E))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("CINEVO", color = CinevoCrimson, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp, maxLines = 1)
            Text("TV+", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.width(8.dp))
            navItems.forEach { (tab, icon, label) ->
                val selected = activeTab == tab
                Button(
                    onClick = { onSelectTab(tab) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    colors = ButtonDefaults.colors(
                        containerColor = Color.Transparent,
                        focusedContainerColor = Color.White.copy(alpha = 0.18f),
                        contentColor = if (selected) Color.White else Color.White.copy(alpha = 0.68f),
                        focusedContentColor = Color.White
                    ),
                    modifier = (if (tab == TvTab.HOME) Modifier.focusRequester(focusRequester) else Modifier)
                        .focusProperties { down = contentFocusRequester }
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TvTopIcon(kind = icon, color = LocalContentColor.current, modifier = Modifier.size(14.dp))
                            Text(label, fontSize = 12.sp, fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium, maxLines = 1)
                        }
                        Box(
                            modifier = Modifier
                                .width(22.dp)
                                .height(2.5.dp)
                                .background(if (selected) CinevoCrimson else Color.Transparent, RoundedCornerShape(2.dp))
                        )
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(
                onClick = onOpenProfileShortcut,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                colors = ButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    focusedContainerColor = Color.White.copy(alpha = 0.18f),
                    contentColor = Color.White,
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.focusProperties { down = contentFocusRequester }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AsyncImage(
                        model = SupabaseClient.avatarUrlFor(activeProfile.avatarId),
                        contentDescription = activeProfile.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(20.dp).clip(RoundedCornerShape(4.dp))
                    )
                    Text(activeProfile.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            val settingsSelected = activeTab == TvTab.SETTINGS
            Button(
                onClick = { onSelectTab(TvTab.SETTINGS) },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                colors = ButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    focusedContainerColor = Color.White.copy(alpha = 0.18f),
                    contentColor = if (settingsSelected) Color.White else Color.White.copy(alpha = 0.8f),
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.focusProperties { down = contentFocusRequester }
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TvTopIcon(kind = "settings", color = LocalContentColor.current, modifier = Modifier.size(15.dp))
                        Text("Paramètres", fontSize = 12.sp, fontWeight = if (settingsSelected) FontWeight.ExtraBold else FontWeight.Medium, maxLines = 1)
                    }
                    Box(
                        modifier = Modifier
                            .width(22.dp)
                            .height(2.5.dp)
                            .background(if (settingsSelected) CinevoCrimson else Color.Transparent, RoundedCornerShape(2.dp))
                    )
                }
            }
        }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
    }
}

@Composable
fun TvPlatformBadge(platform: String, modifier: Modifier = Modifier) {
    val logoUrl = SupabaseClient.platformLogoUrl(platform)
    if (logoUrl != null) {
        AsyncImage(
            model = logoUrl,
            contentDescription = platform,
            contentScale = ContentScale.Fit,
            modifier = modifier
                .height(28.dp)
                .widthIn(max = 110.dp)
        )
    } else {
        Text(
            platform.uppercase(),
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Black,
            modifier = modifier
                .background(CinevoCrimson, RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun TvMainContent(
    tab: TvTab,
    settingsSection: SettingsSection,
    onChangeSettingsSection: (SettingsSection) -> Unit,
    session: TvUserSession,
    activeProfile: TvProfile,
    catalog: List<TvCatalogItem>,
    favorites: Set<String>,
    topNavFocusRequester: FocusRequester,
    contentFocusRequester: FocusRequester,
    onRequireUltra: () -> Unit,
    onToggleFav: (String) -> Unit,
    onOpenDetails: (TvCatalogItem) -> Unit,
    onPlayDirect: (TvCatalogItem) -> Unit,
    onSwitchProfile: () -> Unit,
    onRefreshCatalog: () -> Unit,
    onRefreshSessionPlan: () -> Unit,
    onUpdateSession: (TvUserSession) -> Unit,
    onLogout: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val films = catalog.filter { it.type == "film" }
    val series = catalog.filter { it.type == "serie" }

    when (tab) {
        TvTab.SETTINGS -> {
            Box(modifier = Modifier.fillMaxSize().padding(top = 68.dp)) {
                TvSettingsHub(
                    section = settingsSection,
                    onSelectSection = onChangeSettingsSection,
                    session = session,
                    activeProfile = activeProfile,
                    topNavFocusRequester = topNavFocusRequester,
                    contentFocusRequester = contentFocusRequester,
                    onRequireUltra = onRequireUltra,
                    onSwitchProfile = onSwitchProfile,
                    onRefreshCatalog = onRefreshCatalog,
                    onRefreshSessionPlan = onRefreshSessionPlan,
                    onUpdateSession = onUpdateSession,
                    onLogout = onLogout
                )
            }
        }
        TvTab.MY_LIST -> {
            val ctx = LocalContext.current
            val sp = remember { ctx.getSharedPreferences("cinevo_tv_prefs", Context.MODE_PRIVATE) }
            val favItems = catalog.filter { favorites.contains(it.id) }
            val resumeItems = catalog.filter { sp.getLong("pos_${it.id}", 0L) > 5000L }
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(top = 68.dp),
                contentPadding = PaddingValues(horizontal = 40.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                if (resumeItems.isEmpty() && favItems.isEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Ma Liste & Reprise", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            Text("Aucun titre en cours de lecture ou dans Ma Liste pour le moment.", color = CinevoMuted, fontSize = 15.sp)
                            Button(
                                onClick = { runCatching { topNavFocusRequester.requestFocus() } },
                                colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                                modifier = Modifier.focusRequester(contentFocusRequester).focusProperties { up = topNavFocusRequester }
                            ) { Text("Retour à la navigation") }
                        }
                    }
                } else {
                    if (resumeItems.isNotEmpty()) {
                        item {
                            TvCatalogRow(
                                title = "Reprendre la lecture (${resumeItems.size})",
                                items = resumeItems,
                                firstItemFocusRequester = contentFocusRequester,
                                upFocusRequester = topNavFocusRequester,
                                onFocusItem = {},
                                onOpenDetails = onOpenDetails
                            )
                        }
                    }
                    if (favItems.isNotEmpty()) {
                        item {
                            TvCatalogRow(
                                title = "Ma Liste (${favItems.size})",
                                items = favItems,
                                firstItemFocusRequester = if (resumeItems.isEmpty()) contentFocusRequester else null,
                                upFocusRequester = if (resumeItems.isEmpty()) topNavFocusRequester else null,
                                onFocusItem = {},
                                onOpenDetails = onOpenDetails
                            )
                        }
                    }
                }
            }
        }
        TvTab.SEARCH -> {
            val matches = catalog.filter {
                it.title.contains(searchQuery, ignoreCase = true) ||
                    it.genres.any { g -> g.contains(searchQuery, ignoreCase = true) } ||
                    it.cast.any { c -> c.contains(searchQuery, ignoreCase = true) }
            }
            LazyColumn(modifier = Modifier.fillMaxSize().padding(top = 68.dp), contentPadding = PaddingValues(36.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                item {
                    Text("Rechercher dans le catalogue", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Titre, genre ou acteur...", color = Color(0xFFFF7A85)) },
                        singleLine = true,
                        colors = cinevoFieldColors(),
                        modifier = Modifier
                            .width(500.dp)
                            .focusRequester(contentFocusRequester)
                            .focusProperties { up = topNavFocusRequester }
                    )
                }
                item { TvCatalogRow("Résultats (${matches.size})", matches, onFocusItem = {}, onOpenDetails = onOpenDetails) }
            }
        }
        else -> {
            val visible = when (tab) {
                TvTab.FILMS -> films
                TvTab.SERIES -> series
                else -> catalog
            }
            var previewItem by remember(tab, visible) { mutableStateOf(visible.firstOrNull()) }
            val hero = previewItem ?: visible.firstOrNull()
            val listState = rememberLazyListState()
            val rowScope = rememberCoroutineScope()
            var resolvedHeroBackdrop by remember(hero?.id) { mutableStateOf(hero?.backdropUrl ?: "") }
            LaunchedEffect(hero?.id) {
                if (hero != null && (hero.backdropUrl.isBlank() || hero.backdropUrl == hero.posterUrl)) {
                    val tmdbBg = SupabaseClient.findTmdbBackdrop(hero.title, hero.type)
                    if (!tmdbBg.isNullOrBlank()) resolvedHeroBackdrop = tmdbBg
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(top = 56.dp),
                contentPadding = PaddingValues(bottom = 72.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (hero != null) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(230.dp)
                                .background(CinevoBg)
                        ) {
                            AsyncImage(
                                model = resolvedHeroBackdrop.ifBlank { hero.posterUrl },
                                contentDescription = hero.title,
                                contentScale = ContentScale.Crop,
                                alignment = Alignment.TopCenter,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier.fillMaxSize().background(
                                    Brush.horizontalGradient(listOf(CinevoBg, CinevoBg.copy(alpha = 0.72f), Color.Transparent))
                                )
                            )
                            Box(
                                modifier = Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent, CinevoBg))
                                )
                            )
                            Column(
                                modifier = Modifier.align(Alignment.BottomStart).padding(start = 40.dp, end = 40.dp, bottom = 14.dp).widthIn(max = 580.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    TvPlatformBadge(hero.platform)
                                    Text("${hero.year} • ${hero.duration}", color = CinevoMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(hero.title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                                Text(hero.synopsis, color = Color(0xFFDCD8E6), fontSize = 13.sp, maxLines = 2)
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(
                                        onClick = { onPlayDirect(hero) },
                                        colors = ButtonDefaults.colors(containerColor = Color.White, focusedContainerColor = CinevoCrimson, contentColor = Color.Black, focusedContentColor = Color.White),
                                        modifier = Modifier
                                            .focusRequester(contentFocusRequester)
                                            .focusProperties { up = topNavFocusRequester }
                                            .onFocusChanged { if (it.isFocused) rowScope.launch { listState.animateScrollToItem(0) } }
                                    ) { Text("▶ Lecture", fontWeight = FontWeight.Bold) }
                                    Button(
                                        onClick = { onOpenDetails(hero) },
                                        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.22f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = Color.Black),
                                        modifier = Modifier
                                            .focusProperties { up = topNavFocusRequester }
                                            .onFocusChanged { if (it.isFocused) rowScope.launch { listState.animateScrollToItem(0) } }
                                    ) { Text("Plus d'infos", fontWeight = FontWeight.SemiBold) }
                                    Button(
                                        onClick = { onToggleFav(hero.id) },
                                        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.16f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = Color.Black),
                                        modifier = Modifier
                                            .focusProperties { up = topNavFocusRequester }
                                            .onFocusChanged { if (it.isFocused) rowScope.launch { listState.animateScrollToItem(0) } }
                                    ) { Text(if (favorites.contains(hero.id)) "✓ Ma Liste" else "+ Ma Liste") }
                                }
                            }
                        }
                    }
                }
                if (tab != TvTab.SERIES && films.isNotEmpty()) {
                    item {
                        Box(Modifier.padding(horizontal = 40.dp)) {
                            TvCatalogRow(
                                title = "Films",
                                items = films,
                                showTitle = false,
                                firstItemFocusRequester = if (hero == null) contentFocusRequester else null,
                                upFocusRequester = if (hero != null) contentFocusRequester else topNavFocusRequester,
                                onFocusItem = { previewItem = it },
                                onOpenDetails = onOpenDetails
                            )
                        }
                    }
                }
                if (tab != TvTab.FILMS && series.isNotEmpty()) {
                    val isFirstRow = tab == TvTab.SERIES || films.isEmpty()
                    item {
                        Box(Modifier.padding(horizontal = 40.dp)) {
                            TvCatalogRow(
                                title = "Séries",
                                items = series,
                                showTitle = false,
                                firstItemFocusRequester = if (hero == null && isFirstRow) contentFocusRequester else null,
                                upFocusRequester = if (isFirstRow) (if (hero != null) contentFocusRequester else topNavFocusRequester) else null,
                                onFocusItem = { previewItem = it },
                                onOpenDetails = onOpenDetails
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TvSettingsHub(
    section: SettingsSection,
    onSelectSection: (SettingsSection) -> Unit,
    session: TvUserSession,
    activeProfile: TvProfile,
    topNavFocusRequester: FocusRequester,
    contentFocusRequester: FocusRequester,
    onRequireUltra: () -> Unit,
    onSwitchProfile: () -> Unit,
    onRefreshCatalog: () -> Unit,
    onRefreshSessionPlan: () -> Unit,
    onUpdateSession: (TvUserSession) -> Unit,
    onLogout: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(
                SettingsSection.SETTINGS to "Paramètres",
                SettingsSection.SUBSCRIPTION to "Mon Abonnement"
            ).forEachIndexed { idx, (sec, label) ->
                val sel = section == sec
                Button(
                    onClick = { onSelectSection(sec) },
                    colors = ButtonDefaults.colors(
                        containerColor = if (sel) CinevoCrimson else Color.White.copy(alpha = 0.12f),
                        focusedContainerColor = Color.White,
                        contentColor = Color.White,
                        focusedContentColor = CinevoBg
                    ),
                    modifier = (if (idx == 0) Modifier.focusRequester(contentFocusRequester) else Modifier)
                        .focusProperties { up = topNavFocusRequester }
                ) { Text(label, fontSize = 13.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.SemiBold) }
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onLogout,
                colors = ButtonDefaults.colors(containerColor = Color(0xFF32141C), focusedContainerColor = CinevoCrimson, contentColor = Color(0xFFFF98A6), focusedContentColor = Color.White),
                modifier = Modifier.focusProperties { up = topNavFocusRequester }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvTopIcon(kind = "power", color = LocalContentColor.current, modifier = Modifier.size(16.dp))
                    Text("Déconnexion", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        when (section) {
            SettingsSection.SUBSCRIPTION -> TvSubscriptionScreen(session = session, onRefreshStatus = onRefreshSessionPlan)
            SettingsSection.SETTINGS -> TvSettingsScreen(
                session = session,
                onRequireUltra = onRequireUltra,
                onRefreshCatalog = onRefreshCatalog
            )
        }
    }
}

@Composable
fun TvProfileScreen(session: TvUserSession, onUpdateSession: (TvUserSession) -> Unit) {
    var selectedAvatar by remember(session.avatarId) { mutableStateOf(session.avatarId) }
    var savedMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CinevoSurface, RoundedCornerShape(16.dp))
            .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
            .padding(26.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Avatar du profil : ${session.name}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Choisissez l'avatar de votre profil (synchronisé avec le site web).", color = CinevoMuted, fontSize = 13.sp)
        LazyRow(
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            items(SupabaseClient.websiteAvatars) { (id, url) ->
                val isSelected = selectedAvatar == id
                Card(
                    onClick = {
                        selectedAvatar = id
                        onUpdateSession(session.copy(avatarId = id))
                        savedMsg = "Avatar mis à jour ✓"
                    },
                    colors = CardDefaults.colors(containerColor = CinevoBg, focusedContainerColor = CinevoBg),
                    border = CardDefaults.border(
                        border = if (isSelected) Border(BorderStroke(3.dp, CinevoCrimson)) else Border.None,
                        focusedBorder = Border(BorderStroke(3.dp, Color.White))
                    ),
                    shape = CardDefaults.shape(RoundedCornerShape(16.dp)),
                    modifier = Modifier.padding(4.dp).size(92.dp)
                ) {
                    AsyncImage(model = url, contentDescription = id, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        }
        if (savedMsg != null) {
            Text(savedMsg!!, color = CinevoGreen, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun TvSubscriptionScreen(session: TvUserSession, onRefreshStatus: () -> Unit) {
    var refreshedMsg by remember { mutableStateOf<String?>(null) }
    val isUltraPlan = session.plan.equals("ultra", ignoreCase = true)
    val isPremiumPlan = session.plan.equals("premium", ignoreCase = true)
    val planTitle = when {
        isUltraPlan -> "OFFRE ULTRA"
        isPremiumPlan -> "OFFRE PREMIUM"
        else -> "OFFRE STANDARD"
    }
    val qrUpgradeUrl = "https://api.qrserver.com/v1/create-qr-code/?size=220x220&bgcolor=FFFFFF&color=070608&data=" +
        URLEncoder.encode("https://gamblingshield.github.io/cinevo/?upgrade=ultra", "UTF-8")

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(
            modifier = Modifier
                .weight(1.2f)
                .background(CinevoSurface, RoundedCornerShape(16.dp))
                .border(2.dp, if (isUltraPlan) CinevoGold else CinevoCrimson, RoundedCornerShape(16.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(planTitle, color = if (isUltraPlan) CinevoGold else CinevoCrimson, fontSize = 20.sp, fontWeight = FontWeight.Black)
                Text("ACTIF", color = CinevoBg, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.background(CinevoGreen, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
            }
            Text("Compte : ${session.email}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            val perks = when {
                isUltraPlan -> listOf(
                    "Accès complet à Cinevo TV+ et au site web sans publicité",
                    "Expérience cinéma ultime sur votre téléviseur",
                    "Jusqu'à 5 écrans simultanés et 5 profils personnalisés",
                    "Accès prioritaire aux nouveautés du catalogue"
                )
                isPremiumPlan -> listOf(
                    "Accès à Cinevo TV+ et au site web sans publicité",
                    "Jusqu'à 3 écrans simultanés",
                    "Passez en Ultra pour débloquer l'expérience cinéma ultime et 5 écrans"
                )
                else -> listOf(
                    "Accès limité sur le site web",
                    "Passez en Premium ou Ultra pour profiter pleinement de Cinevo TV+"
                )
            }
            perks.forEach { feat -> Text("• $feat", color = Color(0xFFDCD8E6), fontSize = 13.sp, lineHeight = 19.sp) }
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = {
                    onRefreshStatus()
                    refreshedMsg = when {
                        isUltraPlan -> "Vous profitez déjà du meilleur abonnement de Cinevo (Offre Ultra) ✓"
                        isPremiumPlan -> "Vous êtes actuellement en Offre Premium. Passez à l'Offre Ultra pour débloquer l'expérience cinéma ultime et 5 écrans."
                        else -> "Vous êtes actuellement en Offre Standard. Passez à l'Offre Premium ou Ultra pour profiter pleinement de Cinevo TV+."
                    }
                },
                colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
            ) { Text("Actualiser mon statut", fontWeight = FontWeight.Bold) }
            if (refreshedMsg != null) {
                Text(refreshedMsg!!, color = if (isUltraPlan) CinevoGreen else CinevoGold, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .background(CinevoSurface, RoundedCornerShape(16.dp))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                if (isUltraPlan) "Vous profitez du meilleur de Cinevo" else "Passez à l'expérience Ultra",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                if (isUltraPlan) "Votre abonnement soutient directement l'enrichissement continu de Cinevo TV+."
                else "Débloquez la meilleure qualité cinéma sur votre téléviseur, 5 écrans simultanés et soutenez l'évolution de Cinevo.",
                color = CinevoMuted,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
            AsyncImage(
                model = qrUpgradeUrl,
                contentDescription = "QR Code Offre Ultra",
                modifier = Modifier.size(134.dp).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(6.dp)
            )
            Text("Scannez pour gérer votre offre", color = CinevoGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun TvSettingsScreen(
    session: TvUserSession,
    onRequireUltra: () -> Unit,
    onRefreshCatalog: () -> Unit
) {
    val ctx = LocalContext.current
    val sp = remember { ctx.getSharedPreferences("cinevo_tv_prefs", Context.MODE_PRIVATE) }
    val isUltra = session.plan.equals("ultra", ignoreCase = true)
    var hdrAuto by remember { mutableStateOf(isUltra && sp.getBoolean("hdrAuto", true)) }
    var atmosPassthrough by remember { mutableStateOf(isUltra && sp.getBoolean("atmosPassthrough", true)) }
    var autoPlayNext by remember { mutableStateOf(sp.getBoolean("autoPlayNext", true)) }
    var networkResult by remember { mutableStateOf<String?>(null) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var updatingApp by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(
            modifier = Modifier
                .weight(1f)
                .background(CinevoSurface, RoundedCornerShape(16.dp))
                .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("CONNEXION & CATALOGUE", color = CinevoCrimson, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
            Button(
                onClick = {
                    networkResult = "Test en cours…"
                    scope.launch {
                        val (ok, ms) = SupabaseClient.measureNetworkStatus()
                        networkResult = if (ok) "Connexion OK • Latence ${ms} ms" else "Erreur de connexion (${ms} ms)"
                    }
                },
                colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Vérifier votre connexion", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            Button(
                onClick = {
                    Coil.imageLoader(ctx).memoryCache?.clear()
                    actionFeedback = "Cache vidé et catalogue actualisé ✓"
                    onRefreshCatalog()
                },
                colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Vider le cache & Actualiser", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            Button(
                onClick = {
                    if (updatingApp) return@Button
                    updatingApp = true
                    updateStatus = "Recherche de mise à jour…"
                    scope.launch {
                        val updateResult = SupabaseClient.checkAppUpdate(BuildConfig.VERSION_CODE)
                        val update = updateResult.getOrElse { error ->
                            updateStatus = "Erreur de vérification : ${error.message ?: "connexion impossible"}"
                            updatingApp = false
                            return@launch
                        }
                        if (update == null) {
                            updateStatus = "Application à jour (v${BuildConfig.VERSION_NAME}) ✓"
                            updatingApp = false
                            return@launch
                        }
                        updateStatus = "Téléchargement v${update.versionName}…"
                        val apkFile = File(ctx.cacheDir, "updates/CinevoTV.apk")
                        val ok = SupabaseClient.downloadUpdateApk(update.apkUrl, apkFile)
                        updatingApp = false
                        if (!ok) {
                            updateStatus = "Échec du téléchargement de la mise à jour"
                            return@launch
                        }
                        updateStatus = "Installation v${update.versionName}…"
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
                            updateStatus = "Autorisez « Sources inconnues » pour Cinevo TV puis recliquez"
                            runCatching {
                                ctx.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:${ctx.packageName}")
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                            return@launch
                        }
                        runCatching {
                            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apkFile)
                            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "application/vnd.android.package-archive")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(installIntent)
                        }.onFailure {
                            updateStatus = "Impossible d'ouvrir l'installeur Android"
                        }
                    }
                },
                colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.10f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier
                    .width(240.dp)
                    .height(38.dp)
            ) { Text("Mettre à jour", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
            if (updateStatus != null) Text(updateStatus!!, color = CinevoGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (networkResult != null) Text(networkResult!!, color = CinevoGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (actionFeedback != null) Text(actionFeedback!!, color = CinevoGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .background(CinevoSurface, RoundedCornerShape(16.dp))
                .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("LECTURE & IMAGE", color = CinevoGold, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
            Button(
                onClick = { autoPlayNext = !autoPlayNext; sp.edit().putBoolean("autoPlayNext", autoPlayNext).apply() },
                colors = ButtonDefaults.colors(containerColor = if (autoPlayNext) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Lecture automatique : ${if (autoPlayNext) "Activée" else "Désactivée"}", fontSize = 13.sp) }
            Button(
                onClick = {
                    if (!isUltra) {
                        onRequireUltra()
                    } else {
                        hdrAuto = !hdrAuto
                        sp.edit().putBoolean("hdrAuto", hdrAuto).apply()
                    }
                },
                colors = ButtonDefaults.colors(
                    containerColor = if (isUltra && hdrAuto) CinevoCrimson else Color.White.copy(alpha = 0.12f),
                    focusedContainerColor = Color.White,
                    contentColor = if (isUltra) Color.White else CinevoMuted,
                    focusedContentColor = CinevoBg
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (isUltra) "HDR10+ / Dolby Vision Auto : ${if (hdrAuto) "Activé" else "Désactivé"}"
                    else "HDR10+ / Dolby Vision Auto (Réservé Ultra)",
                    fontSize = 13.sp
                )
            }
            Button(
                onClick = {
                    if (!isUltra) {
                        onRequireUltra()
                    } else {
                        atmosPassthrough = !atmosPassthrough
                        sp.edit().putBoolean("atmosPassthrough", atmosPassthrough).apply()
                    }
                },
                colors = ButtonDefaults.colors(
                    containerColor = if (isUltra && atmosPassthrough) CinevoCrimson else Color.White.copy(alpha = 0.12f),
                    focusedContainerColor = Color.White,
                    contentColor = if (isUltra) Color.White else CinevoMuted,
                    focusedContentColor = CinevoBg
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (isUltra) "Dolby Atmos Passthrough : ${if (atmosPassthrough) "Activé" else "Désactivé"}"
                    else "Dolby Atmos Passthrough (Réservé Ultra)",
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
fun TvUltraUpgradeQrOverlay(onRefreshPlan: () -> Unit, onBack: () -> Unit) {
    val qrUpgradeUrl = "https://api.qrserver.com/v1/create-qr-code/?size=240x240&bgcolor=FFFFFF&color=070608&data=" +
        URLEncoder.encode("https://gamblingshield.github.io/cinevo/?upgrade=ultra", "UTF-8")

    Box(modifier = Modifier.fillMaxSize().background(CinevoBg.copy(alpha = 0.96f)), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .width(560.dp)
                .background(CinevoSurface, RoundedCornerShape(20.dp))
                .border(2.dp, CinevoCrimson, RoundedCornerShape(20.dp))
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("FONCTIONNALITÉ RÉSERVÉE À L'OFFRE ULTRA", color = CinevoCrimson, fontSize = 20.sp, fontWeight = FontWeight.Black)
            Text(
                "Scannez ce QR Code avec votre téléphone pour passer directement à l'Offre Ultra et activer cette option sur votre téléviseur.",
                color = Color(0xFFDCD8E6),
                fontSize = 14.sp
            )
            AsyncImage(
                model = qrUpgradeUrl,
                contentDescription = "QR Code Offre Ultra",
                modifier = Modifier.size(180.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(8.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onRefreshPlan, colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)) {
                    Text("J'ai activé Ultra", fontWeight = FontWeight.Bold)
                }
                Button(onClick = onBack, colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.16f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)) {
                    Text("← Fermer")
                }
            }
        }
    }
}

private fun extractYoutubeId(rawUrl: String): String? {
    val embedMatch = Regex("youtube\\.com/embed/([A-Za-z0-9_-]{6,})").find(rawUrl)
    if (embedMatch != null) return embedMatch.groupValues[1]
    val watchMatch = Regex("[?&]v=([A-Za-z0-9_-]{6,})").find(rawUrl)
    if (watchMatch != null) return watchMatch.groupValues[1]
    val shortMatch = Regex("youtu\\.be/([A-Za-z0-9_-]{6,})").find(rawUrl)
    if (shortMatch != null) return shortMatch.groupValues[1]
    return null
}

private fun youtubeEmbedHtml(videoId: String, muted: Boolean): String {
    val muteFlag = if (muted) "1" else "0"
    val controlsFlag = if (muted) "0" else "1"
    return """
        <!DOCTYPE html>
        <html>
        <head>
        <meta name="viewport" content="width=device-width, initial-scale=1.0">
        <style>html,body,#player{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden;}</style>
        </head>
        <body>
        <div id="player"></div>
        <script src="https://www.youtube.com/iframe_api"></script>
        <script>
        var player;
        function onYouTubeIframeAPIReady() {
          player = new YT.Player('player', {
            videoId: '$videoId',
            playerVars: {
              autoplay: 1,
              mute: $muteFlag,
              controls: $controlsFlag,
              loop: 1,
              playlist: '$videoId',
              playsinline: 1,
              rel: 0,
              modestbranding: 1,
              origin: 'https://gamblingshield.github.io'
            },
            events: {
              onReady: function(e) {
                ${if (muted) "e.target.mute();" else ""}
                e.target.playVideo();
              },
              onError: function() {
                window.location.href = 'https://m.youtube.com/watch?v=$videoId';
              }
            }
          });
        }
        </script>
        </body>
        </html>
    """.trimIndent()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TvDetailsScreen(
    item: TvCatalogItem,
    isFav: Boolean,
    onToggleFav: (String) -> Unit,
    onPlay: () -> Unit,
    onWatchTrailer: (String) -> Unit,
    onBack: () -> Unit
) {
    var previewTrailerUrl by remember(item.id) { mutableStateOf(item.trailerUrl) }
    var resolvedBackdrop by remember(item.id) { mutableStateOf(item.backdropUrl) }

    LaunchedEffect(item.id) {
        launch {
            if (item.backdropUrl.isBlank() || item.backdropUrl == item.posterUrl) {
                val tmdbBg = SupabaseClient.findTmdbBackdrop(item.title, item.type)
                if (!tmdbBg.isNullOrBlank()) resolvedBackdrop = tmdbBg
            }
        }
        if (previewTrailerUrl.isBlank()) {
            previewTrailerUrl = SupabaseClient.findTmdbTrailerEmbed(item.title, item.type) ?: ""
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(CinevoBg)) {
        AsyncImage(
            model = resolvedBackdrop.ifBlank { item.posterUrl },
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxSize().alpha(0.38f)
        )
        Box(modifier = Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(CinevoBg, CinevoBg.copy(alpha = 0.88f), CinevoBg.copy(alpha = 0.45f)))))
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(44.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item {
                Button(
                    onClick = onBack,
                    colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)
                ) { Text("← Retour au catalogue") }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.Top) {
                    AsyncImage(
                        model = item.posterUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(230.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp)).background(CinevoSurface)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            TvPlatformBadge(item.platform)
                            Text("${item.year} • ${item.duration} • ${item.rating}", color = CinevoMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(item.title, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Black)
                        if (item.genres.isNotEmpty()) Text("Genres : ${item.genres.joinToString(" • ")}", color = Color(0xFFDAD5E5), fontSize = 13.sp)
                        Text(item.synopsis, color = Color.White, fontSize = 16.sp, lineHeight = 23.sp)
                        Text("Réalisation : ${item.director}", color = CinevoMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        if (item.cast.isNotEmpty()) Text("Distribution : ${item.cast.joinToString(", ")}", color = Color(0xFFDAD5E5), fontSize = 14.sp, lineHeight = 20.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = onPlay, colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)) {
                                Text("▶ Regarder", fontWeight = FontWeight.Bold)
                            }
                            Button(onClick = { onWatchTrailer(previewTrailerUrl) }, colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.16f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)) {
                                Text("Bande-annonce")
                            }
                            Button(onClick = { onToggleFav(item.id) }, colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)) {
                                Text(if (isFav) "✓ Ma Liste" else "+ Ma Liste")
                            }
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TvTrailerWebViewScreen(url: String, title: String, onBack: () -> Unit) {
    val ytId = remember(url) { extractYoutubeId(url) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    // Les bandes-annonces intégrées doivent aussi empêcher la veille.
                    keepScreenOn = true
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
                    webChromeClient = object : WebChromeClient() {
                        override fun getDefaultVideoPoster(): android.graphics.Bitmap {
                            return android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
                        }
                    }
                    webViewClient = WebViewClient()
                    if (ytId != null) {
                        loadDataWithBaseURL("https://gamblingshield.github.io/cinevo/", youtubeEmbedHtml(ytId, muted = false), "text/html", "utf-8", null)
                    } else {
                        loadUrl(url, mapOf("Referer" to "https://gamblingshield.github.io/cinevo/"))
                    }
                    webViewRef = this
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        Row(
            modifier = Modifier.align(Alignment.TopStart).fillMaxWidth().background(Brush.verticalGradient(listOf(CinevoBg.copy(alpha = 0.9f), Color.Transparent))).padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Button(onClick = onBack, colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)) {
                Text("← Fermer la bande-annonce")
            }
            Text("$title — Bande-annonce", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun TvUltraRequiredScreen(email: String, plan: String, onRefreshPlan: () -> Unit, onLogout: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(48.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("ACCÈS RÉSERVÉ AUX OFFRES PREMIUM & ULTRA", color = CinevoCrimson, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(12.dp))
        Text("Le compte $email est actuellement en Offre Standard.", color = Color.White, fontSize = 16.sp)
        Text("Passez à l'Offre Premium ou Ultra sur le site web pour débloquer Cinevo TV+.", color = CinevoMuted, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Button(onClick = onRefreshPlan, colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)) {
                Text("Vérifier à nouveau")
            }
            Button(onClick = onLogout, colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)) {
                Text("Changer de compte")
            }
        }
    }
}

@Composable
fun TvCatalogRow(
    title: String,
    items: List<TvCatalogItem>,
    showTitle: Boolean = true,
    firstItemFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    onFocusItem: (TvCatalogItem) -> Unit,
    onOpenDetails: (TvCatalogItem) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (showTitle && title.isNotBlank()) {
            Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(items) { idx, item ->
                var isCardFocused by remember { mutableStateOf(false) }
                var cardMod = Modifier
                    .zIndex(if (isCardFocused) 10f else 0f)
                    .padding(4.dp)
                    .width(120.dp)
                    .aspectRatio(2f / 3f)
                    .scale(if (isCardFocused) 1.05f else 1f)
                if (idx == 0 && firstItemFocusRequester != null) {
                    cardMod = cardMod.focusRequester(firstItemFocusRequester)
                }
                if (upFocusRequester != null) {
                    cardMod = cardMod.focusProperties { up = upFocusRequester }
                }
                Card(
                    onClick = { onOpenDetails(item) },
                    colors = CardDefaults.colors(containerColor = CinevoBg, focusedContainerColor = CinevoBg),
                    shape = CardDefaults.shape(shape = RoundedCornerShape(8.dp)),
                    border = CardDefaults.border(focusedBorder = Border(BorderStroke(2.5.dp, Color.White))),
                    modifier = cardMod.onFocusChanged {
                        isCardFocused = it.isFocused
                        if (it.isFocused) onFocusItem(item)
                    }
                ) {
                    AsyncImage(
                        model = item.posterUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize().background(CinevoBg)
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun TvExoPlayerScreen(item: TvCatalogItem, plan: String, displayInfo: TvDisplayInfo, onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val sp = remember { context.getSharedPreferences("cinevo_tv_prefs", Context.MODE_PRIVATE) }
    val isUltraPlan = plan.equals("ultra", ignoreCase = true)
    val hdrAuto = remember { sp.getBoolean("hdrAuto", true) } && isUltraPlan
    val atmosPassthrough = remember { sp.getBoolean("atmosPassthrough", true) } && isUltraPlan
    val savedPos = remember { sp.getLong("pos_${item.id}", 0L) }
    val resolvedUrl = remember(item.id, plan) { item.streamForPlan(plan) }

    if (resolvedUrl.isBlank()) {
        BackHandler { activity?.finish() }
        Column(
            modifier = Modifier.fillMaxSize().background(CinevoBg).padding(48.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "FLUX NON DISPONIBLE POUR VOTRE FORMULE",
                color = CinevoCrimson,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Aucun lien ${if (isUltraPlan) "Offre Ultra" else "Offre Premium"} n'a été configuré pour « ${item.title} ».",
                color = Color.White,
                fontSize = 16.sp
            )
            Spacer(Modifier.height(22.dp))
            Button(
                onClick = onBack,
                colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
            ) { Text("← Retour", fontWeight = FontWeight.Bold) }
        }
        return
    }

    val player = remember(resolvedUrl) {
        val trackSelector = DefaultTrackSelector(context).apply {
            val paramsBuilder = buildUponParameters()
                .setTunnelingEnabled(isUltraPlan)
                .setAllowAudioMixedMimeTypeAdaptiveness(true)
                .setAllowAudioMixedChannelCountAdaptiveness(true)
            if (!isUltraPlan) {
                // Offre Premium strictement plafonnée à 1080p (sans 4K ni HDR)
                paramsBuilder.setMaxVideoSize(1920, 1080)
            }
            setParameters(paramsBuilder.build())
        }
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 400, 800)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(audioAttrs, atmosPassthrough)
            .build().apply {
                setMediaItem(MediaItem.fromUri(resolvedUrl))
                prepare()
                if (savedPos > 5000L) seekTo(savedPos)
                playWhenReady = true
            }
    }

    var isPlaying by remember { mutableStateOf(true) }
    var posMs by remember { mutableStateOf(0L) }
    var durMs by remember { mutableStateOf(0L) }
    var activeVideoRes by remember { mutableStateOf("") }
    var hudVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableStateOf(System.currentTimeMillis()) }
    var barFocused by remember { mutableStateOf(false) }
    val pauseFocusRequester = remember { FocusRequester() }

    LaunchedEffect(hudVisible) {
        if (hudVisible) {
            delay(60)
            runCatching { pauseFocusRequester.requestFocus() }
        }
    }

    // Le bouton Retour de la télécommande ferme immédiatement Cinevo TV.
    BackHandler {
        activity?.finish()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0) {
                    activeVideoRes = "${videoSize.height}p"
                }
            }
        }
        player.addListener(listener)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null && hdrAuto && displayInfo.hasHdr) {
            activity.window.colorMode = ActivityInfo.COLOR_MODE_HDR
        }
        onDispose {
            sp.edit().putLong("pos_${item.id}", player.currentPosition.coerceAtLeast(0L)).apply()
            player.removeListener(listener)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                activity.window.colorMode = ActivityInfo.COLOR_MODE_DEFAULT
            }
            player.release()
        }
    }

    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            posMs = player.currentPosition.coerceAtLeast(0L)
            durMs = player.duration.coerceAtLeast(0L)
            if (isPlaying && System.currentTimeMillis() - lastInteraction > 4000L && !barFocused) {
                hudVisible = false
            }
            delay(350)
        }
    }

    fun fmt(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    lastInteraction = System.currentTimeMillis()
                    when (ev.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> {
                            if (player.isPlaying) player.pause() else player.play()
                            hudVisible = true
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                            player.pause()
                            hudVisible = true
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY -> {
                            player.play()
                            hudVisible = true
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            if (!hudVisible) {
                                if (player.isPlaying) player.pause() else player.play()
                                hudVisible = true
                                return@onPreviewKeyEvent true
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (!hudVisible) {
                                hudVisible = true
                                return@onPreviewKeyEvent true
                            }
                        }
                    }
                    if (!hudVisible) {
                        hudVisible = true
                    }
                }
                false
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    // Garde aussi l'écran actif pendant la lecture vidéo.
                    keepScreenOn = true
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        AnimatedVisibility(
            visible = hudVisible || !isPlaying,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(250)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Barre haute Netflix (Retour + Titre + vraie résolution piste)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(CinevoBg.copy(alpha = 0.88f), Color.Transparent)))
                        .padding(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Button(
                            onClick = onBack,
                            colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.16f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)
                        ) { Text("← Retour") }
                        Text(item.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Barre basse Netflix avec barre rouge interactive (scrubbing télécommande)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, CinevoBg.copy(alpha = 0.96f))))
                        .padding(horizontal = 32.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    val pct = if (durMs > 0) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f
                    // Barre de progression rouge interactive au D-Pad
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(24.dp)
                            .onFocusChanged { barFocused = it.isFocused }
                            .focusable()
                            .onPreviewKeyEvent { ev ->
                                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                                    lastInteraction = System.currentTimeMillis()
                                    when (ev.nativeKeyEvent.keyCode) {
                                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            player.seekTo((player.currentPosition + 15_000L).coerceAtMost(durMs.coerceAtLeast(0L)))
                                            return@onPreviewKeyEvent true
                                        }
                                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            player.seekTo((player.currentPosition - 15_000L).coerceAtLeast(0L))
                                            return@onPreviewKeyEvent true
                                        }
                                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                                            if (player.isPlaying) player.pause() else player.play()
                                            return@onPreviewKeyEvent true
                                        }
                                    }
                                }
                                false
                            },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (barFocused) 9.dp else 5.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color.White.copy(alpha = 0.25f))
                        ) {
                            Box(modifier = Modifier.fillMaxWidth(pct).fillMaxHeight().background(CinevoCrimson))
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = { lastInteraction = System.currentTimeMillis(); if (player.isPlaying) player.pause() else player.play() },
                                colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                                modifier = Modifier.focusRequester(pauseFocusRequester)
                            ) { Text(if (isPlaying) "❚❚ Pause" else "▶ Lecture") }
                            Button(
                                onClick = { lastInteraction = System.currentTimeMillis(); player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L)) },
                                colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)
                            ) { Text("-10s") }
                            Button(
                                onClick = { lastInteraction = System.currentTimeMillis(); player.seekTo(player.currentPosition + 10_000L) },
                                colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)
                            ) { Text("+10s") }
                            Text("${fmt(posMs)} / ${fmt(durMs)}", color = CinevoMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = if (isUltraPlan) "OFFRE ULTRA • 4K HDR" else "OFFRE PREMIUM • 1080P",
                            color = if (isUltraPlan) CinevoGold else CinevoMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun TvMaintenanceScreen(
    title: String,
    message: String,
    updating: Boolean,
    updateStatus: String?,
    onUpdate: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(colors = listOf(Color(0xFF2A0B13), CinevoBg))),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 860.dp)
                .fillMaxWidth()
                .padding(horizontal = 36.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(17.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_cinevo_logo),
                contentDescription = "Logo Cinevo TV",
                modifier = Modifier.size(82.dp).clip(RoundedCornerShape(22.dp))
            )
            Text(
                text = "UNE ÉQUIPE INTERVIENT",
                color = Color(0xFFE98A91),
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 3.sp
            )
            Text(
                text = title,
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
            Text(
                text = message,
                color = CinevoMuted,
                fontSize = 17.sp,
                lineHeight = 24.sp,
                textAlign = TextAlign.Center
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(CinevoCrimson))
                Text(
                    text = "INTERVENTION EN COURS",
                    color = Color(0xFFD7D2DC),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
            }
            Text(
                text = "VERSION INSTALLÉE : ${BuildConfig.VERSION_NAME} • CODE ${BuildConfig.VERSION_CODE}",
                color = CinevoMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onUpdate,
                enabled = !updating,
                colors = ButtonDefaults.colors(
                    containerColor = CinevoCrimson,
                    focusedContainerColor = Color.White,
                    contentColor = Color.White,
                    focusedContentColor = CinevoBg,
                    disabledContainerColor = CinevoCrimson.copy(alpha = 0.55f),
                    disabledContentColor = Color.White.copy(alpha = 0.75f)
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.wrapContentWidth().height(40.dp)
            ) {
                Text(
                    text = if (updating) "DIAGNOSTIC EN COURS…" else "VÉRIFIER / METTRE À JOUR",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.35.sp,
                    maxLines = 1
                )
            }
            if (updateStatus != null) {
                Text(
                    text = updateStatus,
                    color = CinevoGold,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
