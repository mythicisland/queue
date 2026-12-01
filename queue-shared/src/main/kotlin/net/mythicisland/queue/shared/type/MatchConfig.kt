package net.mythicisland.queue.shared.type

import build.buf.gen.mythicisland.queue.v1.matchConfig
import net.mythicisland.queue.shared.toJavaDuration
import net.mythicisland.queue.shared.toProto
import java.time.Duration
import build.buf.gen.mythicisland.queue.v1.MatchConfig as MatchConfigProto

data class MatchConfig(
    val minPlayers: Int = 0,
    val maxPlayers: Int = 0,
    val fillTime: Duration = Duration.ZERO,
    val countdown: Duration = Duration.ZERO,
    val maxWait: Duration? = null,
) {

    fun toProto(): MatchConfigProto = matchConfig {
        minPlayers = this@MatchConfig.minPlayers
        maxPlayers = this@MatchConfig.maxPlayers
        fillTime = this@MatchConfig.fillTime.toProto()
        countdown = this@MatchConfig.countdown.toProto()
        if (this@MatchConfig.maxWait != null) {
            maxWait = this@MatchConfig.maxWait.toProto()
        }
    }

    companion object {
        fun fromProto(proto: MatchConfigProto): MatchConfig = MatchConfig(
            minPlayers = proto.minPlayers,
            maxPlayers = proto.maxPlayers,
            fillTime = proto.fillTime.toJavaDuration(),
            countdown = proto.countdown.toJavaDuration(),
            maxWait = if (proto.hasMaxWait()) proto.maxWait.toJavaDuration() else null,
        )
    }

}
