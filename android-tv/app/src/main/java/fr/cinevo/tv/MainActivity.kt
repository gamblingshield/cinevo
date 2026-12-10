package fr.cinevo.tv

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.tv.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

private val CinevoBg = Color(0xFF070607)
private val CinevoSurface = Color(0xFF141219)
private val CinevoCrimson = Color(0xFFE01B24)
private val CinevoMuted = Color(0xFFA7A2B2)
private val CinevoGold = Color(0xFFFFD984)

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
                    isUltra = savedPlan == "ultra"
                )
            }
        )
    }
    var catalog by remember { mutableStateOf<List<TvCatalogItem>>(emptyList()) }
    var activeTab by remember { mutableStateOf(TvTab.HOME) }
    var favorites by remember {
        mutableStateOf(prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet())
    }
    var activeItem by remember { mutableStateOf<TvCatalogItem?>(null) }
    val scope = rememberCoroutineScope()

    fun saveSession(s: TvUserSession?) {
        session = s
        prefs.edit().apply {
            if (s == null) {
                remove("email")
                remove("name")
                remove("plan")
                remove("isPremium")
            } else {
                putString("email", s.email)
                putString("name", s.name)
                putString("plan", s.plan)
                putBoolean("isUltra", s.isUltra)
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
        delay(2400)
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
                    saveSession(loggedIn)
                    if (loggedIn.isUltra) {
                        scope.launch { catalog = SupabaseClient.fetchCatalog() }
                    }
                }
            }
            !session!!.isUltra -> {
                TvPremiumRequiredScreen(
                    email = session!!.email,
                    plan = session!!.plan,
                    onLogout = { saveSession(null) }
                )
            }
            activeItem != null -> {
                TvExoPlayerScreen(
                    item = activeItem!!,
                    displayInfo = displayInfo,
                    onBack = { activeItem = null }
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
                            onPlay = { activeItem = it }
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
    val logoScale = remember { Animatable(0.75f) }

    LaunchedEffect(Unit) {
        launch { progress.animateTo(1f, tween(2200, easing = FastOutSlowInEasing)) }
        delay(450)
        launch { logoAlpha.animateTo(1f, tween(700)) }
        launch { logoScale.animateTo(1.05f, tween(1400, easing = FastOutSlowInEasing)) }
    }

    Box(modifier = Modifier.fillMaxSize().background(CinevoBg), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val p = progress.value
            val rays = 28
            for (i in 0 until rays) {
                val angle = (i * (360f / rays)) * (Math.PI / 180.0)
                val innerR = 40f + p * 180f + (i % 3) * 35f
                val outerR = innerR + 180f + p * 560f
                val start = Offset((cx + cos(angle) * innerR).toFloat(), (cy + sin(angle) * innerR).toFloat())
                val end = Offset((cx + cos(angle) * outerR).toFloat(), (cy + sin(angle) * outerR).toFloat())
                val color = if (i % 2 == 0) CinevoCrimson.copy(alpha = 0.65f * (1f - p * 0.3f)) else Color.White.copy(alpha = 0.28f * (1f - p * 0.3f))
                drawLine(color = color, start = start, end = end, strokeWidth = if (i % 2 == 0) 4f else 2f)
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(CinevoCrimson.copy(alpha = 0.35f * logoAlpha.value), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = 420f
                ),
                radius = 420f,
                center = Offset(cx, cy)
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.scale(logoScale.value).alpha(logoAlpha.value)
        ) {
            Text("CINEVO", color = CinevoCrimson, fontSize = 58.sp, fontWeight = FontWeight.Black, letterSpacing = 8.sp)
            Spacer(Modifier.height(6.dp))
            Text("STREAMING ULTRA HD", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp)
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
                .width(440.dp)
                .background(CinevoSurface, RoundedCornerShape(18.dp))
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("CINEVO", color = CinevoCrimson, fontSize = 32.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
            Text("Connexion Offre Premium", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Adresse e-mail", color = Color(0xFFFF7A85)) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color(0xFFFF4D5A),
                    unfocusedTextColor = Color(0xFFFF4D5A),
                    cursorColor = CinevoCrimson,
                    focusedBorderColor = CinevoCrimson,
                    unfocusedBorderColor = CinevoCrimson.copy(alpha = 0.6f),
                    focusedLabelColor = CinevoCrimson,
                    unfocusedLabelColor = Color(0xFFFF7A85),
                    focusedContainerColor = Color(0xFF0A090D),
                    unfocusedContainerColor = Color(0xFF0A090D)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Mot de passe", color = Color(0xFFFF7A85)) },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color(0xFFFF4D5A),
                    unfocusedTextColor = Color(0xFFFF4D5A),
                    cursorColor = CinevoCrimson,
                    focusedBorderColor = CinevoCrimson,
                    unfocusedBorderColor = CinevoCrimson.copy(alpha = 0.6f),
                    focusedLabelColor = CinevoCrimson,
                    unfocusedLabelColor = Color(0xFFFF7A85),
                    focusedContainerColor = Color(0xFF0A090D),
                    unfocusedContainerColor = Color(0xFF0A090D)
                ),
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
                Text(if (loading) "Connexion..." else "Se connecter")
            }
        }
    }
}

@Composable
fun TvRailIcon(tab: TvTab?, color: Color, modifier: Modifier = Modifier.size(18.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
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
                drawCircle(color = color, radius = w * 0.28f, center = Offset(w * 0.42f, h * 0.42f), style = stroke)
                drawLine(color = color, start = Offset(w * 0.63f, h * 0.63f), end = Offset(w * 0.86f, h * 0.86f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            TvTab.FILMS -> {
                drawRect(color = color, topLeft = Offset(w * 0.14f, h * 0.20f), size = Size(w * 0.72f, h * 0.60f), style = stroke)
                val play = Path().apply {
                    moveTo(w * 0.42f, h * 0.36f)
                    lineTo(w * 0.65f, h * 0.50f)
                    lineTo(w * 0.42f, h * 0.64f)
                    close()
                }
                drawPath(play, color = color)
            }
            TvTab.SERIES -> {
                drawRect(color = color, topLeft = Offset(w * 0.14f, h * 0.22f), size = Size(w * 0.72f, h * 0.48f), style = stroke)
                drawLine(color = color, start = Offset(w * 0.32f, h * 0.82f), end = Offset(w * 0.68f, h * 0.82f), strokeWidth = stroke.width, cap = StrokeCap.Round)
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
                drawCircle(color = color, radius = w * 0.17f, center = Offset(w * 0.50f, h * 0.33f), style = stroke)
                drawArc(
                    color = color,
                    startAngle = 195f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(w * 0.20f, h * 0.56f),
                    size = Size(w * 0.60f, h * 0.46f),
                    style = stroke
                )
            }
            TvTab.SUBSCRIPTION -> {
                drawRect(color = color, topLeft = Offset(w * 0.12f, h * 0.24f), size = Size(w * 0.76f, h * 0.52f), style = stroke)
                drawLine(color = color, start = Offset(w * 0.14f, h * 0.42f), end = Offset(w * 0.86f, h * 0.42f), strokeWidth = stroke.width)
            }
            TvTab.SETTINGS -> {
                drawCircle(color = color, radius = w * 0.16f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                for (i in 0 until 6) {
                    val angle = i * (Math.PI / 3.0)
                    val sx = (w * 0.50f + kotlin.math.cos(angle) * w * 0.27f).toFloat()
                    val sy = (h * 0.50f + kotlin.math.sin(angle) * h * 0.27f).toFloat()
                    val ex = (w * 0.50f + kotlin.math.cos(angle) * w * 0.39f).toFloat()
                    val ey = (h * 0.50f + kotlin.math.sin(angle) * h * 0.39f).toFloat()
                    drawLine(color = color, start = Offset(sx, sy), end = Offset(ex, ey), strokeWidth = stroke.width, cap = StrokeCap.Round)
                }
            }
            null -> {
                drawArc(
                    color = color,
                    startAngle = -50f,
                    sweepAngle = 280f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.20f),
                    size = Size(w * 0.64f, h * 0.64f),
                    style = stroke
                )
                drawLine(color = color, start = Offset(w * 0.50f, h * 0.12f), end = Offset(w * 0.50f, h * 0.46f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
fun TvLeftRail(activeTab: TvTab, onSelectTab: (TvTab) -> Unit, onLogout: () -> Unit) {
    var railFocused by remember { mutableStateOf(false) }
    val railWidth by animateDpAsState(
        targetValue = if (railFocused) 220.dp else 74.dp,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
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
                .background(Color(0xFF0B0A0F))
                .onFocusChanged { railFocused = it.hasFocus }
                .padding(vertical = 22.dp, horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = if (railFocused) Alignment.Start else Alignment.CenterHorizontally
        ) {
            Text(
                text = if (railFocused) "CINEVO" else "C",
                color = CinevoCrimson,
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = if (railFocused) 2.5.sp else 0.sp,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
            )
            navItems.forEach { (tab, label) ->
                val selected = activeTab == tab
                Button(
                    onClick = { onSelectTab(tab) },
                    colors = ButtonDefaults.colors(
                        containerColor = if (selected) CinevoCrimson else Color.White.copy(alpha = 0.06f),
                        focusedContainerColor = Color.White,
                        contentColor = Color.White,
                        focusedContentColor = CinevoBg
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (railFocused) Arrangement.spacedBy(12.dp) else Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TvRailIcon(tab = tab, color = LocalContentColor.current)
                        if (railFocused) {
                            Text(label, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onLogout,
                colors = ButtonDefaults.colors(
                    containerColor = Color.White.copy(alpha = 0.06f),
                    focusedContainerColor = CinevoCrimson,
                    contentColor = Color(0xFFFF8596),
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (railFocused) Arrangement.spacedBy(12.dp) else Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TvRailIcon(tab = null, color = LocalContentColor.current)
                    if (railFocused) {
                        Text("Déconnexion", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.14f)))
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
    onPlay: (TvCatalogItem) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val films = catalog.filter { it.type == "film" }
    val series = catalog.filter { it.type == "serie" }

    when (tab) {
        TvTab.PROFILE -> {
            Column(modifier = Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Mon Profil", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                Box(modifier = Modifier.background(CinevoSurface, RoundedCornerShape(14.dp)).padding(24.dp).width(520.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        Box(modifier = Modifier.size(64.dp).background(CinevoCrimson, CircleShape), contentAlignment = Alignment.Center) {
                            Text(session.name.take(1).uppercase(), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
                        }
                        Column {
                            Text(session.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(session.email, color = CinevoMuted, fontSize = 14.sp)
                            Text("Offre Premium • 5 écrans simultanés", color = CinevoGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        TvTab.SUBSCRIPTION -> {
            Column(modifier = Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Mon Abonnement", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                Column(modifier = Modifier.background(CinevoSurface, RoundedCornerShape(14.dp)).padding(24.dp).width(620.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("OFFRE ULTRA — 19,99 € / mois", color = CinevoGold, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Application Android TV + Site web • Aucune publicité • Qualité ultime 4K Dolby Vision & Dolby Atmos • 5 écrans / 5 profils simultanés • Résiliable à tout moment", color = Color.White, fontSize = 15.sp)
                    Text("Statut actif ✓ Accès Cinevo TV autorisé", color = Color(0xFF7CE8A6), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        TvTab.SETTINGS -> {
            val ctx = LocalContext.current
            val sp = remember { ctx.getSharedPreferences("cinevo_tv_prefs", Context.MODE_PRIVATE) }
            var defQuality by remember { mutableStateOf(sp.getString("defQuality", "Auto (4K)") ?: "Auto (4K)") }
            var autoPlayNext by remember { mutableStateOf(sp.getBoolean("autoPlayNext", true)) }
            var subtitlesOn by remember { mutableStateOf(sp.getBoolean("subtitlesOn", false)) }

            Column(modifier = Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Paramètres TV", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                Column(modifier = Modifier.background(CinevoSurface, RoundedCornerShape(14.dp)).padding(24.dp).width(640.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Résolution & HDR détectés : ${displayInfo.summaryBadge}", color = CinevoGold, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Décodeur matériel ExoPlayer : Activé (4K HEVC / HDR)", color = Color(0xFF7CE8A6), fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Qualité par défaut :", color = Color.White, fontSize = 14.sp)
                        listOf("Auto (4K)", "1080p", "720p").forEach { q ->
                            val act = defQuality == q
                            Button(
                                onClick = { defQuality = q; sp.edit().putString("defQuality", q).apply() },
                                colors = ButtonDefaults.colors(containerColor = if (act) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                            ) { Text(q, fontSize = 12.sp) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = { autoPlayNext = !autoPlayNext; sp.edit().putBoolean("autoPlayNext", autoPlayNext).apply() },
                            colors = ButtonDefaults.colors(containerColor = if (autoPlayNext) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                        ) { Text("Lecture auto : ${if (autoPlayNext) "Activée" else "Désactivée"}", fontSize = 13.sp) }
                        Button(
                            onClick = { subtitlesOn = !subtitlesOn; sp.edit().putBoolean("subtitlesOn", subtitlesOn).apply() },
                            colors = ButtonDefaults.colors(containerColor = if (subtitlesOn) CinevoCrimson else Color.White.copy(alpha = 0.12f), focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                        ) { Text("Sous-titres : ${if (subtitlesOn) "Français" else "Désactivés"}", fontSize = 13.sp) }
                    }
                    Text("Compte : ${session.email}", color = CinevoMuted, fontSize = 13.sp)
                }
            }
        }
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
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color(0xFFFF4D5A),
                            unfocusedTextColor = Color(0xFFFF4D5A),
                            cursorColor = CinevoCrimson,
                            focusedBorderColor = CinevoCrimson,
                            unfocusedBorderColor = CinevoCrimson.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier.width(460.dp)
                    )
                }
                item { TvCatalogRow("Résultats (${matches.size})", matches, onPlay) }
            }
        }
        TvTab.FAVORITES -> {
            val favItems = catalog.filter { favorites.contains(it.id) }
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(36.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                item { TvCatalogRow("Mes Favoris ♥ (${favItems.size})", favItems, onPlay) }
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
                                model = hero.posterUrl,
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
                                modifier = Modifier.align(Alignment.CenterStart).padding(28.dp).widthIn(max = 520.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("${hero.year} • ${hero.quality}", color = CinevoCrimson, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(hero.title, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                                Text(hero.synopsis, color = CinevoMuted, fontSize = 14.sp, maxLines = 2)
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(
                                        onClick = { onPlay(hero) },
                                        colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
                                    ) { Text("▶ Regarder") }
                                    Button(
                                        onClick = { onToggleFav(hero.id) },
                                        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)
                                    ) {
                                        Text(if (favorites.contains(hero.id)) "♥ Favoris" else "♡ Favoris")
                                    }
                                }
                            }
                        }
                    }
                }
                if (tab == TvTab.HOME && catalog.isNotEmpty()) {
                    item { TvCatalogRow("Tendances sur Cinevo TV", catalog, onPlay) }
                }
                if (tab != TvTab.SERIES && films.isNotEmpty()) {
                    item { TvCatalogRow("Films", films, onPlay) }
                }
                if (tab != TvTab.FILMS && series.isNotEmpty()) {
                    item { TvCatalogRow("Séries", series, onPlay) }
                }
            }
        }
    }
}

@Composable
fun TvPremiumRequiredScreen(email: String, plan: String, onLogout: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(48.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("ACCÈS RÉSERVÉ À L'OFFRE ULTRA", color = CinevoCrimson, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(12.dp))
        Text("Le compte $email est actuellement en Offre ${if (plan == "premium") "Premium (Web uniquement)" else "Gratuite"}.", color = Color.White, fontSize = 16.sp)
        Text("Passez à l'Offre Ultra (19,99 €/mois) pour débloquer l'application Cinevo TV en 4K HDR.", color = CinevoMuted, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onLogout,
            colors = ButtonDefaults.colors(containerColor = CinevoCrimson, focusedContainerColor = Color.White, contentColor = Color.White, focusedContentColor = CinevoBg)
        ) { Text("Changer de compte") }
    }
}

@Composable
fun TvCatalogRow(title: String, items: List<TvCatalogItem>, onPlay: (TvCatalogItem) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            items(items) { item ->
                Card(
                    onClick = { onPlay(item) },
                    border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, CinevoCrimson))),
                    modifier = Modifier.width(156.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp))
                ) {
                    Box(modifier = Modifier.fillMaxSize().background(CinevoSurface)) {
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
                            Text("${item.year}", color = CinevoMuted, fontSize = 10.sp)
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
    val player = remember(item.streamUrl) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(item.streamUrl))
            prepare()
            playWhenReady = true
        }
    }
    var isPlaying by remember { mutableStateOf(true) }
    var posMs by remember { mutableStateOf(0L) }
    var durMs by remember { mutableStateOf(0L) }
    var selectedRes by remember { mutableStateOf("Auto") }

    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            posMs = player.currentPosition.coerceAtLeast(0L)
            durMs = player.duration.coerceAtLeast(0L)
            delay(500)
        }
    }
    DisposableEffect(Unit) {
        onDispose { player.release() }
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
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        // Top Cinevo HUD
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(CinevoBg.copy(alpha = 0.9f), Color.Transparent)))
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onBack,
                    colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.14f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)
                ) { Text("← Retour") }
                Text(item.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Text("$selectedRes • ${displayInfo.summaryBadge}", color = CinevoGold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }

        // Bottom Cinevo Red Playback Bar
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
                        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.12f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)
                    ) { Text("-10s") }
                    Button(
                        onClick = { player.seekTo(player.currentPosition + 10_000L) },
                        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = 0.12f), focusedContainerColor = CinevoCrimson, contentColor = Color.White, focusedContentColor = Color.White)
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
                                containerColor = if (active) CinevoCrimson else Color.White.copy(alpha = 0.12f),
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
