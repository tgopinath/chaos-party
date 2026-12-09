package com.chaosparty.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.chaosparty.app.data.db.ChaosDatabase
import com.chaosparty.app.data.repository.PartyRepository
import com.chaosparty.app.data.repository.PlayerDraft
import com.chaosparty.app.domain.engine.RoundRecord
import com.chaosparty.app.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PartyRepositoryTest {
    private lateinit var db: ChaosDatabase
    private lateinit var repo: PartyRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), ChaosDatabase::class.java).allowMainThreadQueries().build()
        repo = PartyRepository(db)
    }
    @After fun tearDown() = db.close()

    private suspend fun party(n: Int = 3, marathon: MarathonPlan? = null) =
        repo.createParty("Test", PartyType.FRIENDS, (1..n).map { PlayerDraft("P$it", "🦊", 0xFF8B5CF6) }, PartySettings(rounds = 2), marathon)

    private fun rec(seq: Int, points: Map<Long, Int>) = RoundRecord(seq, seq, 0, points, points.mapValues { "vote:x" }, "round $seq")

    @Test fun `creating a party stores players in order and makes it the active session`() = runTest {
        val id = party(4)
        val active = repo.observeActive().first()!!
        assertEquals(id, active.id)
        assertEquals(listOf("P1", "P2", "P3", "P4"), repo.players(id).map { it.name })
    }

    @Test fun `starting a new party ends the previous one`() = runTest {
        val a = party(); val b = party()
        assertEquals(PartySession.STATUS_ENDED, repo.session(a)!!.status)
        assertEquals(b, repo.observeActive().first()!!.id)
    }

    @Test fun `rounds are scored exactly once`() = runTest {
        val id = party()
        val ids = repo.players(id).map { it.id }
        repo.startPlay(id, GameId.MOST_LIKELY, "play-1")
        assertTrue(repo.recordRound(id, "play-1", GameId.MOST_LIKELY, rec(1, mapOf(ids[0] to 1, ids[1] to 1)), scoreTracking = true))
        assertFalse(repo.recordRound(id, "play-1", GameId.MOST_LIKELY, rec(1, mapOf(ids[0] to 1, ids[1] to 1)), scoreTracking = true))
        repo.recordRound(id, "play-1", GameId.MOST_LIKELY, rec(2, mapOf(ids[0] to 1)), scoreTracking = true)
        val st = repo.standings(id).associate { it.player.id to it.totalScore }
        assertEquals(2, st[ids[0]]); assertEquals(1, st[ids[1]]); assertEquals(0, st[ids[2]])
        assertEquals(mapOf(ids[0] to 2, ids[1] to 1, ids[2] to 0).filterValues { it > 0 }, repo.pointsForPlay("play-1").filterValues { it > 0 })
    }

    @Test fun `score tracking off records history but not totals`() = runTest {
        val id = party(); val p = repo.players(id).first().id
        repo.startPlay(id, GameId.MOST_LIKELY, "x")
        repo.recordRound(id, "x", GameId.MOST_LIKELY, rec(1, mapOf(p to 3)), scoreTracking = false)
        assertEquals(0, repo.standings(id).first { it.player.id == p }.totalScore)
    }

    @Test fun `completing a play awards wins to tied leaders only once`() = runTest {
        val id = party(); val ids = repo.players(id).map { it.id }
        repo.startPlay(id, GameId.TRUTH_OR_DARE, "p")
        val first = repo.completePlay(id, "p", mapOf(ids[0] to 3, ids[1] to 3, ids[2] to 1))
        val again = repo.completePlay(id, "p", mapOf(ids[0] to 3, ids[1] to 3, ids[2] to 1))
        assertTrue(first.firstCompletion); assertFalse(again.firstCompletion)
        val st = repo.standings(id).associateBy { it.player.id }
        assertEquals(1, st[ids[0]]!!.wins); assertEquals(1, st[ids[1]]!!.wins); assertEquals(0, st[ids[2]]!!.wins)
        assertEquals(1, st[ids[2]]!!.gamesPlayed)
        assertEquals(1, repo.session(id)!!.totalGames)
    }

    @Test fun `standings rank ties together`() = runTest {
        val id = party(); val ids = repo.players(id).map { it.id }
        repo.startPlay(id, GameId.MOST_LIKELY, "p")
        repo.recordRound(id, "p", GameId.MOST_LIKELY, rec(1, mapOf(ids[1] to 2, ids[2] to 2)), true)
        val ranks = repo.standings(id).associate { it.player.id to it.rank }
        assertEquals(1, ranks[ids[1]]); assertEquals(1, ranks[ids[2]]); assertEquals(3, ranks[ids[0]])
    }

    @Test fun `marathon advances once per game even with double taps`() = runTest {
        val id = party(marathon = MarathonPlan(listOf("truth_or_dare", "would_you_rather", "fastest_finger")))
        assertEquals(1, repo.advanceMarathon(id, 0)!!.index)
        assertEquals(1, repo.advanceMarathon(id, 0)!!.index) // stale tap ignored
        assertEquals(2, repo.advanceMarathon(id, 1)!!.index)
        assertTrue(repo.advanceMarathon(id, 2)!!.isFinished)
    }

    @Test fun `roster edits keep points for existing players`() = runTest {
        val id = party(); val ps = repo.players(id)
        repo.startPlay(id, GameId.MOST_LIKELY, "p")
        repo.recordRound(id, "p", GameId.MOST_LIKELY, rec(1, mapOf(ps[0].id to 5)), true)
        repo.updateRoster(id, listOf(
            PlayerDraft("Renamed", ps[0].avatar, ps[0].color, ps[0].id),
            PlayerDraft("New", "🐼", 0xFF35D6E8),
        ))
        val st = repo.standings(id)
        assertEquals(listOf("Renamed", "New"), st.sortedBy { it.rank }.map { it.player.name })
        assertEquals(5, st.first { it.player.name == "Renamed" }.totalScore)
    }

    @Test fun `ending and resetting a party`() = runTest {
        val id = party(); val p = repo.players(id).first().id
        repo.startPlay(id, GameId.MOST_LIKELY, "p")
        repo.recordRound(id, "p", GameId.MOST_LIKELY, rec(1, mapOf(p to 2)), true)
        repo.resetScores(id)
        assertEquals(0, repo.standings(id).sumOf { it.totalScore })
        repo.endParty(id)
        assertNull(repo.observeActive().first())
    }
}
