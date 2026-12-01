package net.mythicisland.queue.runtime.match

import net.mythicisland.queue.shared.ticket.Ticket
import net.mythicisland.queue.shared.type.QueueType
import java.time.Instant

object TicketSelector {

    fun select(type: QueueType, searching: List<Ticket>, now: Instant): List<Ticket>? {
        val config = type.match
        val selected = mutableListOf<Ticket>()

        for (ticket in searching.filter { it.isSearchingIn(type, now) }.sortedBy { it.createdAt }) {
            if (players(selected) == config.maxPlayers) {
                break
            }
            if (players(selected) + ticket.getPlayerCount() > config.maxPlayers) {
                continue
            }
            selected.add(ticket)
        }

        val players = players(selected)
        if (players < config.minPlayers) {
            return null
        }
        if (players == config.maxPlayers) {
            return selected.toList()
        }

        val playerCounts = selected.runningFold(0) { sum, ticket -> sum + ticket.getPlayerCount() }.drop(1)
        val reachedMinWith = selected.take(playerCounts.indexOfFirst { it >= config.minPlayers } + 1)
        val reachedMinAt = reachedMinWith.maxOf { it.createdAt }

        return if (now.isBefore(reachedMinAt.plus(config.fillTime))) null else selected.toList()
    }

    private fun players(tickets: List<Ticket>): Int = tickets.sumOf { it.getPlayerCount() }

}
