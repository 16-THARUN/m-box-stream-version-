package com.mbox.stream.importing

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import android.util.Log
import com.mbox.stream.csv.ImportRow
import com.mbox.stream.csv.TitleNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

data class SpotifyPlaylistResult(
    val playlistName: String,
    val items: List<ImportRow>,
    val groupsCount: Int = 0
)

object SpotifyPlaylistReader {

    private const val TAG = "MBoxStream"
    private const val PREFS_NAME = "mbox_spotify_tokens"
    private const val KEY_ACCESS_TOKEN = "access_token"
    private const val KEY_REFRESH_TOKEN = "refresh_token"
    private const val KEY_VERIFIER = "code_verifier"

    fun extractPlaylistId(url: String): String {
        val u = url.trim()
        val matchUri = Regex("spotify:playlist:([A-Za-z0-9]{22})").find(u)
        if (matchUri != null) return matchUri.groupValues[1]

        val matchUrl = Regex("open\\.spotify\\.com/playlist/([A-Za-z0-9]{22})").find(u)
        if (matchUrl != null) return matchUrl.groupValues[1]

        val bareMatch = Regex("^[A-Za-z0-9]{22}$").find(u)
        if (bareMatch != null) return bareMatch.groupValues[0]

        return ""
    }

    fun isSpotifyPlaylistUrl(url: String): Boolean {
        return extractPlaylistId(url).isNotBlank()
    }

    fun generateCodeVerifier(): String {
        val random = SecureRandom()
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun generateCodeChallenge(verifier: String): String {
        val bytes = verifier.toByteArray(StandardCharsets.US_ASCII)
        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(bytes)
        return Base64.encodeToString(hash, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun buildAuthorizeUrl(clientId: String, verifier: String): String {
        val challenge = generateCodeChallenge(verifier)
        val redirectUri = "mboxstream://spotify-callback"
        val scope = "playlist-read-private playlist-read-collaborative"
        return "https://accounts.spotify.com/authorize?" +
                "response_type=code" +
                "&client_id=$clientId" +
                "&redirect_uri=$redirectUri" +
                "&code_challenge_method=S256" +
                "&code_challenge=$challenge" +
                "&scope=${scope.replace(" ", "%20")}"
    }

    fun saveVerifier(context: Context, verifier: String) {
        getPrefs(context).edit().putString(KEY_VERIFIER, verifier).apply()
    }

    fun getVerifier(context: Context): String {
        return getPrefs(context).getString(KEY_VERIFIER, "") ?: ""
    }

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    suspend fun exchangeCodeForTokens(
        context: Context,
        clientId: String,
        code: String,
        verifier: String
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val url = URL("https://accounts.spotify.com/api/token")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")

            val params = "grant_type=authorization_code" +
                    "&client_id=$clientId" +
                    "&code=$code" +
                    "&redirect_uri=mboxstream://spotify-callback" +
                    "&code_verifier=$verifier"

            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(params)
                writer.flush()
            }

            if (conn.responseCode in 200..299) {
                val jsonStr = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(jsonStr)
                val accessToken = json.optString("access_token")
                val refreshToken = json.optString("refresh_token")

                getPrefs(context).edit()
                    .putString(KEY_ACCESS_TOKEN, accessToken)
                    .putString(KEY_REFRESH_TOKEN, refreshToken)
                    .apply()
                return@withContext true
            } else {
                Log.e(TAG, "Spotify token exchange error: ${conn.responseCode} ${conn.responseMessage}")
                return@withContext false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Spotify token exchange exception: ${e.message}", e)
            return@withContext false
        }
    }

    suspend fun readViaApi(
        accessToken: String,
        playlistId: String
    ): SpotifyPlaylistResult = withContext(Dispatchers.IO) {
        val items = mutableListOf<ImportRow>()
        var nextUrl: String? = "https://api.spotify.com/v1/playlists/$playlistId/items?limit=100"
        var playlistName = "Spotify Playlist"

        while (!nextUrl.isNullOrBlank()) {
            val conn = URL(nextUrl).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("Authorization", "Bearer $accessToken")

            if (conn.responseCode in 200..299) {
                val jsonStr = conn.inputStream.bufferedReader().readText()
                val root = JSONObject(jsonStr)

                if (playlistName == "Spotify Playlist") {
                    val name = root.optString("name")
                    if (name.isNotBlank()) playlistName = name
                }

                val itemsArray = root.optJSONArray("items") ?: JSONObject().optJSONArray("items")
                val array = itemsArray ?: root.optJSONObject("tracks")?.optJSONArray("items")

                if (array != null) {
                    for (i in 0 until array.length()) {
                        val itemObj = array.optJSONObject(i) ?: continue
                        val trackObj = itemObj.optJSONObject("item") ?: itemObj.optJSONObject("track") ?: continue

                        val title = trackObj.optString("name", "Unknown Title")
                        val artistsArray = trackObj.optJSONArray("artists")
                        val artistsList = mutableListOf<String>()
                        if (artistsArray != null) {
                            for (j in 0 until artistsArray.length()) {
                                val aObj = artistsArray.optJSONObject(j)
                                val aName = aObj?.optString("name")
                                if (!aName.isNullOrBlank()) artistsList.add(aName)
                            }
                        }

                        val albumObj = trackObj.optJSONObject("album")
                        val albumName = albumObj?.optString("name") ?: ""
                        val durationMs = trackObj.optLong("duration_ms", 0L).let { if (it > 0) it else null }

                        val externalIds = trackObj.optJSONObject("external_ids")
                        val isrc = externalIds?.optString("isrc")?.uppercase() ?: ""

                        val externalUrls = trackObj.optJSONObject("external_urls")
                        val spotifyUrl = externalUrls?.optString("spotify") ?: ""

                        items.add(
                            ImportRow(
                                position = items.size + 1,
                                title = title,
                                artists = artistsList,
                                album = albumName,
                                durationMs = durationMs,
                                isrc = isrc,
                                sourceUrl = spotifyUrl,
                                videoId = "",
                                matchStatus = "",
                                matchScore = null,
                                keep = true,
                                versionTag = TitleNormalizer.versionTag(title)
                            )
                        )
                    }
                }

                nextUrl = if (root.has("next") && !root.isNull("next")) root.getString("next") else null
            } else if (conn.responseCode == 401 || conn.responseCode == 403) {
                throw IllegalStateException("Spotify authentication expired or unauthorized")
            } else {
                throw RuntimeException("Spotify API error: ${conn.responseCode}")
            }
        }

        SpotifyPlaylistResult(
            playlistName = playlistName,
            items = items
        )
    }

    suspend fun read(
        context: Context,
        playlistUrl: String
    ): SpotifyPlaylistResult = withContext(Dispatchers.IO) {
        val playlistId = extractPlaylistId(playlistUrl)
        if (playlistId.isBlank()) {
            throw IllegalArgumentException("Invalid Spotify playlist URL")
        }

        // Step 1: Try pathfinder GraphQL API (reads ALL pages with no login)
        try {
            val pathfinderRes = SpotifyPathfinderReader.read(playlistId)
            if (pathfinderRes.items.isNotEmpty()) {
                val dupRes = SpotifyDuplicateAnalyzer.analyze(pathfinderRes.items)
                val viaStr = if (pathfinderRes.pageCount > 1) "pathfinder+pages" else "pathfinder"
                Log.i(TAG, "MBoxStream import source=spotify via=$viaStr playlist=$playlistId items=${pathfinderRes.items.size}")
                return@withContext SpotifyPlaylistResult(
                    playlistName = pathfinderRes.playlistName,
                    items = dupRes.deduplicatedRows,
                    groupsCount = dupRes.groups.size
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Spotify pathfinder reader failed: ${e.message}")
        }

        // Step 2: Try developer API if Client ID is configured
        val accessToken = getPrefs(context).getString(KEY_ACCESS_TOKEN, "") ?: ""
        if (accessToken.isNotBlank()) {
            try {
                val apiResult = readViaApi(accessToken, playlistId)
                if (apiResult.items.isNotEmpty()) {
                    val dupRes = SpotifyDuplicateAnalyzer.analyze(apiResult.items)
                    Log.i(TAG, "MBoxStream import source=spotify via=api playlist=$playlistId items=${apiResult.items.size}")
                    return@withContext SpotifyPlaylistResult(
                        playlistName = apiResult.playlistName,
                        items = dupRes.deduplicatedRows,
                        groupsCount = dupRes.groups.size
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Spotify API fetch failed, trying embed page: ${e.message}")
            }
        }

        // Step 3: Try embed page fallback (first page)
        try {
            val embedRes = SpotifyEmbedReader.read(playlistId)
            if (embedRes.items.isNotEmpty()) {
                val dupRes = SpotifyDuplicateAnalyzer.analyze(embedRes.items)
                Log.i(TAG, "MBoxStream import source=spotify via=embed playlist=$playlistId items=${embedRes.items.size}")
                return@withContext SpotifyPlaylistResult(
                    playlistName = embedRes.playlistName,
                    items = dupRes.deduplicatedRows,
                    groupsCount = dupRes.groups.size
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Spotify embed fetch failed: ${e.message}")
        }

        Log.w(TAG, "Spotify direct fetch error: Spotify Client ID or login required")
        throw IllegalStateException("Spotify playlists need your own Spotify developer app (Settings ▸ Import), or export the playlist to CSV and pick the file.")
    }
}
