package net.mythicisland.queue.runtime.event

import build.buf.gen.mythicisland.queue.v1.*
import com.google.protobuf.Message
import io.nats.client.Connection
import net.mythicisland.queue.shared.event.Subjects
import net.mythicisland.queue.shared.logger.Field
import net.mythicisland.queue.shared.logger.LoggerFactory
import net.mythicisland.queue.shared.match.Match
import net.mythicisland.queue.shared.ticket.Ticket
import net.mythicisland.queue.shared.ticket.TicketState
import net.mythicisland.queue.shared.type.QueueType
import java.util.UUID

class NatsEventPublisher(private val nats: Connection) : EventPublisher {

    private val logger = LoggerFactory.getLogger(NatsEventPublisher::class)

    override fun ticketCreated(ticket: Ticket) = publish(
        Subjects.TICKET_CREATED,
        ticketCreatedEvent { this.ticket = ticket.toProto() },
    )

    override fun ticketStateChanged(ticket: Ticket, previous: TicketState) = publish(
        Subjects.TICKET_STATE_CHANGED,
        ticketStateChangedEvent {
            this.ticket = ticket.toProto()
            this.previousState = previous.toProto()
        },
    )

    override fun ticketUpdated(ticket: Ticket, previousProperties: Map<String, String>) = publish(
        Subjects.TICKET_UPDATED,
        ticketUpdatedEvent {
            this.ticket = ticket.toProto()
            this.previousProperties.putAll(previousProperties)
        },
    )

    override fun ticketDeleted(ticket: Ticket, reason: TicketDeleteReason) = publish(
        Subjects.TICKET_DELETED,
        ticketDeletedEvent {
            this.ticket = ticket.toProto()
            this.reason = reason
        },
    )

    override fun matchCreated(match: Match) = publishMatch(
        match,
        Subjects.MATCH_CREATED,
        matchCreatedEvent { this.match = match.toProto() },
    )

    override fun matchStateChanged(match: Match, previous: Match) = publishMatch(
        match,
        Subjects.MATCH_STATE_CHANGED,
        matchStateChangedEvent {
            this.match = match.toProto()
            this.previousState = previous.state.toProto()
        },
        previous.assignment?.serverId,
    )

    override fun matchTransferred(match: Match, transferred: List<UUID>, missing: List<UUID>) = publishMatch(
        match,
        Subjects.MATCH_TRANSFERRED,
        matchTransferredEvent {
            this.match = match.toProto()
            this.transferredPlayerIds += transferred.map(UUID::toString)
            this.missingPlayerIds += missing.map(UUID::toString)
        },
    )

    override fun matchReleased(match: Match, reason: MatchReleaseReason) = publishMatch(
        match,
        Subjects.MATCH_RELEASED,
        matchReleasedEvent {
            this.match = match.toProto()
            this.reason = reason
        },
    )

    override fun queueTypeCreated(type: QueueType) = publish(
        Subjects.QUEUE_TYPE_CREATED,
        queueTypeCreatedEvent { this.queueType = type.toProto() },
    )

    override fun queueTypeUpdated(type: QueueType, previous: QueueType) = publish(
        Subjects.QUEUE_TYPE_UPDATED,
        queueTypeUpdatedEvent {
            this.queueType = type.toProto()
            this.previous = previous.toProto()
        },
    )

    override fun queueTypeDeleted(type: QueueType) = publish(
        Subjects.QUEUE_TYPE_DELETED,
        queueTypeDeletedEvent { this.queueType = type.toProto() },
    )

    private fun publishMatch(match: Match, subject: String, event: Message, previousServerId: String? = null) {
        publish(subject, event)

        val serverId = match.assignment?.serverId
        if (serverId != null) {
            publish(Subjects.server(serverId, subject), event)
        }
        if (previousServerId != null && previousServerId != serverId) {
            publish(Subjects.server(previousServerId, subject), event)
        }
    }

    private fun publish(subject: String, event: Message) {
        try {
            nats.publish(subject, event.toByteArray())
        } catch (e: Exception) {
            logger.error("Failed to publish event", Field("subject", subject), Field.error(e))
        }
    }

}
