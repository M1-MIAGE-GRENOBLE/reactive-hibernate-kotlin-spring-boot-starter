package fr.uga.miage.jpa.reactive.connection

import org.hibernate.reactive.stage.Stage
import org.hibernate.reactive.stage.impl.StageSessionImpl
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.transaction.NoTransactionException
import org.springframework.transaction.reactive.TransactionSynchronizationManager
import reactor.core.publisher.Mono

object ConnectionFactoryUtils {

    fun releaseConnection(con: StageSessionImpl, connectionFactory: Stage.SessionFactory): Mono<Void> {
        return doReleaseConnection(con, connectionFactory)
            .onErrorMap { ex -> DataAccessResourceFailureException("Failed to close Hibernate Reactive session", ex) }
    }

    fun doReleaseConnection(connection: StageSessionImpl, connectionFactory: Stage.SessionFactory): Mono<Void> {
        return TransactionSynchronizationManager.forCurrentTransaction()
            .flatMap { synchronizationManager ->
                val conHolder = synchronizationManager.getResource(connectionFactory) as ConnectionHolder?
                if (conHolder != null && connectionEquals(conHolder, connection)) {
                    // It's the transactional Connection: Don't close it.
                    conHolder.released()
                    Mono.empty<Void>()
                } else {
                    Mono.defer { Mono.fromCompletionStage(connection.close()) }
                }
            }
            .onErrorResume(NoTransactionException::class.java) {
                Mono.defer { Mono.fromCompletionStage(connection.close()) }
            }
    }

    private fun connectionEquals(conHolder: ConnectionHolder, passedInCon: StageSessionImpl?): Boolean {
        if (!conHolder.hasConnection()) {
            return false
        }
        val heldCon = conHolder.connection
        // Explicitly check for identity too: for Connection handles that do not implement
        // "equals" properly).
        return heldCon === passedInCon || heldCon == passedInCon || getTargetConnection(heldCon) == passedInCon
    }

    fun getTargetConnection(con: StageSessionImpl?): StageSessionImpl? = con
}
