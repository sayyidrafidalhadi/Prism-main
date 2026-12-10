package com.qorvode.meliqo

import androidx.room.Room
import com.qorvode.meliqo.data.db.MeliqoDatabase
import com.qorvode.meliqo.data.imports.HistoryImporter
import com.qorvode.meliqo.data.imports.ImportKeys
import com.qorvode.meliqo.data.imports.ImportSource
import com.qorvode.meliqo.data.imports.LibraryJob
import com.qorvode.meliqo.data.imports.LibraryPlaylist
import com.qorvode.meliqo.data.imports.LibraryTrack
import com.qorvode.meliqo.data.imports.MatchResult
import com.qorvode.meliqo.data.imports.MatchStatus
import com.qorvode.meliqo.data.imports.ParsedLibrary
import com.qorvode.meliqo.data.imports.ParsedPlay
import com.qorvode.meliqo.data.model.ArtistRef
import com.qorvode.meliqo.data.model.Song
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * #541 (1.8.8.5): the Spotify import, for a listener with hundreds of songs in "Needs a look": "Take the best match for
 * all" gives every waiting song its first match at once, and the import lets them untick playlists, which then
 * don't come in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TakeBestForAllTest {
    private val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), MeliqoDatabase::class.java).allowMainThreadQueries().build()
    private val importer = HistoryImporter(db)

    @After fun close() = db.close()

    private fun song(id: String, title: String, artist: String) = Song(id, title, listOf(ArtistRef(artist, null)), null, 200)

    @Test fun fiveHundredWaitingSongsAllGetTheirFirstMatch() = runBlocking {
        val n = 500
        val session = importer.session(ImportSource.SPOTIFY)
        (0 until n).forEach { i -> session.add(ParsedPlay(1_700_000_000_000L + i * 60_000L, 200_000, "Song $i", "Artist $i")) }
        // And one the matcher found nothing for: it has no match to take, so it stays waiting.
        session.add(ParsedPlay(1_600_000_000_000L, 200_000, "Lost song", "Nobody"))
        session.finish()
        (0 until n).forEach { i ->
            val m = db.imports().match(ImportKeys.songKey("Song $i", "Artist $i"))!!
            val best = song("best$i", "Song $i", "Artist $i")
            val other = song("other$i", "Song $i (Live)", "Artist $i")
            importer.applyMatch(m, MatchResult(MatchStatus.REVIEW, best, listOf(best, other)))
        }
        val lost = db.imports().match(ImportKeys.songKey("Lost song", "Nobody"))!!
        importer.applyMatch(lost, MatchResult(MatchStatus.REVIEW, null, emptyList()))
        assertEquals(n + 1, db.imports().reviewFlow().first().size)

        val taken = importer.takeBest(db.imports().reviewFlow().first())

        assertEquals(n, taken)
        (0 until n).forEach { i ->
            val m = db.imports().match(ImportKeys.songKey("Song $i", "Artist $i"))!!
            assertEquals(MatchStatus.FIXED.name, m.status)
            assertEquals("best$i", m.matchedId)
        }
        assertEquals("only the one with nothing to take waits", listOf(lost.songKey), db.imports().reviewFlow().first().map { it.songKey })
    }

    @Test fun anUntickedPlaylistIsNotBrought() {
        fun track(t: String) = LibraryTrack(t, "Someone")
        val lib = ParsedLibrary(
            playlists = listOf(
                LibraryPlaylist("Gym", listOf(track("A"), track("B"))),
                LibraryPlaylist("Old stuff", listOf(track("C"))),
                // Spotify lets two playlists share a name: each is ticked on its own.
                LibraryPlaylist("Gym", listOf(track("D"))),
            ),
        )
        val choice = LibraryJob.LibraryChoice(skipPlaylists = setOf(1, 2))
        val brought = choice.applyTo(lib)
        assertEquals(listOf("Gym"), brought.playlists.map { it.name })
        val job = LibraryJob().plus(brought, choice)
        assertEquals(listOf("Gym"), job.playlists.map { it.name })
        assertTrue("its songs aren't waited on", job.keys.none { it == track("C").key || it == track("D").key })
        // Nothing unticked: all of them, as before.
        assertEquals(3, LibraryJob.LibraryChoice().applyTo(lib).playlists.size)
    }
}
