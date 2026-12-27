package com.metrolist.shared.ui.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.api.stormify.SharedListData
import com.metrolist.shared.api.stormify.StormifyApi
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
private data class SavedSharedList(
    val token: String,
    val name: String,
    val profileId: String,
)

private val sharedListJson = Json { ignoreUnknownKeys = true }

private fun loadSavedLists(): List<SavedSharedList> =
    runCatching {
        sharedListJson.decodeFromString(ListSerializer(SavedSharedList.serializer()), Settings.shared.sharedListTokensJson)
    }.getOrDefault(emptyList())

private fun saveList(entry: SavedSharedList) {
    val current = loadSavedLists().filterNot { it.token == entry.token }
    val updated = current + entry
    Settings.shared.sharedListTokensJson =
        sharedListJson.encodeToString(ListSerializer(SavedSharedList.serializer()), updated)
}

private fun profileIdForToken(token: String): String? = loadSavedLists().firstOrNull { it.token == token }?.profileId

private fun shareUrlFor(token: String): String = "https://stormify-share.vercel.app/?t=$token"

private val youtubeLinkRegex = Regex("(?:v=|youtu\\.be/|/watch/)([A-Za-z0-9_-]{11})")

private fun extractYtId(link: String): String {
    val trimmed = link.trim()
    youtubeLinkRegex.find(trimmed)?.let { return it.groupValues[1] }
    return if (trimmed.length == 11 && trimmed.all { it.isLetterOrDigit() || it == '_' || it == '-' }) trimmed else ""
}

@Composable
internal fun MobileSharedListHubScreen(
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onOpenList: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(loadSavedLists()) }
    var newName by remember { mutableStateOf("") }
    var openCode by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomContentPadding + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("Terug") }
                Spacer(Modifier.width(8.dp))
                Text("Gedeelde lijsten", style = MaterialTheme.typography.titleLarge)
            }
        }

        item {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nieuwe lijst maken", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Naam van de lijst") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        enabled = !busy && newName.isNotBlank(),
                        onClick = {
                            val name = newName.trim()
                            val creatorName = Settings.shared.profileName.ifBlank { "Ik" }
                            val avatar = Settings.shared.profileAvatar
                            scope.launch {
                                busy = true
                                errorText = null
                                StormifyApi.createList(name, creatorName, avatar)
                                    .onSuccess {
                                        saveList(SavedSharedList(it.shareToken, name, it.profileId))
                                        saved = loadSavedLists()
                                        newName = ""
                                        busy = false
                                        onOpenList(it.shareToken)
                                    }
                                    .onFailure {
                                        busy = false
                                        errorText = "Aanmaken mislukt. Probeer opnieuw."
                                    }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Maak lijst") }
                }
            }
        }

        item {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Open met code", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = openCode,
                        onValueChange = { openCode = it },
                        label = { Text("Deelcode of link") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        enabled = openCode.isNotBlank(),
                        onClick = {
                            val raw = openCode.trim()
                            val token = raw.substringAfter("t=", raw).substringBefore('&').trim()
                            if (token.isNotBlank()) onOpenList(token)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Open lijst") }
                }
            }
        }

        if (errorText != null) {
            item { Text(errorText!!, color = MaterialTheme.colorScheme.error) }
        }

        if (saved.isNotEmpty()) {
            item { Text("Mijn lijsten", style = MaterialTheme.typography.titleMedium) }
            items(saved, key = { it.token }) { entry ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onOpenList(entry.token) },
                    colors = CardDefaults.cardColors(),
                ) {
                    Text(
                        entry.name,
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

@Composable
internal fun MobileSharedListScreen(
    token: String,
    bottomContentPadding: Dp,
    onBack: () -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<SharedListData?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var profileId by remember { mutableStateOf(profileIdForToken(token)) }
    var joining by remember { mutableStateOf(false) }

    var songTitle by remember { mutableStateOf("") }
    var songArtist by remember { mutableStateOf("") }
    var songLink by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }

    suspend fun reload() {
        StormifyApi.getList(token)
            .onSuccess {
                data = it
                errorText = null
            }
            .onFailure { errorText = "Kon de lijst niet laden." }
        loading = false
    }

    LaunchedEffect(token) {
        loading = true
        reload()
        while (true) {
            delay(4000)
            reload()
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = bottomContentPadding + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("Terug") }
                Spacer(Modifier.width(8.dp))
                Text(
                    data?.name ?: "Lijst",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (loading && data == null) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
            }
        }

        if (errorText != null) {
            item { Text(errorText!!, color = MaterialTheme.colorScheme.error) }
        }

        data?.let { list ->
            item {
                val names = list.members.joinToString(" ") { "${it.avatar} ${it.name}" }
                Text(names, style = MaterialTheme.typography.bodyMedium)
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { onCopy(shareUrlFor(token)) },
                        modifier = Modifier.weight(1f),
                    ) { Text("Kopieer deel-link") }
                }
            }

            if (profileId == null) {
                item {
                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Doe mee met deze lijst", style = MaterialTheme.typography.titleMedium)
                            Button(
                                enabled = !joining,
                                onClick = {
                                    val name = Settings.shared.profileName.ifBlank { "Ik" }
                                    val avatar = Settings.shared.profileAvatar
                                    scope.launch {
                                        joining = true
                                        StormifyApi.joinList(token, name, avatar)
                                            .onSuccess {
                                                saveList(SavedSharedList(token, list.name, it.profileId))
                                                profileId = it.profileId
                                                joining = false
                                                reload()
                                            }
                                            .onFailure {
                                                joining = false
                                                errorText = "Meedoen mislukt."
                                            }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Meedoen als ${Settings.shared.profileName.ifBlank { "Ik" }}") }
                        }
                    }
                }
            } else {
                item {
                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Nummer toevoegen", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(
                                value = songTitle,
                                onValueChange = { songTitle = it },
                                label = { Text("Titel") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = songArtist,
                                onValueChange = { songArtist = it },
                                label = { Text("Artiest") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = songLink,
                                onValueChange = { songLink = it },
                                label = { Text("YouTube-link (optioneel)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                enabled = !adding && songTitle.isNotBlank(),
                                onClick = {
                                    val pid = profileId ?: return@Button
                                    val title = songTitle.trim()
                                    val artist = songArtist.trim()
                                    val ytId = extractYtId(songLink)
                                    scope.launch {
                                        adding = true
                                        StormifyApi.addTrack(token, pid, ytId, title, artist)
                                            .onSuccess {
                                                songTitle = ""
                                                songArtist = ""
                                                songLink = ""
                                                adding = false
                                                reload()
                                            }
                                            .onFailure {
                                                adding = false
                                                errorText = "Toevoegen mislukt."
                                            }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Toevoegen") }
                        }
                    }
                }
            }

            item { HorizontalDivider() }
            item { Text("Nummers (${list.tracks.size})", style = MaterialTheme.typography.titleMedium) }

            if (list.tracks.isEmpty()) {
                item { Text("Nog geen nummers. Voeg het eerste toe!", style = MaterialTheme.typography.bodyMedium) }
            } else {
                items(list.tracks, key = { it.ytId + it.title }) { track ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(track.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = listOf(track.artist, track.addedBy).filter { it.isNotBlank() }.joinToString(" · ")
                        if (sub.isNotBlank()) {
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
