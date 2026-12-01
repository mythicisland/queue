package net.mythicisland.queue.runtime.type

import net.mythicisland.queue.shared.type.QueueType

object QueueTypeValidator {

    private val regex = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")

    fun validate(type: QueueType): List<String> {
        val server = type.server
        val shared = server.shared
        val capacity = shared?.capacity
        val match = type.match
        val maxWait = match.maxWait
        val problems = mutableListOf<String>()

        if (!regex.matches(type.name)) {
            problems += "name must be 1 to 64 letters, digits, - or _ and start with a letter or digit"
        }
        if (server.group.isBlank()) {
            problems += "server.group must be set"
        }
        if (!server.allocationTimeout.isPositive) {
            problems += "server.allocation_timeout must be positive"
        }
        if (shared != null && !shared.acceptTimeout.isPositive) {
            problems += "server.shared.accept_timeout must be positive"
        }
        if (capacity != null && capacity < 1) {
            problems += "server.shared.capacity must be at least 1"
        }

        if (match.minPlayers < 1) {
            problems += "match.min_players must be at least 1"
        }
        if (match.maxPlayers < 1) {
            problems += "match.max_players must be at least 1"
        }
        if (match.maxPlayers >= 1 && match.minPlayers > match.maxPlayers) {
            problems += "match.min_players must not be larger than match.max_players"
        }
        if (match.fillTime.isNegative) {
            problems += "match.fill_time must not be negative"
        }
        if (match.countdown.isNegative) {
            problems += "match.countdown must not be negative"
        }
        if (maxWait != null && !maxWait.isPositive) {
            problems += "match.max_wait must be positive"
        }

        return problems
    }

    fun validateGroups(types: Collection<QueueType>): List<String> =
        types.groupBy { it.server.group }
            .filterValues { group -> group.any { it.server.shared != null } && group.any { it.server.shared == null } }
            .keys
            .map { "server.group $it must not be used by shared and exclusive queue types at the same time" }

}
