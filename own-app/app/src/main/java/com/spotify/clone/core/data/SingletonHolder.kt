package com.spotify.clone.core.data

/**
 * Correct double-checked-locking holder: the factory runs at most once even when many threads race,
 * and every caller sees the same instance. (The previous inline pattern skipped the inner null
 * check, so a second thread entering the lock built a duplicate.)
 */
internal class SingletonHolder<T : Any> {
    @Volatile
    private var instance: T? = null

    fun get(create: () -> T): T =
        instance ?: synchronized(this) {
            instance ?: create().also { instance = it }
        }

    internal fun resetForTests() {
        synchronized(this) { instance = null }
    }
}
