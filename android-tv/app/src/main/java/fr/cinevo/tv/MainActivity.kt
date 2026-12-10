package fr.cinevo.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.launch

private val CinevoBg = Color(0xFF070607)
private val CinevoSurface = Color(0xFF141219)
private val CinevoCrimson = Color(0xFFE01B24)
private val CinevoMuted = Color(0xFFA7A2B2)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val displayInfo = DisplayCapabilities.detect(this)
        setContent {
            CinevoTvApp(displayInfo)
        }
    }
}

@Composable
fun CinevoTvApp(displayInfo: TvDisplayInfo) {
    var session by remember { mutableStateOf<TvUserSession?>(null) }
    var catalog by remember { mutableStateOf<List<TvCatalogItem>>(emptyList()) }
    var activeItem by remember { mutableStateOf<TvCatalogItem?>(null) }
    val scope = rememberCoroutineScope()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinevoBg)
    ) {
        when {
            session == null -> {
                TvLoginScreen(displayInfo) { loggedIn ->
                    session = loggedIn
                    if (loggedIn.isPremium) {
                        scope.launch { catalog = SupabaseClient.fetchCatalog() }
                    }
                }
            }
            !session!!.isPremium -> {
                TvPremiumRequiredScreen(
                    email = session!!.email,
                    onLogout = { session = null }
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
                TvHomeScreen(
                    session = session!!,
                    displayInfo = displayInfo,
                    catalog = catalog,
                    onPlay = { activeItem = it },
                    onLogout = { session = null }
                )
            }
        }
    }
}

@Composable
fun TvLoginScreen(displayInfo: TvDisplayInfo, onSuccess: (TvUserSession) -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier.fillMaxSize().padding(48.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("CINEVO TV", color = CinevoCrimson, fontSize = 36.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(6.dp))
        Text("Écran détecté : ${displayInfo.summaryBadge}", color = CinevoMuted, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))

        Column(
            modifier = Modifier
                .width(420.dp)
                .background(CinevoSurface, RoundedCornerShape(12.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Connexion Offre Premium", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("E-mail") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Mot de passe") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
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
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (loading) "Connexion..." else "Se connecter")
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
        Text("Passez à l'Offre Premium (19,99 €/mois) pour profiter de l'application Android TV en 4K HDR.", color = CinevoMuted, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onLogout) { Text("Changer de compte") }
    }
}

@Composable
fun TvHomeScreen(
    session: TvUserSession,
    displayInfo: TvDisplayInfo,
    catalog: List<TvCatalogItem>,
    onPlay: (TvCatalogItem) -> Unit,
    onLogout: () -> Unit
) {
    val films = catalog.filter { it.type == "film" }
    val series = catalog.filter { it.type == "serie" }
    val hero = catalog.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 42.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("CINEVO", color = CinevoCrimson, fontSize = 28.sp, fontWeight = FontWeight.Black)
                }
                Button(onClick = onLogout) { Text("${session.name} • Déconnexion") }
            }
        }

        if (hero != null) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp)
                        .background(CinevoSurface, RoundedCornerShape(14.dp))
                ) {
                    AsyncImage(
                        model = hero.posterUrl,
                        contentDescription = hero.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.horizontalGradient(listOf(CinevoBg.copy(alpha = 0.94f), Color.Transparent)))
                    )
                    Column(
                        modifier = Modifier.align(Alignment.CenterStart).padding(28.dp).widthIn(max = 520.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("${hero.year} • ${hero.quality}", color = CinevoCrimson, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(hero.title, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                        Text(hero.synopsis, color = CinevoMuted, fontSize = 14.sp, maxLines = 2)
                        Spacer(Modifier.height(6.dp))
                        Button(onClick = { onPlay(hero) }) { Text("▶ Regarder") }
                    }
                }
            }
        }

        if (films.isNotEmpty()) {
            item { TvCatalogRow("Films", films, onPlay) }
        }
        if (series.isNotEmpty()) {
            item { TvCatalogRow("Séries", series, onPlay) }
        }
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
                    modifier = Modifier.width(165.dp).height(245.dp)
                ) {
                    AsyncImage(
                        model = item.posterUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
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
    DisposableEffect(Unit) {
        onDispose { player.release() }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                }
            },
            modifier = Modifier.fillMaxSize()
        )
        Row(
            modifier = Modifier.align(Alignment.TopStart).padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(onClick = onBack) { Text("← Retour") }
            Text("${item.title} • ${displayInfo.summaryBadge}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}
