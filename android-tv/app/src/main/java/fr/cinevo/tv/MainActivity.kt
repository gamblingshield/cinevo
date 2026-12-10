package fr.cinevo.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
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
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import androidx.tv.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

private val CinevoBg = Color(0xFF070607)
private val CinevoSurface = Color(0xFF141219)
private val CinevoRailBg = Color(0xFF12101A)
private val CinevoCrimson = Color(0xFFE01B24)
private val CinevoMuted = Color(0xFFB5B0C2)
private val CinevoGold = Color(0xFFFFD984)
private val CinevoGreen = Color(0xFF7CE8A6)

enum class TvTab { HOME, SEARCH, FILMS, SERIES, FAVORITES, PROFILE, SUBSCRIPTION, SETTINGS }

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
    var catalog by remember { mutableStateOf<List<TvCatalogItem>>(emptyList()) }
    var activeTab by remember { mutableStateOf(TvTab.HOME) }
    var favorites by remember {
        mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet())
    }
    var detailItem by remember { mutableStateOf<TvCatalogItem?>(null) }
    var playingItem by remember { mutableStateOf<TvCatalogItem?>(null) }
    var trailerUrl by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun saveSession(s: TvUserSession?) {
        session = s
        prefs.edit().apply {
            if (s == null) {
                remove("email")
                remove("name")
                remove("plan")
                remove("isUltra")
                remove("isPremium")
                remove("accessToken")
            } else {
                putString("email", s.email)
                putString("name", s.name)
                putString("plan", s.plan)
                putBoolean("isUltra", s.isUltra)
                putString("accessToken", s.accessToken)
                putString("avatarId", s.avatarId)
            }
        }.apply()
    }

    LaunchedEffect(Unit) {
        val current = session
        if (current != null) {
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
        delay(2000)
        showIntro = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinevoBg)
    ) {
        when {
            showIntro -> TvStreamIntroSplash()
            session == null -> {
                TvLoginScreen { loggedIn ->
                    val withAvatar = loggedIn.copy(avatarId = prefs.getString("avatarId", "avatar-m1") ?: "avatar-m1")
                    saveSession(withAvatar)
                    if (withAvatar.isUltra) {
                        scope.launch { catalog = SupabaseClient.fetchCatalog() }
                    }
                }
            }
            !session!!.isUltra -> {
                TvUltraRequiredScreen(
                    email = session!!.email,
                    plan = session!!.plan,
                    onLogout = { saveSession(null) }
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
                BackHandler { playingItem = null }
                TvExoPlayerScreen(
                    item = playingItem!!,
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
                Row(modifier = Modifier.fillMaxSize()) {
                    TvLeftRail(
                        activeTab = activeTab,
                        onSelectTab = { activeTab = it },
                        onLogout = { saveSession(null) }
                    )
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        TvMainContent(
                            tab = activeTab,
                            session = session!!,
                            displayInfo = displayInfo,
                            catalog = catalog,
                            favorites = favorites,
                            onToggleFav = { id ->
                                val next = if (favorites.contains(id)) favorites - id else favorites + id
                                favorites = next
                                prefs.edit().putStringSet("favorites", next).apply()
                            },
                            onOpenDetails = { detailItem = it },
                            onPlayDirect = { playingItem = it },
                            onUpdateSession = { updated -> saveSession(updated) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TvStreamIntroSplash() {
    val progress = remember { Animatable(0f) }
    val logoAlpha = remember { Animatable(0f) }
    val logoScale = remember { Animatable(0.78f) }

    LaunchedEffect(Unit) {
        launch { progress.animateTo(1f, tween(1800, easing = FastOutSlowInEasing)) }
        delay(350)
        launch { logoAlpha.animateTo(1f, tween(600)) }
        launch { logoScale.animateTo(1.04f, tween(1200, easing = FastOutSlowInEasing)) }
    }

    Box(modifier = Modifier.fillMaxSize().background(CinevoBg), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val p = progress.value
            val rays = 24
            for (i in 0 until rays) {
                val angle = (i * (360f / rays)) * (Math.PI / 180.0)
                val innerR = 40f + p * 160f + (i % 3) * 30f
                val outerR = innerR + 160f + p * 520f
                val start = Offset((cx + cos(angle) * innerR).toFloat(), (cy + sin(angle) * innerR).toFloat())
                val end = Offset((cx + cos(angle) * outerR).toFloat(), (cy + sin(angle) * outerR).toFloat())
                val color = if (i % 2 == 0) CinevoCrimson.copy(alpha = 0.65f * (1f - p * 0.3f)) else Color.White.copy(alpha = 0.25f * (1f - p * 0.3f))
                drawLine(color = color, start = start, end = end, strokeWidth = if (i % 2 == 0) 4f else 2f)
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(CinevoCrimson.copy(alpha = 0.36f * logoAlpha.value), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = 400f
                ),
                radius = 400f,
                center = Offset(cx, cy)
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.scale(logoScale.value).alpha(logoAlpha.value)
        ) {
            Text("CINEVO TV+", color = CinevoCrimson, fontSize = 54.sp, fontWeight = FontWeight.Black, letterSpacing = 6.sp)
            Spacer(Modifier.height(6.dp))
            Text("EXPÉRIENCE ULTRA • 4K HDR & DOLBY ATMOS", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp)
        }
    }
}

@Composable
fun TvLoginScreen(onSuccess: (TvUserSession) -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(CinevoCrimson.copy(alpha = 0.22f), CinevoBg),
                    radius = 900f
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(450.dp)
                .background(CinevoSurface, RoundedCornerShape(18.dp))
                .border(1.dp, CinevoCrimson.copy(alpha = 0.3f), RoundedCornerShape(18.dp))
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("CINEVO TV+", color = CinevoCrimson, fontSize = 32.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
            Text("Connexion Offre Ultra", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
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
                colors = ButtonDefaults.colors(
                    containerColor = CinevoCrimson,
                    focusedContainerColor = Color.White,
                    contentColor = Color.White,
                    focusedContentColor = CinevoBg
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                ) {
                    Text(if (loading) "Connexion..." else "Se connecter", fontWeight = FontWeight.Bold, fontSize = 15.sp)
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
fun TvRailIcon(tab: TvTab?, color: Color, modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.11f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (tab) {
            TvTab.HOME -> {
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.46f)
                    lineTo(w * 0.50f, h * 0.14f)
                    lineTo(w * 0.86f, h * 0.46f)
                    moveTo(w * 0.24f, h * 0.42f)
                    lineTo(w * 0.24f, h * 0.84f)
                    lineTo(w * 0.76f, h * 0.84f)
                    lineTo(w * 0.76f, h * 0.42f)
                }
                drawPath(p, color = color, style = stroke)
            }
            TvTab.SEARCH -> {
                drawCircle(color = color, radius = w * 0.27f, center = Offset(w * 0.42f, h * 0.42f), style = stroke)
                drawLine(color = color, start = Offset(w * 0.62f, h * 0.62f), end = Offset(w * 0.86f, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            TvTab.FILMS -> {
                drawRoundRect(color = color, topLeft = Offset(w * 0.12f, h * 0.18f), size = Size(w * 0.76f, h * 0.64f), cornerRadius = CornerRadius(w * 0.10f), style = stroke)
                val play = Path().apply {
                    moveTo(w * 0.42f, h * 0.35f)
                    lineTo(w * 0.66f, h * 0.50f)
                    lineTo(w * 0.42f, h * 0.65f)
                    close()
                }
                drawPath(play, color = color)
            }
            TvTab.SERIES -> {
                drawRoundRect(color = color, topLeft = Offset(w * 0.12f, h * 0.20f), size = Size(w * 0.76f, h * 0.50f), cornerRadius = CornerRadius(w * 0.08f), style = stroke)
                drawLine(color = color, start = Offset(w * 0.30f, h * 0.82f), end = Offset(w * 0.70f, h * 0.82f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            TvTab.FAVORITES -> {
                val heart = Path().apply {
                    moveTo(w * 0.50f, h * 0.80f)
                    cubicTo(w * 0.14f, h * 0.56f, w * 0.14f, h * 0.24f, w * 0.34f, h * 0.22f)
                    cubicTo(w * 0.44f, h * 0.21f, w * 0.50f, h * 0.30f, w * 0.50f, h * 0.34f)
                    cubicTo(w * 0.50f, h * 0.30f, w * 0.56f, h * 0.21f, w * 0.66f, h * 0.22f)
                    cubicTo(w * 0.86f, h * 0.24f, w * 0.86f, h * 0.56f, w * 0.50f, h * 0.80f)
                }
                drawPath(heart, color = color, style = stroke)
            }
            TvTab.PROFILE -> {
                drawCircle(color = color, radius = w * 0.16f, center = Offset(w * 0.50f, h * 0.32f), style = stroke)
                drawArc(
                    color = color,
                    startAngle = 195f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(w * 0.20f, h * 0.54f),
                    size = Size(w * 0.60f, h * 0.48f),
                    style = stroke
                )
            }
            TvTab.SUBSCRIPTION -> {
                drawRoundRect(color = color, topLeft = Offset(w * 0.10f, h * 0.22f), size = Size(w * 0.80f, h * 0.56f), cornerRadius = CornerRadius(w * 0.10f), style = stroke)
                drawLine(color = color, start = Offset(w * 0.12f, h * 0.42f), end = Offset(w * 0.88f, h * 0.42f), strokeWidth = sw)
                drawLine(color = color, start = Offset(w * 0.24f, h * 0.62f), end = Offset(w * 0.48f, h * 0.62f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            TvTab.SETTINGS -> {
                // Véritable engrenage à 8 dents précis (zéro effet soleil)
                val cx = w * 0.50f
                val cy = h * 0.50f
                val outerR = w * 0.41f
                val innerR = w * 0.30f
                val gear = Path()
                val teeth = 8
                for (i in 0 until teeth) {
                    val baseAngle = i * (2.0 * Math.PI / teeth)
                    val a1 = baseAngle - 0.16
                    val a2 = baseAngle + 0.16
                    val a3 = baseAngle + (Math.PI / teeth) - 0.18
                    val a4 = baseAngle + (Math.PI / teeth) + 0.18
                    val p1x = (cx + cos(a1) * outerR).toFloat()
                    val p1y = (cy + sin(a1) * outerR).toFloat()
                    val p2x = (cx + cos(a2) * outerR).toFloat()
                    val p2y = (cy + sin(a2) * outerR).toFloat()
                    val p3x = (cx + cos(a3) * innerR).toFloat()
                    val p3y = (cy + sin(a3) * innerR).toFloat()
                    val p4x = (cx + cos(a4) * innerR).toFloat()
                    val p4y = (cy + sin(a4) * innerR).toFloat()
                    if (i == 0) gear.moveTo(p1x, p1y) else gear.lineTo(p1x, p1y)
                    gear.lineTo(p2x, p2y)
                    gear.lineTo(p3x, p3y)
                    gear.lineTo(p4x, p4y)
                }
                gear.close()
                drawPath(gear, color = color, style = Stroke(width = w * 0.085f, join = StrokeJoin.Round))
                drawCircle(color = color, radius = w * 0.14f, center = Offset(cx, cy), style = Stroke(width = w * 0.085f))
            }
            null -> {
                // Bouton Power net et symétrique
                drawArc(
                    color = color,
                    startAngle = -52f,
                    sweepAngle = 284f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.20f),
                    size = Size(w * 0.68f, h * 0.68f),
                    style = Stroke(width = w * 0.12f, cap = StrokeCap.Round)
                )
                drawLine(
                    color = color,
                    start = Offset(w * 0.50f, h * 0.12f),
                    end = Offset(w * 0.50f, h * 0.48f),
                    strokeWidth = w * 0.12f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
fun TvLeftRail(activeTab: TvTab, onSelectTab: (TvTab) -> Unit, onLogout: () -> Unit) {
    var railFocused by remember { mutableStateOf(false) }
    val railWidth by animateDpAsState(
        targetValue = if (railFocused) 232.dp else 76.dp,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "railWidth"
    )
    val navItems = listOf(
        TvTab.HOME to "Accueil",
        TvTab.SEARCH to "Rechercher",
        TvTab.FILMS to "Films",
        TvTab.SERIES to "Séries",
        TvTab.FAVORITES to "Favoris",
        TvTab.PROFILE to "Profil",
        TvTab.SUBSCRIPTION to "Abonnement",
        TvTab.SETTINGS to "Paramètres"
    )
    Row(modifier = Modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier
                .width(railWidth)
                .fillMaxHeight()
                .background(CinevoRailBg)
                .onFocusChanged { railFocused = it.hasFocus }
                .padding(vertical = 20.dp, horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
            horizontalAlignment = if (railFocused) Alignment.Start else Alignment.CenterHorizontally
        ) {
            Text(
                text = if (railFocused) "CINEVO TV+" else "C+",
                color = CinevoCrimson,
                fontSize = if (railFocused) 22.sp else 23.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = if (railFocused) 2.sp else 0.sp,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
            )
            navItems.forEach { (tab, label) ->
                val selected = activeTab == tab
                Button(
                    onClick = { onSelectTab(tab) },
                    colors = ButtonDefaults.colors(
                        containerColor = if (selected) CinevoCrimson else Color.White.copy(alpha = 0.12f),
                        focusedContainerColor = Color.White,
                        contentColor = Color(0xFFF3F0FA),
                        focusedContentColor = CinevoBg
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (railFocused) Arrangement.Start else Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TvRailIcon(tab = tab, color = LocalContentColor.current, modifier = Modifier.size(20.dp))
                        if (railFocused) {
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = label,
                                fontSize = 14.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onLogout,
                colors = ButtonDefaults.colors(
                    containerColor = Color(0xFF2B131A),
                    focusedContainerColor = CinevoCrimson,
                    contentColor = Color(0xFFFF98A6),
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (railFocused) Arrangement.Start else Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TvRailIcon(tab = null, color = LocalContentColor.current, modifier = Modifier.size(20.dp))
                    if (railFocused) {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Déconnexion",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.22f)))
    }
}

@Composable
fun TvMainContent(
    tab: TvTab,
    session: TvUserSession,
    displayInfo: TvDisplayInfo,
    catalog: List<TvCatalogItem>,
    favorites: Set<String>,
    onToggleFav: (String) -> Unit,
    onOpenDetails: (TvCatalogItem) -> Unit,
    onPlayDirect: (TvCatalogItem) -> Unit,
    onUpdateSession: (TvUserSession) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val films = catalog.filter { it.type == "film" }
    val series = catalog.filter { it.type == "serie" }

    when (tab) {
        TvTab.PROFILE -> TvProfileScreen(session = session, onUpdateSession = onUpdateSession)
        TvTab.SUBSCRIPTION -> TvSubscriptionScreen(session = session)
        TvTab.SETTINGS -> TvSettingsScreen(session = session, displayInfo = displayInfo)
        TvTab.SEARCH -> {
            val matches = catalog.filter { it.title.contains(searchQuery, ignoreCase = true) }
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(36.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                item {
                    Text("Rechercher", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Titre du film ou de la série...", color = Color(0xFFFF7A85)) },
                        singleLine = true,
                        colors = cinevoFieldColors(),
                        modifier = Modifier.width(460.dp)
                    )
                }
                item { TvCatalogRow("Résultats (${matches.size})", matches, onOpenDetails) }
            }
        }
        TvTab.FAVORITES -> {
            val favItems = catalog.filter { favorites.contains(it.id) }
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(36.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                item { TvCatalogRow("Mes Favoris (${favItems.size})", favItems, onOpenDetails) }
            }
        }
        else -> {
            val visible = when (tab) {
                TvTab.FILMS -> films
                TvTab.SERIES -> series
                else -> catalog
            }
            val hero = visible.firstOrNull() ?: catalog.firstOrNull()
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 32.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                if (hero != null) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(300.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(CinevoSurface)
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
                                    Brush.horizontalGradient(listOf(CinevoBg.copy(alpha = 0.96f), CinevoBg.copy(alpha = 0.55f), Color.Transparent))
                                )
                            )
                            Box(
                                modifier = Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(listOf(Color.Transparent, CinevoBg.copy(alpha = 0.88f)))
                                )
                            )
                            Column(
                                modifier = Modifier.align(Alignment.CenterStart).padding(28.dp).widthIn(max = 540.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("${hero.platform} • ${hero.year} • ${hero.quality}", color = CinevoCrimson, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(hero.title, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                                Text(hero.synopsis, color = CinevoMuted, fontSize = 14.sp, maxLines = 2)
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(
                                        onClick = { onPlayDirect(hero) },
                                        colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                                    ) { Text("▶ Regarder") }
                                    Button(
                                        onClick = { onOpenDetails(hero) },
                                        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.16f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                                    ) { Text("Plus d'infos") }
                                    Button(
                                        onClick = { onToggleFav(hero.id) },
                                        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)
                                    ) {
                                        Text(if (favorites.contains(hero.id)) "Dans vos favoris" else "+ Favoris")
                                    }
                                }
                            }
                        }
                    }
                }
                if (tab == TvTab.HOME && catalog.isNotEmpty()) {
                    item { TvCatalogRow("Tendances sur Cinevo TV+", catalog, onOpenDetails) }
                }
                if (tab != TvTab.SERIES && films.isNotEmpty()) {
                    item { TvCatalogRow("Films", films, onOpenDetails) }
                }
                if (tab != TvTab.FILMS && series.isNotEmpty()) {
                    item { TvCatalogRow("Séries", series, onOpenDetails) }
                }
            }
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

    val planLabel = when (session.plan.lowercase()) {
        "ultra" -> "Connecté à Offre Ultra • 5 écrans simultanés"
        "premium" -> "Connecté à Offre Premium"
        else -> "Connecté à Offre Gratuite"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(36.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Text("Mon Profil", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(4.dp))
            Text(planLabel, color = CinevoGold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CinevoSurface, RoundedCornerShape(16.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                    .padding(24.dp),
                horizontalArrangement = Arrangement.spacedBy(28.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Avatar du profil (synchronisé avec le site)", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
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
                                shape = CardDefaults.shape(RoundedCornerShape(50)),
                                modifier = Modifier.size(72.dp)
                            ) {
                                AsyncImage(
                                    model = url,
                                    contentDescription = id,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(CircleShape)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text("Nom du profil", color = Color(0xFFFF7A85)) },
                        singleLine = true,
                        colors = cinevoFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editEmail,
                        onValueChange = { editEmail = it },
                        label = { Text("Adresse e-mail", color = Color(0xFFFF7A85)) },
                        singleLine = true,
                        colors = cinevoFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editPass,
                        onValueChange = { editPass = it },
                        label = { Text("Nouveau mot de passe (optionnel)", color = Color(0xFFFF7A85)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        colors = cinevoFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (statusMsg != null) {
                        Text(statusMsg!!, color = if (isError) Color(0xFFFF8596) else CinevoGreen, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = {
                            saving = true
                            statusMsg = null
                            scope.launch {
                                val res = SupabaseClient.updateAccountProfile(
                                    session = session.copy(avatarId = selectedAvatar),
                                    newName = editName,
                                    newEmail = editEmail,
                                    newPassword = editPass
                                )
                                saving = false
                                res.onSuccess { updated ->
                                    onUpdateSession(updated)
                                    editPass = ""
                                    isError = false
                                    statusMsg = "Profil et identifiants mis à jour avec succès."
                                }.onFailure { err ->
                                    isError = true
                                    statusMsg = err.message ?: "Erreur lors de la mise à jour."
                                }
                            }
                        },
                        enabled = !saving,
                        colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                    ) {
                        Text(if (saving) "Enregistrement..." else "Enregistrer les modifications", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun TvSubscriptionScreen(session: TvUserSession) {
    val activePlan = session.plan.lowercase()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(36.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Text("Mon Abonnement Cinevo", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Formule active : ${if (activePlan == "ultra") "Offre Ultra (19,99 €/mois) • Accès Cinevo TV+ autorisé" else "Offre $activePlan"}",
                color = CinevoGreen,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                SubscriptionPlanCard(
                    title = "GRATUIT",
                    price = "0 € / mois",
                    isActive = activePlan == "free",
                    accent = CinevoMuted,
                    features = listOf(
                        "Accès au catalogue sur le site web",
                        "Qualité vidéo jusqu'à 1080p Full HD",
                        "Avec publicités avant et pendant la lecture",
                        "1 écran simultané • 1 profil",
                        "Application Cinevo TV+ non incluse"
                    ),
                    modifier = Modifier.weight(1f)
                )
                SubscriptionPlanCard(
                    title = "PREMIUM",
                    price = "14,99 € / mois",
                    isActive = activePlan == "premium",
                    accent = CinevoCrimson,
                    features = listOf(
                        "Accès complet au site web sans publicité",
                        "Qualité 4K Ultra HD & HDR sur navigateur",
                        "Audio stéréo / multicanal web",
                        "3 écrans simultanés • 3 profils",
                        "Résiliable à tout moment sans engagement"
                    ),
                    modifier = Modifier.weight(1f)
                )
                SubscriptionPlanCard(
                    title = "ULTRA",
                    price = "19,99 € / mois",
                    isActive = activePlan == "ultra",
                    accent = CinevoGold,
                    features = listOf(
                        "Accès exclusif App Cinevo TV+ & site web",
                        "Aucune publicité • Avant-premières incluses",
                        "Qualité Cinéma 4K Dolby Vision, HDR10+ & HLG",
                        "Audio Spatial Dolby Atmos natif (Passthrough)",
                        "5 écrans simultanés • 5 profils personnalisés",
                        "Résiliable à tout moment sans engagement"
                    ),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SubscriptionPlanCard(
    title: String,
    price: String,
    isActive: Boolean,
    accent: Color,
    features: List<String>,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(CinevoSurface, RoundedCornerShape(16.dp))
            .border(if (isActive) 2.dp else 1.dp, if (isActive) accent else Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = accent, fontSize = 15.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
            if (isActive) {
                Text("ACTIF", color = CinevoBg, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.background(CinevoGreen, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
            }
        }
        Text(price, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(4.dp))
        features.forEach { feat ->
            Text("• $feat", color = Color(0xFFDCD8E6), fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
fun TvSettingsScreen(session: TvUserSession, displayInfo: TvDisplayInfo) {
    val ctx = LocalContext.current
    val sp = remember { ctx.getSharedPreferences("cinevo_tv_prefs", Context.MODE_PRIVATE) }
    var defQuality by remember { mutableStateOf(sp.getString("defQuality", "Auto (4K HDR)") ?: "Auto (4K HDR)") }
    var hdrAuto by remember { mutableStateOf(sp.getBoolean("hdrAuto", true)) }
    var atmosPassthrough by remember { mutableStateOf(sp.getBoolean("atmosPassthrough", true)) }
    var autoPlayNext by remember { mutableStateOf(sp.getBoolean("autoPlayNext", true)) }
    var subtitlesOn by remember { mutableStateOf(sp.getBoolean("subtitlesOn", false)) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(36.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Text("Paramètres TV & Matériel", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(4.dp))
            Text("Compte : ${session.email} • Connecté à Offre Ultra", color = CinevoMuted, fontSize = 14.sp)
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(CinevoSurface, RoundedCornerShape(16.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("DIAGNOSTIC TÉLÉVISEUR", color = CinevoCrimson, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                    SettingInfoRow("Téléviseur", displayInfo.deviceBrandModel)
                    SettingInfoRow("Système", displayInfo.androidVersion)
                    SettingInfoRow("Dalle & Fréquence", "${displayInfo.resolutionLabel} • ${displayInfo.refreshRateHz} Hz")
                    SettingInfoRow("Formats HDR détectés", if (displayInfo.hasHdr) displayInfo.supportedHdrFormats.joinToString(" • ") else "SDR Standard")
                    SettingInfoRow("Audio détecté", displayInfo.supportedAudioFormats.joinToString(" • "))
                    SettingInfoRow("Décodeurs matériels", if (displayInfo.hardwareCodecs.isNotEmpty()) displayInfo.hardwareCodecs.joinToString(" • ") else "MediaCodec Standard")
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(CinevoSurface, RoundedCornerShape(16.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(16.dp))
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("PRÉFÉRENCES DE LECTURE", color = CinevoGold, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                    Text("Qualité vidéo par défaut", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Auto (4K HDR)", "1080p", "720p").forEach { q ->
                            val act = defQuality == q
                            Button(
                                onClick = { defQuality = q; sp.edit().putString("defQuality", q).apply() },
                                colors = ButtonDefaults.colors(containerColor = if (act) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                            ) { Text(q, fontSize = 12.sp) }
                        }
                    }
                    Button(
                        onClick = { hdrAuto = !hdrAuto; sp.edit().putBoolean("hdrAuto", hdrAuto).apply() },
                        colors = ButtonDefaults.colors(containerColor = if (hdrAuto) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("HDR10+ / Dolby Vision Auto : ${if (hdrAuto) "Activé" else "Désactivé"}", fontSize = 13.sp) }
                    Button(
                        onClick = { atmosPassthrough = !atmosPassthrough; sp.edit().putBoolean("atmosPassthrough", atmosPassthrough).apply() },
                        colors = ButtonDefaults.colors(containerColor = if (atmosPassthrough) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Dolby Atmos Passthrough : ${if (atmosPassthrough) "Activé" else "Désactivé"}", fontSize = 13.sp) }
                    Button(
                        onClick = { autoPlayNext = !autoPlayNext; sp.edit().putBoolean("autoPlayNext", autoPlayNext).apply() },
                        colors = ButtonDefaults.colors(containerColor = if (autoPlayNext) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Lecture automatique : ${if (autoPlayNext) "Activée" else "Désactivée"}", fontSize = 13.sp) }
                    Button(
                        onClick = { subtitlesOn = !subtitlesOn; sp.edit().putBoolean("subtitlesOn", subtitlesOn).apply() },
                        colors = ButtonDefaults.colors(containerColor = if (subtitlesOn) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Sous-titres Français : ${if (subtitlesOn) "Activés" else "Désactivés"}", fontSize = 13.sp) }
                }
            }
        }
    }
}

@Composable
private fun SettingInfoRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = CinevoMuted, fontSize = 12.sp)
        Text(value, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.horizontalGradient(listOf(CinevoBg, CinevoBg.copy(alpha = 0.88f), CinevoBg.copy(alpha = 0.45f)))
            )
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(44.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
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
                        modifier = Modifier
                            .width(230.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(CinevoSurface)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = item.platform.uppercase(),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.background(CinevoCrimson, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                            Text("${item.year} • ${item.duration} • ${item.rating}", color = CinevoMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(item.title, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Black)
                        Text(item.quality, color = CinevoGold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        if (item.genres.isNotEmpty()) {
                            Text("Genres : ${item.genres.joinToString(" • ")}", color = Color(0xFFDAD5E5), fontSize = 13.sp)
                        }
                        Text(item.synopsis, color = Color.White, fontSize = 16.sp, lineHeight = 23.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("Réalisation : ${item.director}", color = CinevoMuted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        if (item.cast.isNotEmpty()) {
                            Text("Distribution : ${item.cast.joinToString(", ")}", color = Color(0xFFDAD5E5), fontSize = 14.sp, lineHeight = 20.sp)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = onPlay,
                                colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                            ) { Text("▶ Regarder le film", fontWeight = FontWeight.Bold) }
                            Button(
                                onClick = onWatchTrailer,
                                colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.16f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                            ) { Text("Bande-annonce") }
                            Button(
                                onClick = { onToggleFav(item.id) },
                                colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)
                            ) { Text(if (isFav) "Retirer des favoris" else "+ Favoris") }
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
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(CinevoBg.copy(alpha = 0.9f), Color.Transparent)))
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Button(
                onClick = onBack,
                colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
            ) { Text("← Fermer la bande-annonce") }
            Text("$title — Bande-annonce", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun TvUltraRequiredScreen(email: String, plan: String, onLogout: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(48.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("ACCÈS RÉSERVÉ À L'OFFRE ULTRA", color = CinevoCrimson, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(12.dp))
        Text("Le compte $email est actuellement en Offre ${if (plan == "premium") "Premium (Web uniquement)" else "Gratuite"}.", color = Color.White, fontSize = 16.sp)
        Text("Passez à l'Offre Ultra (19,99 €/mois) pour débloquer l'application Cinevo TV+ en 4K HDR & Dolby Atmos.", color = CinevoMuted, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onLogout,
            colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
        ) { Text("Changer de compte") }
    }
}

@Composable
fun TvCatalogRow(title: String, items: List<TvCatalogItem>, onOpenDetails: (TvCatalogItem) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(items) { item ->
                Card(
                    onClick = { onOpenDetails(item) },
                    colors = CardDefaults.colors(containerColor = CinevoBg, focusedContainerColor = CinevoBg),
                    shape = CardDefaults.shape(shape = RoundedCornerShape(10.dp)),
                    border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, CinevoCrimson))),
                    modifier = Modifier.width(158.dp).aspectRatio(2f / 3f)
                ) {
                    Box(modifier = Modifier.fillMaxSize().background(CinevoBg)) {
                        AsyncImage(
                            model = item.posterUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier.fillMaxSize().background(
                                Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent, CinevoBg.copy(alpha = 0.92f)))
                            )
                        )
                        Column(modifier = Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                            Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text("${item.platform} • ${item.year}", color = CinevoMuted, fontSize = 10.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun TvExoPlayerScreen(item: TvCatalogItem, displayInfo: TvDisplayInfo, onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val sp = remember { context.getSharedPreferences("cinevo_tv_prefs", Context.MODE_PRIVATE) }
    val hdrAuto = remember { sp.getBoolean("hdrAuto", true) }
    val atmosPassthrough = remember { sp.getBoolean("atmosPassthrough", true) }

    val player = remember(item.streamUrl) {
        val trackSelector = DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setTunnelingEnabled(true)
                    .setAllowAudioMixedMimeTypeAdaptiveness(true)
                    .setAllowAudioMixedChannelCountAdaptiveness(true)
            )
        }
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(audioAttrs, atmosPassthrough)
            .build().apply {
                setMediaItem(MediaItem.fromUri(item.streamUrl))
                prepare()
                playWhenReady = true
            }
    }
    var isPlaying by remember { mutableStateOf(true) }
    var posMs by remember { mutableStateOf(0L) }
    var durMs by remember { mutableStateOf(0L) }
    var selectedRes by remember { mutableStateOf("Auto") }

    DisposableEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null && hdrAuto && displayInfo.hasHdr) {
            activity.window.colorMode = ActivityInfo.COLOR_MODE_HDR
        }
        onDispose {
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
            delay(400)
        }
    }

    fun fmt(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    fun applyMaxRes(label: String, maxW: Int, maxH: Int) {
        selectedRes = label
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setMaxVideoSize(maxW, maxH)
            .build()
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // SurfaceView natif (obligatoire pour déclencher HDR10+ / Dolby Vision matériel sur TV)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        // Barre haute propre (aucun faux badge HDR)
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(CinevoBg.copy(alpha = 0.85f), Color.Transparent)))
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = onBack,
                colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.16f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)
            ) { Text("← Retour") }
            Text(item.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }

        // Barre de lecture Cinevo
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, CinevoBg.copy(alpha = 0.95f))))
                .padding(horizontal = 28.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val pct = if (durMs > 0) (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f
            Box(modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.2f))) {
                Box(modifier = Modifier.fillMaxWidth(pct).fillMaxHeight().background(CinevoCrimson))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { if (player.isPlaying) player.pause() else player.play() },
                        colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                    ) { Text(if (isPlaying) "❚❚ Pause" else "▶ Lecture") }
                    Button(
                        onClick = { player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L)) },
                        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)
                    ) { Text("-10s") }
                    Button(
                        onClick = { player.seekTo(player.currentPosition + 10_000L) },
                        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)
                    ) { Text("+10s") }
                    Text("${fmt(posMs)} / ${fmt(durMs)}", color = CinevoMuted, fontSize = 13.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val resButtons = listOf(
                        Triple("Auto", Int.MAX_VALUE, Int.MAX_VALUE),
                        Triple("4K", 3840, 2160),
                        Triple("1080p", 1920, 1080),
                        Triple("720p", 1280, 720)
                    )
                    resButtons.forEach { (lbl, w, h) ->
                        val active = selectedRes == lbl
                        Button(
                            onClick = { applyMaxRes(lbl, w, h) },
                            colors = ButtonDefaults.colors(
                                containerColor = if (active) CinevoCrimson else Color.White.copy(alpha = 0.14f),
                                focusedContainerColor = Color.White,
                                contentColor = Color.White,
                                focusedContentColor = CinevoBg
                            )
                        ) { Text(lbl, fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}
