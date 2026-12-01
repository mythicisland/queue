package net.mythicisland.queue.api.type

import java.time.Duration

/**
 * How matches of a queue type are put together.
 *
 * A match starts once [minPlayers] are found and either [maxPlayers] is reached or [fillTime] ran out.
 * A ticket can have at most [maxPlayers] players.
 *
 * A ticket stops searching in this queue type once it waited [maxWait], `null` means no limit.
 * It is deleted once it doesn't search in any of its queue types anymore.
 */
data class MatchConfig(
    val minPlayers: Int,
    val maxPlayers: Int,
    val fillTime: Duration,
    val countdown: Duration,
    val maxWait: Duration? = null,
)
