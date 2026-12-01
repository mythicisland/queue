package net.mythicisland.queue.runtime.event

import build.buf.gen.mythicisland.queue.v1.MatchReleaseReason
import build.buf.gen.mythicisland.queue.v1.TicketDeleteReason
import net.mythicisland.queue.shared.match.Match
import net.mythicisland.queue.shared.ticket.Ticket
import net.mythicisland.queue.shared.ticket.TicketState
import net.mythicisland.queue.shared.type.QueueType
import java.util.UUID

interface EventPublisher {

    fun ticketCreated(ticket: Ticket)

    fun ticketStateChanged(ticket: Ticket, previous: TicketState)

    fun ticketUpdated(ticket: Ticket, previousProperties: Map<String, String>)

    fun ticketDeleted(ticket: Ticket, reason: TicketDeleteReason)

    fun matchCreated(match: Match)

    fun matchStateChanged(match: Match, previous: Match)

    fun matchTransferred(match: Match, transferred: List<UUID>, missing: List<UUID>)

    fun matchReleased(match: Match, reason: MatchReleaseReason)

    fun queueTypeCreated(type: QueueType)

    fun queueTypeUpdated(type: QueueType, previous: QueueType)

    fun queueTypeDeleted(type: QueueType)

}
