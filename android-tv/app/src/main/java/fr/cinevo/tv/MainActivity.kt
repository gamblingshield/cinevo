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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
                TvUserSession(
                    email = savedEmail,
                    name = prefs.getString("name", savedEmail.substringBefore("@")) ?: savedEmail.substringBefore("@"),
                    plan = prefs.getString("plan", "free") ?: "free",
                    isPremium = prefs.getBoolean("isPremium", false)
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
                putBoolean("isPremium", s.isPremium)
            }
        }.apply()
    }

    LaunchedEffect(Unit) {
        if (session?.isPremium == true) {
            launch { catalog = SupabaseClient.fetchCatalog() }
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
                    if (loggedIn.isPremium) {
                        scope.launch { catalog = SupabaseClient.fetchCatalog() }
                    }
                }
            }
            !session!!.isPremium -> {
                TvPremiumRequiredScreen(
                    email = session!!.email,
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
fun TvLeftRail(activeTab: TvTab, onSelectTab: (TvTab) -> Unit, onLogout: () -> Unit) {
    var railFocused by remember { mutableStateOf(false) }
    val railWidth by animateDpAsState(
        targetValue = if (railFocused) 215.dp else 78.dp,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "railWidth"
    )
    val navItems = listOf(
        Triple(TvTab.HOME, "🏠", "Accueil"),
        Triple(TvTab.SEARCH, "🔍", "Rechercher"),
        Triple(TvTab.FILMS, "🎬", "Films"),
        Triple(TvTab.SERIES, "📺", "Séries"),
        Triple(TvTab.FAVORITES, "♥", "Favoris"),
        Triple(TvTab.PROFILE, "👤", "Profil"),
        Triple(TvTab.SUBSCRIPTION, "💳", "Abonnement"),
        Triple(TvTab.SETTINGS, "⚙", "Paramètres")
    )
    Row(modifier = Modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier
                .width(railWidth)
                .fillMaxHeight()
                .background(Color(0xFF0E0C12))
                .onFocusChanged { railFocused = it.hasFocus }
                .padding(vertical = 22.dp, horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = if (railFocused) Alignment.Start else Alignment.CenterHorizontally
        ) {
            Text(
                text = if (railFocused) "CINEVO" else "C",
                color = CinevoCrimson,
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = if (railFocused) 2.sp else 0.sp,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
            )
            navItems.forEach { (tab, iconTxt, label) ->
                val selected = activeTab == tab
                Button(
                    onClick = { onSelectTab(tab) },
                    colors = ButtonDefaults.colors(
                        containerColor = if (selected) CinevoCrimson else Color.White.copy(alpha = 0.08f),
                        focusedContainerColor = Color.White,
                        contentColor = Color.White,
                        focusedContentColor = CinevoBg
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (railFocused) Arrangement.spacedBy(10.dp) else Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(iconTxt, fontSize = 15.sp)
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
                    containerColor = Color.White.copy(alpha = 0.08f),
                    focusedContainerColor = CinevoCrimson,
                    contentColor = Color(0xFFFF8596),
                    focusedContentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (railFocused) Arrangement.spacedBy(10.dp) else Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("⏻", fontSize = 15.sp)
                    if (railFocused) {
                        Text("Déconnexion", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.16f)))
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
                Column(modifier = Modifier.background(CinevoSurface, RoundedCornerShape(14.dp)).padding(24.dp).width(600.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("OFFRE PREMIUM — 19,99 € / mois", color = CinevoGold, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Aucune publicité • Qualité maximale 4K Ultra HD & Dolby Atmos • HDR automatique (HDR10, HDR10+, Dolby Vision, HLG) • 5 écrans simultanés", color = Color.White, fontSize = 15.sp)
                    Text("Statut actif ✓ Accès TV autorisé", color = Color(0xFF7CE8A6), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        TvTab.SETTINGS -> {
            Column(modifier = Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Paramètres TV", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                Column(modifier = Modifier.background(CinevoSurface, RoundedCornerShape(14.dp)).padding(24.dp).width(600.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Résolution & HDR détectés : ${displayInfo.summaryBadge}", color = CinevoGold, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Décodeur matériel ExoPlayer : Activé (4K HEVC / HDR)", color = Color(0xFF7CE8A6), fontSize = 14.sp)
                    Text("Compte : ${session.email}", color = CinevoMuted, fontSize = 14.sp)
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
fun TvPremiumRequiredScreen(email: String, onLogout: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(48.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("ACCÈS RÉSERVÉ À L'OFFRE PREMIUM", color = CinevoCrimson, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(12.dp))
        Text("Le compte $email est actuellement en Offre Gratuite.", color = Color.White, fontSize = 16.sp)
        Text("Passez à l'Offre Premium (19,99 €/mois) pour profiter de l'application TV en 4K HDR.", color = CinevoMuted, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onLogout) { Text("Changer de compte") }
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
