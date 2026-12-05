package fr.uga.miage.jpa.reactive.connection

import java.time.Duration

/**
 * @author nicomr70
 */
interface TransactionDefinition {
    fun <T> getAttribute(option: Option<T>): T?

    companion object {
        val ISOLATION_LEVEL: Option<IsolationLevel> = Option.valueOf("isolationLevel")

        val READ_ONLY: Option<Boolean> = Option.valueOf("readOnly")

        val NAME: Option<String> = Option.valueOf("name")

        val LOCK_WAIT_TIMEOUT: Option<Duration> = Option.valueOf("lockWaitTimeout")
    }
}
