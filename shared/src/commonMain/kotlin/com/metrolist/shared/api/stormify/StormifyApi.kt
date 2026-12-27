package com.metrolist.shared.api.stormify

import com.metrolist.shared.network.createHttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class SharedListMember(
    val name: String,
    val avatar: String,
)

data class SharedListTrack(
    val ytId: String,
    val title: String,
    val artist: String,
    val addedBy: String,
)

data class SharedListData(
    val id: String,
    val name: String,
    val members: List<SharedListMember>,
    val tracks: List<SharedListTrack>,
)

data class SharedListCreateResult(
    val shareToken: String,
    val playlistId: String,
    val profileId: String,
)

data class SharedListJoinResult(
    val playlistId: String,
    val profileId: String,
)

/**
 * Talks to the Stormify share backend (Vercel function over the Neon database).
 * The backend whitelists four functions: create_list, join_list, get_list, add_track.
 */
object StormifyApi {
    private const val ENDPOINT = "https://stormify-share.vercel.app/api/rpc"

    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun call(
        fn: String,
        params: JsonObject,
    ): JsonObject {
        val client = createHttpClient()
        try {
            val response =
                client.post(ENDPOINT) {
                    contentType(ContentType.Application.Json)
                    header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                    setBody(
                        buildJsonObject {
                            put("fn", fn)
                            put("params", params)
                        }.toString(),
                    )
                }
            val text = response.bodyAsText()
            if (response.status.value !in 200..299) {
                error("Stormify server ($fn) gaf status ${response.status.value}")
            }
            return json.parseToJsonElement(text).jsonObject
        } finally {
            client.close()
        }
    }

    private fun JsonObject.str(key: String): String = this[key]?.jsonPrimitive?.content.orEmpty()

    private fun parseList(obj: JsonObject): SharedListData {
        val members =
            obj["members"]?.jsonArray?.map {
                val m = it.jsonObject
                SharedListMember(name = m.str("name"), avatar = m.str("avatar"))
            } ?: emptyList()
        val tracks =
            obj["tracks"]?.jsonArray?.map {
                val t = it.jsonObject
                SharedListTrack(
                    ytId = t.str("yt_id"),
                    title = t.str("title"),
                    artist = t.str("artist"),
                    addedBy = t.str("added_by"),
                )
            } ?: emptyList()
        return SharedListData(
            id = obj.str("id"),
            name = obj.str("name"),
            members = members,
            tracks = tracks,
        )
    }

    suspend fun createList(
        name: String,
        creatorName: String,
        creatorAvatar: String,
    ): Result<SharedListCreateResult> =
        runCatching {
            val obj =
                call(
                    "create_list",
                    buildJsonObject {
                        put("p_list_name", name)
                        put("p_creator_name", creatorName)
                        put("p_creator_avatar", creatorAvatar)
                    },
                )
            SharedListCreateResult(
                shareToken = obj.str("share_token"),
                playlistId = obj.str("playlist_id"),
                profileId = obj.str("profile_id"),
            )
        }

    suspend fun joinList(
        token: String,
        name: String,
        avatar: String,
    ): Result<SharedListJoinResult> =
        runCatching {
            val obj =
                call(
                    "join_list",
                    buildJsonObject {
                        put("p_token", token)
                        put("p_name", name)
                        put("p_avatar", avatar)
                    },
                )
            SharedListJoinResult(
                playlistId = obj.str("playlist_id"),
                profileId = obj.str("profile_id"),
            )
        }

    suspend fun getList(token: String): Result<SharedListData> =
        runCatching {
            parseList(
                call(
                    "get_list",
                    buildJsonObject { put("p_token", token) },
                ),
            )
        }

    suspend fun addTrack(
        token: String,
        profileId: String,
        ytId: String,
        title: String,
        artist: String,
        album: String = "",
        duration: Int = 0,
    ): Result<Unit> =
        runCatching {
            call(
                "add_track",
                buildJsonObject {
                    put("p_token", token)
                    put("p_profile_id", profileId)
                    put("p_yt_id", ytId)
                    put("p_title", title)
                    put("p_artist", artist)
                    put("p_album", album)
                    put("p_duration", duration)
                },
            )
            Unit
        }
}
