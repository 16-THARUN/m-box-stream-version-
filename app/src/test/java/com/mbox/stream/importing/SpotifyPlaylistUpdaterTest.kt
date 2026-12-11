package com.mbox.stream.importing

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.mbox.stream.csv.ImportRow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SpotifyPlaylistUpdaterTest {

    private val gson = Gson()

    @Test
    fun test251RemovalsPositionsHighestFirstAnd100PerBatch() = runBlocking {
        val duplicates = (1..251).map { pos ->
            ImportRow(
                position = pos,
                title = "Track $pos",
                artists = listOf("Artist"),
                album = "Album",
                durationMs = 200000L,
                isrc = "",
                sourceUrl = "spotify:track:id_$pos",
                videoId = "",
                matchStatus = "dup_spotify",
                matchScore = null,
                keep = false,
                spotifyTrackId = "id_$pos"
            )
        }

        val calledBatches = mutableListOf<List<Int>>()
        val snapshotsPassed = mutableListOf<String>()

        val fakeHttp: (String, String, String?, Map<String, String>) -> Pair<Int, String> = { url, method, body, _ ->
            if (url.contains("/v1/me")) {
                Pair(200, """{"id":"user_123"}""")
            } else if (url.contains("/playlists/p_123?fields=")) {
                Pair(200, """{"owner":{"id":"user_123"},"snapshot_id":"snap_000","name":"My Playlist"}""")
            } else if (url.contains("/playlists/p_123/items") && method == "DELETE") {
                val json = gson.fromJson(body, JsonObject::class.java)
                val items = json.getAsJsonArray("items")
                val positionsInBatch = items.map { it.asJsonObject.getAsJsonArray("positions")[0].asInt }
                calledBatches.add(positionsInBatch)

                val snap = json.get("snapshot_id")?.asString ?: ""
                snapshotsPassed.add(snap)

                val batchNum = calledBatches.size
                Pair(200, """{"snapshot_id":"snap_00$batchNum"}""")
            } else {
                Pair(200, "{}")
            }
        }

        val result = SpotifyPlaylistUpdater.updateOriginalPlaylist(
            context = null as android.content.Context?,
            playlistId = "p_123",
            playlistName = "My Playlist",
            duplicatesToRemove = duplicates,
            totalOriginalCount = 1000,
            httpExecutor = fakeHttp
        )

        assertTrue(result.success)
        assertEquals(3, calledBatches.size)

        // Batch 1: 100 items (positions 250 down to 151)
        assertEquals(100, calledBatches[0].size)
        assertEquals(250, calledBatches[0][0]) // 251 - 1 = 250 (highest first!)
        assertEquals(151, calledBatches[0][99])

        // Batch 2: 100 items (positions 150 down to 51)
        assertEquals(100, calledBatches[1].size)
        assertEquals(150, calledBatches[1][0])
        assertEquals(51, calledBatches[1][99])

        // Batch 3: 51 items (positions 50 down to 0)
        assertEquals(51, calledBatches[2].size)
        assertEquals(50, calledBatches[2][0])
        assertEquals(0, calledBatches[2][50])

        // Verify snapshot_id chaining
        assertEquals("snap_000", snapshotsPassed[0])
        assertEquals("snap_001", snapshotsPassed[1])
        assertEquals("snap_002", snapshotsPassed[2])
    }

    @Test
    fun test403StopsAfterFirstBatch() = runBlocking {
        val duplicates = (1..150).map { pos ->
            ImportRow(pos, "Track $pos", listOf("Artist"), "", 200000L, "", "spotify:track:id_$pos", "", null, "dup_spotify", false, "", "id_$pos")
        }

        var deleteCallCount = 0
        val fakeHttp: (String, String, String?, Map<String, String>) -> Pair<Int, String> = { url, method, _, _ ->
            if (url.contains("/v1/me")) Pair(200, """{"id":"user_123"}""")
            else if (url.contains("/playlists/p_123?fields=")) Pair(200, """{"owner":{"id":"user_123"},"snapshot_id":"snap_000"}""")
            else if (url.contains("/playlists/p_123/items") && method == "DELETE") {
                deleteCallCount++
                Pair(403, """{"error":{"status":403,"message":"User not registered in dev mode"}}""")
            } else Pair(200, "{}")
        }

        val result = SpotifyPlaylistUpdater.updateOriginalPlaylist(
            context = null as android.content.Context?,
            playlistId = "p_123",
            playlistName = "My Playlist",
            duplicatesToRemove = duplicates,
            totalOriginalCount = 500,
            httpExecutor = fakeHttp
        )

        assertFalse(result.success)
        assertTrue(result.is403Forbidden)
        assertEquals(1, deleteCallCount) // Stopped immediately after batch 1 failed 403!
    }

    @Test
    fun testUndoOrderLowestFirst() = runBlocking {
        val backupRecords = listOf(
            SpotifyBackupRecord("spotify:track:id_25", 24),
            SpotifyBackupRecord("spotify:track:id_10", 9),
            SpotifyBackupRecord("spotify:track:id_50", 49)
        )

        val restoredPositions = mutableListOf<Int>()
        val fakeHttp: (String, String, String?, Map<String, String>) -> Pair<Int, String> = { url, method, body, _ ->
            if (url.contains("/playlists/p_123/items") && method == "POST") {
                val json = gson.fromJson(body, JsonObject::class.java)
                if (json.has("position")) {
                    restoredPositions.add(json.get("position").asInt)
                } else {
                    restoredPositions.add(-1)
                }
                Pair(201, "{}")
            } else Pair(200, "{}")
        }

        val success = SpotifyPlaylistUpdater.undoUpdate(
            context = null as android.content.Context?,
            playlistId = "p_123",
            backupRecords = backupRecords,
            expectedRestoredCount = 3,
            httpExecutor = fakeHttp
        )

        assertTrue(success)
        // Undo must restore lowest positions first (9, then 24, then 49)
        assertEquals(listOf(9, 24, 49), restoredPositions)
    }

    @Test
    fun testSaveCleanCopy() = runBlocking {
        val keptRows = (1..150).map { pos ->
            ImportRow(pos, "Track $pos", listOf("Artist"), "", 200000L, "", "spotify:track:id_$pos", "", null, "auto", true, "", "id_$pos")
        }

        var createdName = ""
        var createdDesc = ""
        val addedBatches = mutableListOf<Int>()

        val fakeHttp: (String, String, String?, Map<String, String>) -> Pair<Int, String> = { url, method, body, _ ->
            if (url.contains("/me/playlists") && method == "POST") {
                val json = gson.fromJson(body, JsonObject::class.java)
                createdName = json.get("name")?.asString ?: ""
                createdDesc = json.get("description")?.asString ?: ""
                Pair(201, """{"id":"clean_123"}""")
            } else if (url.contains("/playlists/clean_123/items") && method == "POST") {
                val json = gson.fromJson(body, JsonObject::class.java)
                val uris = json.getAsJsonArray("uris")
                addedBatches.add(uris.size())
                Pair(201, "{}")
            } else Pair(200, "{}")
        }

        val result = SpotifyPlaylistUpdater.saveCleanCopy(
            context = null as android.content.Context?,
            playlistName = "My Playlist",
            keptRows = keptRows,
            httpExecutor = fakeHttp
        )

        assertTrue(result.success)
        assertEquals("My Playlist (clean)", createdName)
        assertEquals("Duplicates removed with m-Box Stream · clean-up algorithm by Tharun", createdDesc)
        assertEquals(listOf(100, 50), addedBatches) // 150 items split into 100 + 50
    }
}
