package fr.uga.miage.jpa.reactive.connection

import org.hibernate.reactive.stage.Stage
import org.springframework.transaction.reactive.TransactionSynchronizationManager
import reactor.core.publisher.Mono

object TransactionUtils {
    fun isTransactionAvailable(sessionFactory: Stage.SessionFactory): Mono<Boolean> {
        return TransactionSynchronizationManager.forCurrentTransaction()
            .mapNotNull { tsm -> tsm.getResource(sessionFactory) }
            .filter { obj -> obj is ConnectionHolder }
            .onErrorResume { Mono.empty() }
            .map { true }
            .defaultIfEmpty(false)
    }
}
