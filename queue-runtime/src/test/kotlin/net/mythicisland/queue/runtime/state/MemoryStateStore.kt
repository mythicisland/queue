package net.mythicisland.queue.runtime.state

import java.util.concurrent.ConcurrentHashMap

class MemoryStateStore : StateStore {

    private val entries = ConcurrentHashMap<String, ByteArray>()

    override fun load(): List<ByteArray> = entries.values.toList()

    override fun put(key: String, value: ByteArray) {
        entries[key] = value
    }

    override fun delete(key: String) {
        entries.remove(key)
    }

    override fun retryFailed() = Unit

}
