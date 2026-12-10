package fr.cinevo.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.webkit.WebChromeClient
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.focus.FocusRequester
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
import androidx.compose.ui.text.font.FontWeight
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

enum class TvTab { SEARCH, HOME, SERIES, FILMS, MY_CINEVO }
enum class MyCinevoSection { OVERVIEW, PROFILE, SUBSCRIPTION, SETTINGS }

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
                    avatarId = prefs.getString("avatarId", "avatar-m1") ?: "avatar-m1"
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
    var myCinevoSection by remember { mutableStateOf(MyCinevoSection.OVERVIEW) }
    var favorites by remember {
        mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet())
    }
    var parentalLimit by remember { mutableStateOf(prefs.getString("parentalLimit", "18+") ?: "18+") }
    var detailItem by remember { mutableStateOf<TvCatalogItem?>(null) }
    var playingItem by remember { mutableStateOf<TvCatalogItem?>(null) }
    var trailerUrl by remember { mutableStateOf<String?>(null) }
    val topNavFocusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    fun saveSession(s: TvUserSession?, openPicker: Boolean = false) {
        session = s
        prefs.edit().apply {
            if (s == null) {
                remove("email")
                remove("name")
                remove("plan")
                remove("isUltra")
                remove("accessToken")
                activeProfile = null
                showProfilePicker = false
            } else {
                putString("email", s.email)
                putString("name", s.name)
                putString("plan", s.plan)
                putBoolean("isUltra", s.isUltra)
                putString("accessToken", s.accessToken)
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

    LaunchedEffect(Unit) {
        val current = session
        if (current != null) {
            if (activeProfile == null) activeProfile = profiles.firstOrNull()
            launch {
                val livePlan = SupabaseClient.fetchMemberPlan(current.email)
                if (livePlan != null && livePlan != current.plan) {
                    saveSession(current.copy(plan = livePlan, isUltra = livePlan == "ultra"))
                }
                if ((livePlan ?: current.plan) == "ultra") {
                    catalog = SupabaseClient.fetchCatalog()
                }
            }
        }
        delay(1900)
        showIntro = false
        if (session != null && session!!.isTvAllowed && activeProfile == null) {
            showProfilePicker = true
        }
    }

    // Synchronisation temps réel avec le site web / Supabase toutes les 15s
    LaunchedEffect(session?.email) {
        val email = session?.email ?: return@LaunchedEffect
        while (true) {
            delay(15_000)
            val livePlan = SupabaseClient.fetchMemberPlan(email)
            val current = session
            if (livePlan != null && current != null && livePlan != current.plan) {
                saveSession(current.copy(plan = livePlan, isUltra = livePlan == "ultra"))
            }
            if ((livePlan ?: current?.plan) in listOf("premium", "ultra")) {
                val fresh = SupabaseClient.fetchCatalog()
                if (fresh.isNotEmpty()) catalog = fresh
            }
        }
    }

    // Filtrage contrôle parental
    val filteredCatalog = remember(catalog, parentalLimit) {
        val maxAge = when (parentalLimit) {
            "Tout public" -> 0
            "12+" -> 12
            "16+" -> 16
            else -> 99
        }
        catalog.filter { item ->
            val itemAge = item.rating.filter { it.isDigit() }.toIntOrNull() ?: 0
            itemAge <= maxAge
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(CinevoBg)) {
        when {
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
                            val live = SupabaseClient.fetchMemberPlan(session!!.email)
                            if (live != null) {
                                saveSession(session!!.copy(plan = live, isUltra = live == "ultra"), openPicker = live == "ultra")
                                if (live == "ultra") catalog = SupabaseClient.fetchCatalog()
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
            trailerUrl != null -> {
                BackHandler { trailerUrl = null }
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
                BackHandler { detailItem = null }
                TvDetailsScreen(
                    item = detailItem!!,
                    isFav = favorites.contains(detailItem!!.id),
                    onToggleFav = { id ->
                        val next = if (favorites.contains(id)) favorites - id else favorites + id
                        favorites = next
                        prefs.edit().putStringSet("favorites", next).apply()
                    },
                    onPlay = { playingItem = detailItem },
                    onWatchTrailer = {
                        scope.launch {
                            val tUrl = detailItem!!.trailerUrl.ifBlank {
                                SupabaseClient.findTmdbTrailerEmbed(detailItem!!.title, detailItem!!.type) ?: ""
                            }
                            if (tUrl.isNotBlank()) trailerUrl = tUrl
                        }
                    },
                    onBack = { detailItem = null }
                )
            }
            else -> {
                // Raccourci officiel Netflix 2025/2026 : Back remonte le focus sur la barre du haut
                BackHandler(enabled = activeTab != TvTab.HOME) {
                    activeTab = TvTab.HOME
                    runCatching { topNavFocusRequester.requestFocus() }
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        TvMainContent(
                            tab = activeTab,
                            myCinevoSection = myCinevoSection,
                            onChangeMyCinevoSection = { myCinevoSection = it },
                            session = session!!,
                            activeProfile = activeProfile ?: profiles.first(),
                            displayInfo = displayInfo,
                            catalog = filteredCatalog,
                            favorites = favorites,
                            parentalLimit = parentalLimit,
                            onChangeParentalLimit = { next ->
                                parentalLimit = next
                                prefs.edit().putString("parentalLimit", next).apply()
                            },
                            onToggleFav = { id ->
                                val next = if (favorites.contains(id)) favorites - id else favorites + id
                                favorites = next
                                prefs.edit().putStringSet("favorites", next).apply()
                            },
                            onOpenDetails = { detailItem = it },
                            onPlayDirect = { playingItem = it },
                            onSwitchProfile = { showProfilePicker = true },
                            onRefreshCatalog = {
                                scope.launch { catalog = SupabaseClient.fetchCatalog() }
                            },
                            onRefreshSessionPlan = {
                                scope.launch {
                                    val live = SupabaseClient.fetchMemberPlan(session!!.email)
                                    if (live != null) {
                                        saveSession(session!!.copy(plan = live, isUltra = live == "ultra"))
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
                        onSelectTab = { tab ->
                            activeTab = tab
                            if (tab == TvTab.MY_CINEVO) myCinevoSection = MyCinevoSection.OVERVIEW
                        },
                        onOpenSettingsShortcut = {
                            activeTab = TvTab.MY_CINEVO
                            myCinevoSection = MyCinevoSection.SETTINGS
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
                        text = if (codeRegistered) "En attente de validation sur votre téléphone/PC…" else "Table cinevo_tv_codes prête dès création sur Supabase",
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
fun TvProfilePickerScreen(
    profiles: List<TvProfile>,
    onSelectProfile: (TvProfile) -> Unit,
    onAddProfile: (String, String) -> Unit
) {
    var adding by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newAvatar by remember { mutableStateOf("avatar-m2") }

    Box(modifier = Modifier.fillMaxSize().background(CinevoBg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(28.dp)) {
            Text("Qui regarde Cinevo TV+ ?", color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
            if (!adding) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    items(profiles) { prof ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Card(
                                onClick = { onSelectProfile(prof) },
                                colors = CardDefaults.colors(containerColor = CinevoSurface, focusedContainerColor = CinevoSurface),
                                shape = CardDefaults.shape(RoundedCornerShape(14.dp)),
                                border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White))),
                                modifier = Modifier.size(136.dp)
                            ) {
                                AsyncImage(
                                    model = SupabaseClient.avatarUrlFor(prof.avatarId),
                                    contentDescription = prof.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Text(prof.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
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
                                    modifier = Modifier.size(136.dp)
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
    onSelectTab: (TvTab) -> Unit,
    onOpenSettingsShortcut: () -> Unit
) {
    val navItems = listOf(
        Triple(TvTab.SEARCH, "search", "Rechercher"),
        Triple(TvTab.HOME, "home", "Accueil"),
        Triple(TvTab.SERIES, "series", "Séries"),
        Triple(TvTab.FILMS, "films", "Films")
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.88f), Color.Black.copy(alpha = 0.45f), Color.Transparent)))
            .padding(horizontal = 36.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("CINEVO", color = CinevoCrimson, fontSize = 24.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp, maxLines = 1)
            Text("TV+", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.width(18.dp))
            navItems.forEach { (tab, icon, label) ->
                val selected = activeTab == tab
                Button(
                    onClick = { onSelectTab(tab) },
                    colors = ButtonDefaults.colors(
                        containerColor = Color.Transparent,
                        focusedContainerColor = Color.White.copy(alpha = 0.18f),
                        contentColor = if (selected) Color.White else Color.White.copy(alpha = 0.68f),
                        focusedContentColor = Color.White
                    ),
                    modifier = if (tab == TvTab.HOME) Modifier.focusRequester(focusRequester) else Modifier
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TvTopIcon(kind = icon, color = LocalContentColor.current, modifier = Modifier.size(16.dp))
                            Text(label, fontSize = 14.sp, fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium, maxLines = 1)
                        }
                        Box(
                            modifier = Modifier
                                .width(26.dp)
                                .height(2.5.dp)
                                .background(if (selected) CinevoCrimson else Color.Transparent, RoundedCornerShape(2.dp))
                        )
                    }
                }
            }
            val mySelected = activeTab == TvTab.MY_CINEVO
            Button(
                onClick = { onSelectTab(TvTab.MY_CINEVO) },
                colors = ButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    focusedContainerColor = Color.White.copy(alpha = 0.18f),
                    contentColor = if (mySelected) Color.White else Color.White.copy(alpha = 0.68f),
                    focusedContentColor = Color.White
                )
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AsyncImage(
                            model = SupabaseClient.avatarUrlFor(activeProfile.avatarId),
                            contentDescription = activeProfile.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(18.dp).clip(CircleShape)
                        )
                        Text("Mon Cinevo", fontSize = 14.sp, fontWeight = if (mySelected) FontWeight.ExtraBold else FontWeight.Medium, maxLines = 1)
                    }
                    Box(
                        modifier = Modifier
                            .width(26.dp)
                            .height(2.5.dp)
                            .background(if (mySelected) CinevoCrimson else Color.Transparent, RoundedCornerShape(2.dp))
                    )
                }
            }
        }
        Button(
            onClick = onOpenSettingsShortcut,
            colors = ButtonDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.White.copy(alpha = 0.18f), contentColor = Color.White.copy(alpha = 0.8f), focusedContentColor = Color.White)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TvTopIcon(kind = "settings", color = LocalContentColor.current, modifier = Modifier.size(18.dp))
                Text("Paramètres", fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
fun TvMainContent(
    tab: TvTab,
    myCinevoSection: MyCinevoSection,
    onChangeMyCinevoSection: (MyCinevoSection) -> Unit,
    session: TvUserSession,
    activeProfile: TvProfile,
    displayInfo: TvDisplayInfo,
    catalog: List<TvCatalogItem>,
    favorites: Set<String>,
    parentalLimit: String,
    onChangeParentalLimit: (String) -> Unit,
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
        TvTab.MY_CINEVO -> {
            Box(modifier = Modifier.fillMaxSize().padding(top = 68.dp)) {
                TvMyCinevoHub(
                    section = myCinevoSection,
                    onSelectSection = onChangeMyCinevoSection,
                    session = session,
                    activeProfile = activeProfile,
                    displayInfo = displayInfo,
                    catalog = catalog,
                    favorites = favorites,
                    parentalLimit = parentalLimit,
                    onChangeParentalLimit = onChangeParentalLimit,
                    onOpenDetails = onOpenDetails,
                    onSwitchProfile = onSwitchProfile,
                    onRefreshCatalog = onRefreshCatalog,
                    onRefreshSessionPlan = onRefreshSessionPlan,
                    onUpdateSession = onUpdateSession,
                    onLogout = onLogout
                )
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
                        modifier = Modifier.width(500.dp)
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
            var previewItem by remember(tab, visible) { mutableStateOf(visible.firstOrNull() ?: catalog.firstOrNull()) }
            val hero = previewItem ?: visible.firstOrNull()
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                if (hero != null) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(365.dp)
                                .background(CinevoBg)
                        ) {
                            AsyncImage(
                                model = hero.backdropUrl,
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
                                modifier = Modifier.align(Alignment.BottomStart).padding(start = 40.dp, end = 40.dp, bottom = 24.dp).widthIn(max = 580.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("${hero.platform.uppercase()} • ${hero.year} • ${hero.duration} • ${hero.quality}", color = CinevoCrimson, fontSize = 13.sp, fontWeight = FontWeight.Black)
                                Text(hero.title, color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black)
                                Text(hero.synopsis, color = Color(0xFFDCD8E6), fontSize = 14.sp, maxLines = 2)
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(
                                        onClick = { onPlayDirect(hero) },
                                        colors = ButtonDefaults.colors(containerColor = Color.White, focusedContainerColor = CinevoCrimson, contentColor = Color.Black, focusedContentColor = Color.White)
                                    ) { Text("▶ Lecture", fontWeight = FontWeight.Bold) }
                                    Button(
                                        onClick = { onOpenDetails(hero) },
                                        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.22f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = Color.Black)
                                    ) { Text("Plus d'infos", fontWeight = FontWeight.SemiBold) }
                                    Button(
                                        onClick = { onToggleFav(hero.id) },
                                        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.16f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = Color.Black)
                                    ) { Text(if (favorites.contains(hero.id)) "✓ Ma Liste" else "+ Ma Liste") }
                                }
                            }
                        }
                    }
                }
                if (tab == TvTab.HOME && catalog.isNotEmpty()) {
                    item { Box(Modifier.padding(horizontal = 40.dp)) { TvCatalogRow("Tendances sur Cinevo TV+", catalog, onFocusItem = { previewItem = it }, onOpenDetails = onOpenDetails) } }
                }
                if (tab != TvTab.SERIES && films.isNotEmpty()) {
                    item { Box(Modifier.padding(horizontal = 40.dp)) { TvCatalogRow("Films", films, onFocusItem = { previewItem = it }, onOpenDetails = onOpenDetails) } }
                }
                if (tab != TvTab.FILMS && series.isNotEmpty()) {
                    item { Box(Modifier.padding(horizontal = 40.dp)) { TvCatalogRow("Séries", series, onFocusItem = { previewItem = it }, onOpenDetails = onOpenDetails) } }
                }
            }
        }
    }
}

@Composable
fun TvMyCinevoHub(
    section: MyCinevoSection,
    onSelectSection: (MyCinevoSection) -> Unit,
    session: TvUserSession,
    activeProfile: TvProfile,
    displayInfo: TvDisplayInfo,
    catalog: List<TvCatalogItem>,
    favorites: Set<String>,
    parentalLimit: String,
    onChangeParentalLimit: (String) -> Unit,
    onOpenDetails: (TvCatalogItem) -> Unit,
    onSwitchProfile: () -> Unit,
    onRefreshCatalog: () -> Unit,
    onRefreshSessionPlan: () -> Unit,
    onUpdateSession: (TvUserSession) -> Unit,
    onLogout: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // Sous-menu Mon Cinevo (navigation horizontale fluide)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(
                MyCinevoSection.OVERVIEW to "Ma Liste & Reprise",
                MyCinevoSection.PROFILE to "Profil & Avatars",
                MyCinevoSection.SUBSCRIPTION to "Mon Abonnement",
                MyCinevoSection.SETTINGS to "Paramètres & Aide"
            ).forEach { (sec, label) ->
                val sel = section == sec
                Button(
                    onClick = { onSelectSection(sec) },
                    colors = ButtonDefaults.colors(
                        containerColor = if (sel) CinevoCrimson else Color.White.copy(alpha = 0.12f),
                        focusedContainerColor = Color.White,
                        contentColor = Color.White,
                        focusedContentColor = CinevoBg
                    )
                ) { Text(label, fontSize = 13.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.SemiBold) }
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onSwitchProfile,
                colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
            ) { Text("Changer de profil", fontSize = 13.sp) }
            Button(
                onClick = onLogout,
                colors = ButtonDefaults.colors(containerColor = Color(0xFF32141C), focusedContainerColor = CinevoCrimson, contentColor = Color(0xFFFF98A6), focusedContentColor = Color.White)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvTopIcon(kind = "power", color = LocalContentColor.current, modifier = Modifier.size(16.dp))
                    Text("Déconnexion", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        when (section) {
            MyCinevoSection.OVERVIEW -> {
                val ctx = LocalContext.current
                val sp = remember { ctx.getSharedPreferences("cinevo_tv_prefs", Context.MODE_PRIVATE) }
                val favItems = catalog.filter { favorites.contains(it.id) }
                val resumeItems = catalog.filter { sp.getLong("pos_${it.id}", 0L) > 5000L }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    if (resumeItems.isNotEmpty()) {
                        item { TvCatalogRow("Reprendre la lecture (${resumeItems.size})", resumeItems, onFocusItem = {}, onOpenDetails = onOpenDetails) }
                    }
                    item { TvCatalogRow("Ma Liste (${favItems.size})", favItems, onFocusItem = {}, onOpenDetails = onOpenDetails) }
                }
            }
            MyCinevoSection.PROFILE -> TvProfileScreen(session = session.copy(name = activeProfile.name, avatarId = activeProfile.avatarId), onUpdateSession = onUpdateSession)
            MyCinevoSection.SUBSCRIPTION -> TvSubscriptionScreen(session = session, onRefreshStatus = onRefreshSessionPlan)
            MyCinevoSection.SETTINGS -> TvSettingsScreen(
                session = session,
                displayInfo = displayInfo,
                parentalLimit = parentalLimit,
                onChangeParentalLimit = onChangeParentalLimit,
                onRefreshCatalog = onRefreshCatalog
            )
        }
    }
}

@Composable
fun TvProfileScreen(session: TvUserSession, onUpdateSession: (TvUserSession) -> Unit) {
    var editName by remember(session.name) { mutableStateOf(session.name) }
    var editEmail by remember(session.email) { mutableStateOf(session.email) }
    var editPass by remember { mutableStateOf("") }
    var selectedAvatar by remember(session.avatarId) { mutableStateOf(session.avatarId) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("Connecté à Offre Ultra • 5 écrans & 5 profils simultanés", color = CinevoGold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CinevoSurface, RoundedCornerShape(16.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Avatar du profil (synchronisé avec le site web)", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(SupabaseClient.websiteAvatars) { (id, url) ->
                        val isSelected = selectedAvatar == id
                        Card(
                            onClick = {
                                selectedAvatar = id
                                onUpdateSession(session.copy(avatarId = id))
                            },
                            colors = CardDefaults.colors(containerColor = CinevoBg, focusedContainerColor = CinevoBg),
                            border = CardDefaults.border(
                                border = if (isSelected) Border(BorderStroke(3.dp, CinevoCrimson)) else Border.None,
                                focusedBorder = Border(BorderStroke(3.dp, Color.White))
                            ),
                            shape = CardDefaults.shape(CircleShape),
                            modifier = Modifier.size(68.dp)
                        ) {
                            AsyncImage(model = url, contentDescription = id, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    OutlinedTextField(value = editName, onValueChange = { editName = it }, label = { Text("Nom", color = Color(0xFFFF7A85)) }, singleLine = true, colors = cinevoFieldColors(), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = editEmail, onValueChange = { editEmail = it }, label = { Text("Adresse e-mail", color = Color(0xFFFF7A85)) }, singleLine = true, colors = cinevoFieldColors(), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = editPass, onValueChange = { editPass = it }, label = { Text("Nouveau mot de passe", color = Color(0xFFFF7A85)) }, visualTransformation = PasswordVisualTransformation(), singleLine = true, colors = cinevoFieldColors(), modifier = Modifier.weight(1f))
                }
                if (statusMsg != null) {
                    Text(statusMsg!!, color = if (isError) Color(0xFFFF8596) else CinevoGreen, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = {
                        saving = true; statusMsg = null
                        scope.launch {
                            val res = SupabaseClient.updateAccountProfile(session.copy(avatarId = selectedAvatar), editName, editEmail, editPass)
                            saving = false
                            res.onSuccess {
                                onUpdateSession(it)
                                editPass = ""
                                isError = false
                                statusMsg = "Profil et identifiants enregistrés."
                            }.onFailure {
                                isError = true
                                statusMsg = it.message ?: "Erreur lors de la mise à jour."
                            }
                        }
                    },
                    enabled = !saving,
                    colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                ) { Text(if (saving) "Enregistrement..." else "Enregistrer les modifications", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
fun TvSubscriptionScreen(session: TvUserSession, onRefreshStatus: () -> Unit) {
    var refreshedMsg by remember { mutableStateOf<String?>(null) }
    val qrManageUrl = "https://api.qrserver.com/v1/create-qr-code/?size=200x200&bgcolor=FFFFFF&color=070608&data=" +
        URLEncoder.encode("https://gamblingshield.github.io/cinevo/#abonnement", "UTF-8")

    LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                // Carte active façon Netflix Compte
                Column(
                    modifier = Modifier
                        .weight(1.4f)
                        .background(CinevoSurface, RoundedCornerShape(16.dp))
                        .border(2.dp, CinevoGold, RoundedCornerShape(16.dp))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val isUltraPlan = session.plan.equals("ultra", ignoreCase = true)
                    Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            if (isUltraPlan) "OFFRE ULTRA — 16,99 € / MOIS" else "OFFRE PREMIUM — 9,99 € / MOIS",
                            color = if (isUltraPlan) CinevoGold else CinevoCrimson,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text("ACTIF", color = CinevoBg, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.background(CinevoGreen, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
                    }
                    Text("Compte : ${session.email} • Connecté à Offre ${if (isUltraPlan) "Ultra" else "Premium"}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    val features = if (isUltraPlan) {
                        listOf(
                            "Application Cinevo TV+ & Site Web inclus",
                            "Qualité maximale 4K UHD (2160p)",
                            "Dolby Vision, HDR10+, HDR & Dolby Atmos : ✓ Inclus",
                            "5 écrans simultanés • Zéro publicité"
                        )
                    } else {
                        listOf(
                            "Application Cinevo TV+ & Site Web inclus",
                            "Qualité maximale : 1080p Full HD uniquement",
                            "Dolby Vision, HDR10+ & Dolby Atmos : — (réservé Ultra)",
                            "3 écrans simultanés • Zéro publicité"
                        )
                    }
                    features.forEach { feat -> Text("• $feat", color = Color(0xFFDCD8E6), fontSize = 13.sp) }
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = {
                            onRefreshStatus()
                            refreshedMsg = "Statut vérifié en direct avec Supabase ✓"
                        },
                        colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                    ) { Text("Actualiser mon statut d'abonnement", fontWeight = FontWeight.Bold) }
                    if (refreshedMsg != null) {
                        Text(refreshedMsg!!, color = CinevoGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Carte QR Code pour gérer l'abonnement sur le Web (standard Netflix/Disney+ TV)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(CinevoSurface, RoundedCornerShape(16.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Gérer sur le site web", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("Pour passer à Standard (0 €), Premium (9,99 €) ou Ultra (16,99 €), scannez ce QR Code :", color = CinevoMuted, fontSize = 12.sp)
                    AsyncImage(
                        model = qrManageUrl,
                        contentDescription = "QR Code Gestion Abonnement",
                        modifier = Modifier.size(134.dp).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(6.dp)
                    )
                    Text("gamblingshield.github.io/cinevo", color = CinevoGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun TvSettingsScreen(
    session: TvUserSession,
    displayInfo: TvDisplayInfo,
    parentalLimit: String,
    onChangeParentalLimit: (String) -> Unit,
    onRefreshCatalog: () -> Unit
) {
    val ctx = LocalContext.current
    val sp = remember { ctx.getSharedPreferences("cinevo_tv_prefs", Context.MODE_PRIVATE) }
    var defQuality by remember { mutableStateOf(sp.getString("defQuality", "Auto (4K HDR)") ?: "Auto (4K HDR)") }
    var hdrAuto by remember { mutableStateOf(sp.getBoolean("hdrAuto", true)) }
    var atmosPassthrough by remember { mutableStateOf(sp.getBoolean("atmosPassthrough", true)) }
    var autoPlayNext by remember { mutableStateOf(sp.getBoolean("autoPlayNext", true)) }
    var subtitlesOn by remember { mutableStateOf(sp.getBoolean("subtitlesOn", false)) }
    var networkResult by remember { mutableStateOf<String?>(null) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(CinevoSurface, RoundedCornerShape(16.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("DIAGNOSTIC TV & RÉSEAU (FAÇON NETFLIX)", color = CinevoCrimson, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
                    SettingInfoRow("Téléviseur", "${displayInfo.deviceBrandModel} • ${displayInfo.androidVersion}")
                    SettingInfoRow("Dalle & Fréquence", "${displayInfo.resolutionLabel} • ${displayInfo.refreshRateHz} Hz")
                    SettingInfoRow("Formats HDR détectés", if (displayInfo.hasHdr) displayInfo.supportedHdrFormats.joinToString(" • ") else "SDR")
                    SettingInfoRow("Audio détecté", displayInfo.supportedAudioFormats.joinToString(" • "))
                    SettingInfoRow("Décodeurs matériels", if (displayInfo.hardwareCodecs.isNotEmpty()) displayInfo.hardwareCodecs.joinToString(" • ") else "Standard")
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                networkResult = "Test en cours…"
                                scope.launch {
                                    val (ok, ms) = SupabaseClient.measureNetworkStatus()
                                    networkResult = if (ok) "Connexion OK • Latence ${ms} ms (Prêt 4K HDR)" else "Erreur réseau (${ms} ms)"
                                }
                            },
                            colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                        ) { Text("Vérifier votre réseau", fontSize = 12.sp) }
                        Button(
                            onClick = {
                                Coil.imageLoader(ctx).memoryCache?.clear()
                                actionFeedback = "Cache vidé et catalogue actualisé ✓"
                                onRefreshCatalog()
                            },
                            colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                        ) { Text("Vider cache & Actualiser", fontSize = 12.sp) }
                    }
                    if (networkResult != null) Text(networkResult!!, color = CinevoGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    if (actionFeedback != null) Text(actionFeedback!!, color = CinevoGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(CinevoSurface, RoundedCornerShape(16.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("LECTURE & CONTRÔLE PARENTAL", color = CinevoGold, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp)
                    Text("Qualité vidéo par défaut", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Auto (4K HDR)", "1080p", "720p").forEach { q ->
                            val act = defQuality == q
                            Button(
                                onClick = { defQuality = q; sp.edit().putString("defQuality", q).apply() },
                                colors = ButtonDefaults.colors(containerColor = if (act) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                            ) { Text(q, fontSize = 12.sp) }
                        }
                    }
                    Text("Contrôle parental (Âge max)", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Tout public", "12+", "16+", "18+").forEach { age ->
                            val act = parentalLimit == age
                            Button(
                                onClick = { onChangeParentalLimit(age) },
                                colors = ButtonDefaults.colors(containerColor = if (act) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                            ) { Text(age, fontSize = 12.sp) }
                        }
                    }
                    Button(
                        onClick = { hdrAuto = !hdrAuto; sp.edit().putBoolean("hdrAuto", hdrAuto).apply() },
                        colors = ButtonDefaults.colors(containerColor = if (hdrAuto) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("HDR10+ / Dolby Vision Auto : ${if (hdrAuto) "Activé" else "Désactivé"}", fontSize = 12.sp) }
                    Button(
                        onClick = { atmosPassthrough = !atmosPassthrough; sp.edit().putBoolean("atmosPassthrough", atmosPassthrough).apply() },
                        colors = ButtonDefaults.colors(containerColor = if (atmosPassthrough) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Dolby Atmos Passthrough : ${if (atmosPassthrough) "Activé" else "Désactivé"}", fontSize = 12.sp) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { autoPlayNext = !autoPlayNext; sp.edit().putBoolean("autoPlayNext", autoPlayNext).apply() },
                            colors = ButtonDefaults.colors(containerColor = if (autoPlayNext) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                            modifier = Modifier.weight(1f)
                        ) { Text("Auto : ${if (autoPlayNext) "ON" else "OFF"}", fontSize = 12.sp) }
                        Button(
                            onClick = { subtitlesOn = !subtitlesOn; sp.edit().putBoolean("subtitlesOn", subtitlesOn).apply() },
                            colors = ButtonDefaults.colors(containerColor = if (subtitlesOn) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                            modifier = Modifier.weight(1f)
                        ) { Text("Sous-titres : ${if (subtitlesOn) "FR" else "OFF"}", fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingInfoRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, color = CinevoMuted, fontSize = 11.sp)
        Text(value, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun TvDetailsScreen(
    item: TvCatalogItem,
    isFav: Boolean,
    onToggleFav: (String) -> Unit,
    onPlay: () -> Unit,
    onWatchTrailer: () -> Unit,
    onBack: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize().background(CinevoBg)) {
        AsyncImage(
            model = item.backdropUrl,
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
                            Text(item.platform.uppercase(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black, modifier = Modifier.background(CinevoCrimson, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
                            Text("${item.year} • ${item.duration} • ${item.rating}", color = CinevoMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(item.title, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Black)
                        Text(item.quality, color = CinevoGold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        if (item.genres.isNotEmpty()) Text("Genres : ${item.genres.joinToString(" • ")}", color = Color(0xFFDAD5E5), fontSize = 13.sp)
                        Text(item.synopsis, color = Color.White, fontSize = 16.sp, lineHeight = 23.sp)
                        Text("Réalisation : ${item.director}", color = CinevoMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        if (item.cast.isNotEmpty()) Text("Distribution : ${item.cast.joinToString(", ")}", color = Color(0xFFDAD5E5), fontSize = 14.sp, lineHeight = 20.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = onPlay, colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)) {
                                Text("▶ Regarder", fontWeight = FontWeight.Bold)
                            }
                            Button(onClick = onWatchTrailer, colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.16f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)) {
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
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webChromeClient = WebChromeClient()
                    webViewClient = WebViewClient()
                    loadUrl(url)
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
        Text("Le compte $email est actuellement en Offre Standard (0 €, 720p avec pub sur site web).", color = Color.White, fontSize = 16.sp)
        Text("Passez à l'Offre Premium (9,99 €/mois, 1080p) ou Ultra (16,99 €/mois, 4K HDR & Atmos) pour débloquer Cinevo TV+.", color = CinevoMuted, fontSize = 14.sp)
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
    onFocusItem: (TvCatalogItem) -> Unit,
    onOpenDetails: (TvCatalogItem) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(items) { item ->
                var isCardFocused by remember { mutableStateOf(false) }
                Card(
                    onClick = { onOpenDetails(item) },
                    colors = CardDefaults.colors(containerColor = CinevoBg, focusedContainerColor = CinevoBg),
                    shape = CardDefaults.shape(shape = RoundedCornerShape(8.dp)),
                    border = CardDefaults.border(focusedBorder = Border(BorderStroke(2.5.dp, Color.White))),
                    modifier = Modifier
                        .width(166.dp)
                        .aspectRatio(2f / 3f)
                        .scale(if (isCardFocused) 1.07f else 1f)
                        .onFocusChanged {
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
        BackHandler { onBack() }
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
                text = "Aucun lien ${if (isUltraPlan) "Offre Ultra (4K)" else "Offre Premium (1080p)"} n'a été configuré pour « ${item.title} ».",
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
        ExoPlayer.Builder(context)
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

    // 1er appui Retour : masque les contrôles sans fermer le lecteur ; 2e appui : quitte
    BackHandler {
        if (hudVisible && isPlaying) {
            hudVisible = false
        } else {
            onBack()
        }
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
            .onPreviewKeyEvent { ev ->
                if (ev.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    lastInteraction = System.currentTimeMillis()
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
                    if (activeVideoRes.isNotEmpty()) {
                        Text("Flux : $activeVideoRes", color = CinevoMuted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
                                colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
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
