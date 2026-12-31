package com.metrolist.shared.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.db.HistoryStatisticsSnapshot
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.ui.screens.StatisticsPeriod
import kotlinx.coroutines.CancellationException
import org.koin.mp.KoinPlatform

private val recapGradients: List<List<Color>> =
    listOf(
        listOf(Color(0xFFFF375F), Color(0xFF8A1A3B)),
        listOf(Color(0xFF7C3AED), Color(0xFFFF375F)),
        listOf(Color(0xFF0EA5E9), Color(0xFF7C3AED)),
        listOf(Color(0xFFEC4899), Color(0xFFF97316)),
        listOf(Color(0xFF10B981), Color(0xFF0EA5E9)),
        listOf(Color(0xFFF59E0B), Color(0xFFEC4899)),
        listOf(Color(0xFF6366F1), Color(0xFF0F172A)),
        listOf(Color(0xFFFF375F), Color(0xFF111827)),
    )

private enum class RecapPage {
    INTRO,
    MINUTES,
    PLAYS,
    TOP_SONG,
    TOP_SONGS,
    TOP_ARTIST,
    TOP_ARTISTS,
    OUTRO,
}

@Composable
fun MobileRecapScreen(
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val database = remember { KoinPlatform.getKoin().get<MusicDatabase>() }
    var snapshot by remember { mutableStateOf<HistoryStatisticsSnapshot?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            snapshot = database.loadMobileStatistics(StatisticsPeriod.YEAR)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }

    Box(modifier = modifier.fillMaxSize().background(Brush.verticalGradient(recapGradients[0]))) {
        TextButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
            Text("Sluit", color = Color.White)
        }

        val data = snapshot
        when {
            loading -> {
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            failed || data == null || data.totals.playCount == 0 -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "Nog geen recap",
                        color = Color.White,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Speel wat muziek in Stormify en kom terug — dan maak ik je overzicht van het jaar.",
                        color = Color.White,
                        fontSize = 17.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            else -> {
                RecapPager(data, bottomContentPadding)
            }
        }
    }
}

@Composable
private fun RecapPager(
    data: HistoryStatisticsSnapshot,
    bottomContentPadding: Dp,
) {
    val topSongs = data.songs.take(5)
    val topArtists = data.artists.take(5)
    val totalMinutes = (data.totals.playTimeMs / 60000L)
    val totalPlays = data.totals.playCount
    val uniqueSongs = data.songs.size

    val pages =
        buildList {
            add(RecapPage.INTRO)
            add(RecapPage.MINUTES)
            add(RecapPage.PLAYS)
            if (topSongs.isNotEmpty()) {
                add(RecapPage.TOP_SONG)
                add(RecapPage.TOP_SONGS)
            }
            if (topArtists.isNotEmpty()) {
                add(RecapPage.TOP_ARTIST)
                add(RecapPage.TOP_ARTISTS)
            }
            add(RecapPage.OUTRO)
        }

    val pagerState = rememberPagerState(pageCount = { pages.size })
    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
        Box(Modifier.fillMaxSize().padding(bottom = bottomContentPadding)) {
            when (pages[page]) {
                RecapPage.INTRO -> RecapCard(0) { RecapBig("Je Stormify", "Recap") }
                RecapPage.MINUTES -> RecapCard(1) { RecapStat(formatCount(totalMinutes), "minuten muziek dit jaar") }
                RecapPage.PLAYS ->
                    RecapCard(2) {
                        RecapStat(formatCount(totalPlays.toLong()), "nummers afgespeeld")
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "$uniqueSongs verschillende nummers",
                            color = Color.White,
                            fontSize = 18.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                RecapPage.TOP_SONG ->
                    RecapCard(3) {
                        Text("Je nummer 1", color = Color.White, fontSize = 20.sp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            topSongs[0].title,
                            color = Color.White,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Text(topSongs[0].artists, color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(8.dp))
                        Text("${topSongs[0].playCount}x gespeeld", color = Color.White, fontSize = 16.sp)
                    }
                RecapPage.TOP_SONGS ->
                    RecapCard(4) { RecapList("Je top nummers", topSongs.map { "${it.title} — ${it.artists}" }) }
                RecapPage.TOP_ARTIST ->
                    RecapCard(5) {
                        Text("Je artiest van het jaar", color = Color.White, fontSize = 20.sp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            topArtists[0].name,
                            color = Color.White,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("${topArtists[0].playCount}x gespeeld", color = Color.White, fontSize = 16.sp)
                    }
                RecapPage.TOP_ARTISTS ->
                    RecapCard(6) { RecapList("Je top artiesten", topArtists.map { it.name }) }
                RecapPage.OUTRO -> RecapCard(7) { RecapBig("Bedankt voor het", "luisteren \uD83C\uDFB5") }
            }
            Row(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                repeat(pages.size) { i ->
                    Box(
                        modifier =
                            Modifier
                                .padding(horizontal = 3.dp)
                                .size(if (i == pagerState.currentPage) 9.dp else 6.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = if (i == pagerState.currentPage) 1f else 0.4f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun RecapCard(
    gradientIndex: Int,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(recapGradients[gradientIndex % recapGradients.size])),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            content()
        }
    }
}

@Composable
private fun RecapBig(
    line1: String,
    line2: String,
) {
    Text(line1, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    Text(line2, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
}

@Composable
private fun RecapStat(
    big: String,
    label: String,
) {
    Text(big, color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    Text(label, color = Color.White, fontSize = 20.sp, textAlign = TextAlign.Center)
}

@Composable
private fun RecapList(
    title: String,
    items: List<String>,
) {
    Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    Spacer(Modifier.height(16.dp))
    items.forEachIndexed { index, line ->
        Text(
            "${index + 1}.  $line",
            color = Color.White,
            fontSize = 18.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        )
    }
}

private fun formatCount(value: Long): String {
    val s = value.toString()
    val sb = StringBuilder()
    val rem = s.length % 3
    for (i in s.indices) {
        if (i != 0 && (i - rem) % 3 == 0) sb.append('.')
        sb.append(s[i])
    }
    return sb.toString()
}
