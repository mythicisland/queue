package net.mythicisland.queue.runtime.match

import app.simplecloud.api.server.ServerState
import app.simplecloud.api.testing.TestCloud
import app.simplecloud.api.testing.player.TestPlayer
import app.simplecloud.api.testing.server.TestServer
import build.buf.gen.mythicisland.queue.v1.MatchReleaseReason
import build.buf.gen.mythicisland.queue.v1.TicketDeleteReason
import io.opentelemetry.api.OpenTelemetry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.mythicisland.queue.runtime.event.RecordingEventPublisher
import net.mythicisland.queue.runtime.metrics.QueueMetrics
import net.mythicisland.queue.runtime.server.ServerAllocator
import net.mythicisland.queue.runtime.server.ServerRegistry
import net.mythicisland.queue.runtime.state.MemoryStateStore
import net.mythicisland.queue.runtime.ticket.TicketStore
import net.mythicisland.queue.runtime.transfer.PlayerTransferService
import net.mythicisland.queue.runtime.type.QueueTypeRegistry
import net.mythicisland.queue.shared.match.Match
import net.mythicisland.queue.shared.match.MatchState
import net.mythicisland.queue.shared.ticket.Ticket
import net.mythicisland.queue.shared.ticket.TicketState
import net.mythicisland.queue.shared.type.MatchConfig
import net.mythicisland.queue.shared.type.QueueType
import net.mythicisland.queue.shared.type.ServerConfig
import net.mythicisland.queue.shared.type.SharedMode
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class MatchReconcilerTest {

    private val cloud = TestCloud.create()
    private val group = cloud.createGroup(GROUP)
    private val types = QueueTypeRegistry()
    private val ticketStore = TicketStore(MemoryStateStore())
    private val matchStore = MatchStore(MemoryStateStore())
    private val registry = ServerRegistry(cloud.api(), types)
    private val allocator = ServerAllocator(cloud.api(), types, registry, matchStore)
    private val events = RecordingEventPublisher()
    private val reconciler = MatchReconciler(
        types,
        ticketStore,
        matchStore,
        registry,
        allocator,
        PlayerTransferService(cloud.api()),
        events,
        QueueMetrics(OpenTelemetry.noop().getMeter("test")),
    )

    @AfterTest
    fun close() {
        runBlocking { reconciler.shutdown() }
        cloud.close()
    }

    @Test
    fun `an exclusive match takes an available server and starts the countdown`() = runBlocking<Unit> {
        val type = exclusive()
        val server = startServer()
        val match = match(type, tickets(type, 2))

        reconciler.reconcile()

        val counting = assertNotNull(matchStore.get(match.id))
        assertEquals(MatchState.COUNTDOWN, counting.state)
        assertEquals(server.serverId, counting.assignment?.serverId)
        assertEquals(ServerState.INGAME, server.state)
        assertTrue(match.tickets.all { ticketStore.get(it.id)?.state == TicketState.ASSIGNED })
    }

    @Test
    fun `an exclusive match never takes a server that is already in game`() = runBlocking<Unit> {
        val type = exclusive()
        startServer(ServerState.INGAME)
        val match = match(type, tickets(type, 2))

        reconciler.reconcile()

        assertEquals(MatchState.ALLOCATING, matchStore.get(match.id)?.state)
    }

    @Test
    fun `a waiting match requests a new server when none is free`() = runBlocking<Unit> {
        val type = exclusive()
        startServer(ServerState.INGAME)
        match(type, tickets(type, 2))

        reconciler.reconcile()

        assertEquals(2, group.servers.size)
    }

    @Test
    fun `a match fails after the allocation timeout and its tickets search again`() = runBlocking<Unit> {
        val type = exclusive()
        startServer()
        val match = match(type, tickets(type, 2), createdAt = Instant.now().minusSeconds(61))

        reconciler.reconcile()

        assertNull(matchStore.get(match.id))
        assertEquals(listOf(MatchState.FAILED), events.statesOf(match.id))
        assertTrue(match.tickets.all { isSearching(it) })
    }

    @Test
    fun `a match is cancelled when a ticket leaves and too few players are left`() = runBlocking<Unit> {
        val type = exclusive()
        val (leaving, staying) = tickets(type, 2)
        val match = match(type, listOf(leaving, staying))

        ticketStore.remove(leaving.id)
        reconciler.reconcile()

        assertNull(matchStore.get(match.id))
        assertEquals(listOf(MatchState.CANCELLED), events.statesOf(match.id))
        assertTrue(isSearching(staying))
    }

    @Test
    fun `a match keeps going without a ticket that left while enough players are left`() = runBlocking<Unit> {
        val type = exclusive(minPlayers = 2, maxPlayers = 3)
        val tickets = tickets(type, 3)
        val match = match(type, tickets)

        ticketStore.remove(tickets[0].id)
        reconciler.reconcile()

        val remaining = assertNotNull(matchStore.get(match.id))
        assertEquals(MatchState.ALLOCATING, remaining.state)
        assertEquals(tickets.drop(1).map { it.id }, remaining.tickets.map { it.id })
    }

    @Test
    fun `players are transferred and their tickets deleted when the countdown ends`() = runBlocking<Unit> {
        val type = exclusive()
        val server = startServer()
        val players = List(2) { player() }
        val match = match(type, players.map { ticket(type, it) })

        reconciler.reconcile()
        reconciler.reconcile(afterCountdown())
        awaitState(match.id, MatchState.COMPLETED)

        assertTrue(players.all { it.connectedServerName == server.name })
        assertTrue(ticketStore.all().isEmpty())
        assertEquals(2, events.deletedTickets.count { it.second == TicketDeleteReason.TICKET_DELETE_REASON_TRANSFERRED })
    }

    @Test
    fun `a ticket whose players could not be transferred searches again`() = runBlocking<Unit> {
        val type = exclusive()
        startServer()
        val online = ticket(type, player())
        val offline = ticket(type, cloud.createPlayer(UUID.randomUUID(), "offline"))
        val match = match(type, listOf(online, offline))

        reconciler.reconcile()
        reconciler.reconcile(afterCountdown())
        awaitState(match.id, MatchState.COMPLETED)

        assertNull(ticketStore.get(online.id))
        assertTrue(isSearching(offline))
        assertEquals(offline.playerIds, events.transfers.single().missing)
    }

    @Test
    fun `a countdown is cancelled and the server freed when too few players are left`() = runBlocking<Unit> {
        val type = exclusive()
        val server = startServer()
        val (leaving, staying) = tickets(type, 2)
        val match = match(type, listOf(leaving, staying))

        reconciler.reconcile()
        ticketStore.remove(leaving.id)
        reconciler.reconcile(afterCountdown())

        assertNull(matchStore.get(match.id))
        assertEquals(listOf(MatchState.COUNTDOWN, MatchState.CANCELLED), events.statesOf(match.id))
        assertEquals(ServerState.AVAILABLE, server.state)
        assertTrue(isSearching(staying))
    }

    @Test
    fun `a shared match is offered to a server with free capacity`() = runBlocking<Unit> {
        val type = shared()
        val server = startServer()
        val match = match(type, tickets(type, 2))

        reconciler.reconcile()

        val offered = assertNotNull(matchStore.get(match.id))
        assertEquals(MatchState.OFFERED, offered.state)
        assertEquals(server.serverId, offered.assignment?.serverId)
        assertTrue(match.id in assertNotNull(registry.get(server.serverId)).matches)
    }

    @Test
    fun `a shared match starts the countdown once the server accepts`() = runBlocking<Unit> {
        val type = shared()
        val server = startServer()
        val match = match(type, tickets(type, 2))

        reconciler.reconcile()
        val accepted = reconciler.accept(assertNotNull(matchStore.get(match.id)), server.serverId)

        assertEquals(MatchState.COUNTDOWN, accepted?.state)
        assertTrue(match.tickets.all { ticketStore.get(it.id)?.state == TicketState.ASSIGNED })
    }

    @Test
    fun `only the offered server can accept a match`() = runBlocking<Unit> {
        val type = shared()
        startServer()
        val match = match(type, tickets(type, 2))

        reconciler.reconcile()

        assertNull(reconciler.accept(assertNotNull(matchStore.get(match.id)), "other-server"))
        assertEquals(MatchState.OFFERED, matchStore.get(match.id)?.state)
    }

    @Test
    fun `a rejected match is never offered to the same server again`() = runBlocking<Unit> {
        val type = shared()
        val rejecting = startServer()
        val match = match(type, tickets(type, 2))

        reconciler.reconcile()
        reconciler.reject(assertNotNull(matchStore.get(match.id)), rejecting.serverId, "full")
        reconciler.reconcile()

        assertEquals(MatchState.ALLOCATING, matchStore.get(match.id)?.state)

        startServer()
        reconciler.reconcile()

        val offered = assertNotNull(matchStore.get(match.id))
        assertEquals(MatchState.OFFERED, offered.state)
        assertNotEquals(rejecting.serverId, offered.assignment?.serverId)
    }

    @Test
    fun `an offer that is not answered in time counts as rejected`() = runBlocking<Unit> {
        val type = shared(acceptTimeout = Duration.ofSeconds(10))
        val server = startServer()
        val match = match(type, tickets(type, 2))
        val now = Instant.now()

        reconciler.reconcile(now)
        reconciler.reconcile(now.plusSeconds(10))

        assertEquals(MatchState.ALLOCATING, matchStore.get(match.id)?.state)
        assertTrue(reconciler.isRejected(match.id, server.serverId))
    }

    @Test
    fun `a match in countdown fails when its server stops`() = runBlocking<Unit> {
        val type = exclusive()
        val server = startServer()
        val match = match(type, tickets(type, 2))

        reconciler.reconcile()
        reconciler.serverStopped(assertNotNull(registry.get(server.serverId)))

        assertNull(matchStore.get(match.id))
        assertEquals(listOf(MatchState.COUNTDOWN, MatchState.FAILED), events.statesOf(match.id))
        assertTrue(match.tickets.all { isSearching(it) })
    }

    @Test
    fun `a completed match is released when its server stops`() = runBlocking<Unit> {
        val type = exclusive()
        val server = startServer()
        val match = match(type, List(2) { ticket(type, player()) })

        reconciler.reconcile()
        reconciler.reconcile(afterCountdown())
        awaitState(match.id, MatchState.COMPLETED)
        reconciler.serverStopped(assertNotNull(registry.get(server.serverId)))

        assertNull(matchStore.get(match.id))
        assertEquals(MatchReleaseReason.MATCH_RELEASE_REASON_SERVER_STOPPED, events.releasedMatches.single().second)
    }

    @Test
    fun `a match of a deleted queue type is cancelled`() = runBlocking<Unit> {
        val type = exclusive()
        startServer()
        val match = match(type, tickets(type, 2))

        types.remove(type.name)
        reconciler.reconcile()

        assertNull(matchStore.get(match.id))
        assertEquals(listOf(MatchState.CANCELLED), events.statesOf(match.id))
        assertTrue(match.tickets.all { isSearching(it) })
    }

    @Test
    fun `recover lets tickets of a lost match search again`() = runBlocking<Unit> {
        val type = exclusive()
        val ticket = ticket(type, player())
        assertNotNull(ticketStore.claim(listOf(ticket.id), "lost-match"))

        reconciler.recover()

        assertTrue(isSearching(ticket))
    }

    private fun exclusive(minPlayers: Int = 2, maxPlayers: Int = 2): QueueType = register(
        QueueType(
            name = "exclusive",
            server = ServerConfig(group = GROUP),
            match = MatchConfig(minPlayers = minPlayers, maxPlayers = maxPlayers, countdown = COUNTDOWN),
        ),
    )

    private fun shared(acceptTimeout: Duration = Duration.ofSeconds(10)): QueueType = register(
        QueueType(
            name = "shared",
            server = ServerConfig(group = GROUP, shared = SharedMode(acceptTimeout = acceptTimeout, capacity = 2)),
            match = MatchConfig(minPlayers = 2, maxPlayers = 2, countdown = COUNTDOWN),
        ),
    )

    private fun register(type: QueueType): QueueType {
        types.put(type)
        return type
    }

    private suspend fun startServer(state: ServerState = ServerState.AVAILABLE): TestServer {
        val server = group.startServer()
        if (state != ServerState.AVAILABLE) {
            server.setState(state)
        }
        registry.load(setOf(GROUP))
        return server
    }

    private fun player(): TestPlayer {
        val id = UUID.randomUUID()
        return cloud.createPlayer(id, "player-${id.toString().take(8)}").login()
    }

    private suspend fun tickets(type: QueueType, count: Int): List<Ticket> = List(count) { ticket(type, player()) }

    private suspend fun ticket(type: QueueType, player: TestPlayer): Ticket {
        val ticket = Ticket(
            id = UUID.randomUUID().toString(),
            playerIds = listOf(player.uniqueId),
            queueTypes = listOf(type.name),
            state = TicketState.SEARCHING,
            createdAt = Instant.now(),
        )
        assertTrue(ticketStore.add(ticket))
        return ticket
    }

    private suspend fun match(type: QueueType, tickets: List<Ticket>, createdAt: Instant = Instant.now()): Match {
        val id = UUID.randomUUID().toString()
        val claimed = assertNotNull(ticketStore.claim(tickets.map { it.id }, id))
        val match = Match(id = id, queueType = type.name, tickets = claimed, state = MatchState.ALLOCATING, createdAt = createdAt)
        matchStore.add(match)
        return match
    }

    private fun isSearching(ticket: Ticket): Boolean {
        val current = ticketStore.get(ticket.id) ?: return false
        return current.state == TicketState.SEARCHING && current.matchId == null
    }

    private fun afterCountdown(): Instant = Instant.now().plus(COUNTDOWN).plusSeconds(1)

    private suspend fun awaitState(matchId: String, state: MatchState) = withTimeout(5.seconds) {
        while (matchStore.get(matchId)?.state != state) {
            delay(10.milliseconds)
        }
    }

    private companion object {
        const val GROUP = "game"
        val COUNTDOWN: Duration = Duration.ofSeconds(10)
    }

}
