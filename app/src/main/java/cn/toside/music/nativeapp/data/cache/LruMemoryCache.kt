package cn.toside.music.nativeapp.data.cache

import java.util.Collections
import java.util.LinkedHashMap

/**
 * Thread-safe In-Memory LRU (Least Recently Used) Cache with O(1) reads and writes.
 * Backed by access-ordered LinkedHashMap. Automatically evicts eldest entry when exceeding maxEntries.
 */
class LruMemoryCache<K : Any, V : Any>(
    val maxEntries: Int = 100
) {
    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    private val map: MutableMap<K, V> = Collections.synchronizedMap(
        object : LinkedHashMap<K, V>(maxEntries, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean {
                return size > maxEntries
            }
        }
    )

    fun get(key: K): V? = map[key]

    fun put(key: K, value: V) {
        map[key] = value
    }

    fun remove(key: K): V? = map.remove(key)

    fun clear() {
        map.clear()
    }

    fun size(): Int = map.size

    fun snapshot(): Map<K, V> = synchronized(map) { LinkedHashMap(map) }
}
