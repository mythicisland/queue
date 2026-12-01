package net.mythicisland.queue.runtime.type

import net.mythicisland.queue.shared.type.MatchConfig
import net.mythicisland.queue.shared.type.QueueType
import net.mythicisland.queue.shared.type.ServerConfig
import net.mythicisland.queue.shared.type.SharedMode
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QueueTypeValidatorTest {

    private val valid = QueueType(
        name = "bedwars",
        server = ServerConfig(group = "bedwars"),
        match = MatchConfig(minPlayers = 2, maxPlayers = 8),
    )

    @Test
    fun `accepts a valid queue type`() {
        assertEquals(emptyList(), QueueTypeValidator.validate(valid))
    }

    @Test
    fun `rejects names that can not be used as keys`() {
        for (name in listOf("", "-bedwars", "bed wars", "bed.wars", "a".repeat(65))) {
            assertEquals(1, QueueTypeValidator.validate(valid.copy(name = name)).size, name)
        }
    }

    @Test
    fun `accepts names with letters, digits, dashes and underscores`() {
        assertEquals(emptyList(), QueueTypeValidator.validate(valid.copy(name = "Bedwars_4x4-ranked")))
    }

    @Test
    fun `requires a group`() {
        val type = valid.copy(server = ServerConfig(group = ""))

        assertEquals(1, QueueTypeValidator.validate(type).size)
    }

    @Test
    fun `requires max players`() {
        val type = valid.copy(match = MatchConfig(minPlayers = 2))

        assertEquals(1, QueueTypeValidator.validate(type).size)
    }

    @Test
    fun `rejects min players above max players`() {
        val type = valid.copy(match = MatchConfig(minPlayers = 9, maxPlayers = 8))

        assertEquals(1, QueueTypeValidator.validate(type).size)
    }

    @Test
    fun `accepts min players equal to max players`() {
        val type = valid.copy(match = MatchConfig(minPlayers = 8, maxPlayers = 8))

        assertEquals(emptyList(), QueueTypeValidator.validate(type))
    }

    @Test
    fun `rejects a max wait that is not positive`() {
        val type = valid.copy(match = valid.match.copy(maxWait = Duration.ZERO))

        assertEquals(1, QueueTypeValidator.validate(type).size)
    }

    @Test
    fun `rejects a group used by shared and exclusive queue types`() {
        val shared = valid.copy(name = "bedwars-shared", server = ServerConfig(group = "bedwars", shared = SharedMode()))

        assertEquals(1, QueueTypeValidator.validateGroups(listOf(valid, shared)).size)
    }

    @Test
    fun `accepts shared and exclusive queue types in different groups`() {
        val shared = valid.copy(name = "skywars", server = ServerConfig(group = "skywars", shared = SharedMode()))

        assertEquals(emptyList(), QueueTypeValidator.validateGroups(listOf(valid, shared)))
    }

    @Test
    fun `collects every problem`() {
        val type = QueueType(name = "broken")

        assertTrue(QueueTypeValidator.validate(type).size >= 3)
    }

}
