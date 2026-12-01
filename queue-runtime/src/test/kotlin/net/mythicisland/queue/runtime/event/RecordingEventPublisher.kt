package net.mythicisland.queue.runtime.event

import build.buf.gen.mythicisland.queue.v1.MatchReleaseReason
import build.buf.gen.mythicisland.queue.v1.TicketDeleteReason
import net.mythicisland.queue.shared.match.Match
import net.mythicisland.queue.shared.match.MatchState
import net.mythicisland.queue.shared.ticket.Ticket
import net.mythicisland.queue.shared.ticket.TicketState
import net.mythicisland.queue.shared.type.QueueType
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

class RecordingEventPublisher : EventPublisher {

    val ticketStates: MutableList<Pair<Ticket, TicketState>> = CopyOnWriteArrayList()
    val deletedTickets: MutableList<Pair<Ticket, TicketDeleteReason>> = CopyOnWriteArrayList()
    val matchStates: MutableList<Pair<String, MatchState>> = CopyOnWriteArrayList()
    val transfers: MutableList<Transfer> = CopyOnWriteArrayList()
    val releasedMatches: MutableList<Pair<Match, MatchReleaseReason>> = CopyOnWriteArrayList()

    fun statesOf(matchId: String): List<MatchState> = matchStates.filter { it.first == matchId }.map { it.second }

    override fun ticketCreated(ticket: Ticket) = Unit

    override fun ticketStateChanged(ticket: Ticket, previous: TicketState) {
        ticketStates.add(ticket to previous)
    }

    override fun ticketUpdated(ticket: Ticket, previousProperties: Map<String, String>) = Unit

    override fun ticketDeleted(ticket: Ticket, reason: TicketDeleteReason) {
        deletedTickets.add(ticket to reason)
    }

    override fun matchCreated(match: Match) = Unit

    override fun matchStateChanged(match: Match, previous: Match) {
        matchStates.add(match.id to match.state)
    }

    override fun matchTransferred(match: Match, transferred: List<UUID>, missing: List<UUID>) {
        transfers.add(Transfer(match.id, transferred, missing))
    }

    override fun matchReleased(match: Match, reason: MatchReleaseReason) {
        releasedMatches.add(match to reason)
    }

    override fun queueTypeCreated(type: QueueType) = Unit

    override fun queueTypeUpdated(type: QueueType, previous: QueueType) = Unit

    override fun queueTypeDeleted(type: QueueType) = Unit

    data class Transfer(val matchId: String, val transferred: List<UUID>, val missing: List<UUID>)

}
