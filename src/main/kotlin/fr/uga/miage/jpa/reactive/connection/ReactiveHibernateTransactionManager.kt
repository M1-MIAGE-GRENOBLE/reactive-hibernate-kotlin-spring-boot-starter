package fr.uga.miage.jpa.reactive.connection

import org.hibernate.reactive.stage.Stage
import org.hibernate.reactive.stage.impl.StageSessionImpl
import org.springframework.beans.factory.InitializingBean
import org.springframework.transaction.CannotCreateTransactionException
import org.springframework.transaction.TransactionDefinition as SpringTransactionDefinition
import org.springframework.transaction.reactive.AbstractReactiveTransactionManager
import org.springframework.transaction.reactive.GenericReactiveTransaction
import org.springframework.transaction.reactive.TransactionSynchronizationManager
import org.springframework.util.Assert
import reactor.core.publisher.Mono
import java.time.Duration

/**
 * @author nicomr70
 */
class ReactiveHibernateTransactionManager() : AbstractReactiveTransactionManager(), InitializingBean {
    var sessionFactory: Stage.SessionFactory? = null

    var isEnforceReadOnly: Boolean = false

    constructor(sessionFactory: Stage.SessionFactory?) : this() {
        this.sessionFactory = sessionFactory
        afterPropertiesSet()
    }

    protected fun obtainSessionFactory(): Stage.SessionFactory {
        val factory = this.sessionFactory
        Assert.state(factory != null, "No Stage.SessionFactory set")
        return factory!!
    }

    override fun afterPropertiesSet() {
        requireNotNull(this.sessionFactory) { "Property 'sessionFactory' is required" }
    }

    override fun doGetTransaction(synchronizationManager: TransactionSynchronizationManager): Any {
        val txObject = ConnectionFactoryTransactionObject()
        val conHolder = synchronizationManager.getResource(obtainSessionFactory()) as ConnectionHolder?
        txObject.setConnectionHolder(conHolder, false)
        return txObject
    }

    override fun isExistingTransaction(transaction: Any): Boolean {
        return (transaction as ConnectionFactoryTransactionObject).isTransactionActive
    }

    override fun doBegin(
        synchronizationManager: TransactionSynchronizationManager,
        transaction: Any,
        definition: SpringTransactionDefinition
    ): Mono<Void> {
        val txObject = transaction as ConnectionFactoryTransactionObject

        return VertxScheduling.onVertx(obtainSessionFactory(), Mono.defer {
            val connectionMono: Mono<StageSessionImpl>
            if (!txObject.hasConnectionHolder() || txObject.getConnectionHolder().isSynchronizedWithTransaction) {
                connectionMono = Mono.defer {
                    Mono.fromCompletionStage(obtainSessionFactory().openSession())
                        .map { session -> session as StageSessionImpl }
                }.doOnNext { connection ->
                    if (logger.isDebugEnabled) {
                        logger.debug("Acquired StageSessionImpl [$connection] for Hibernate Reactive transaction")
                    }
                    txObject.setConnectionHolder(ConnectionHolder(connection), true)
                }
            } else {
                txObject.getConnectionHolder().isSynchronizedWithTransaction = true
                connectionMono = Mono.just(txObject.getConnectionHolder().connection)
            }
            connectionMono
                .flatMap { con ->
                    doBegin(con, definition)
                        .then(prepareTransactionalConnection(con, definition))
                        .doOnSuccess {
                            txObject.getConnectionHolder().isTransactionActive = true
                            val timeout = determineTimeout(definition)
                            if (!timeout.isNegative && !timeout.isZero) {
                                txObject.getConnectionHolder().setTimeoutInMillis(timeout.toMillis())
                            }
                            // Bind the connection holder to the context.
                            if (txObject.isNewConnectionHolder) {
                                synchronizationManager.bindResource(
                                    obtainSessionFactory(), txObject.getConnectionHolder()
                                )
                            }
                        }
                        .thenReturn(con)
                        .onErrorResume { ex ->
                            if (txObject.isNewConnectionHolder) {
                                ConnectionFactoryUtils.releaseConnection(con, obtainSessionFactory())
                                    .doOnTerminate { txObject.setConnectionHolder(null, false) }
                                    .then(Mono.error<StageSessionImpl>(ex))
                            } else {
                                Mono.error(ex)
                            }
                        }
                }
                .onErrorMap { ex ->
                    CannotCreateTransactionException("Could not open Hibernate Reactive session for transaction", ex)
                }
        }.then())
    }

    private fun doBegin(con: StageSessionImpl, definition: SpringTransactionDefinition): Mono<Void> {
        return Mono.defer { Mono.fromCompletionStage(con.reactiveConnection.beginTransaction()) }
            .then(Mono.fromRunnable { con.setDefaultReadOnly(definition.isReadOnly) })
    }

    protected fun determineTimeout(definition: SpringTransactionDefinition): Duration {
        if (definition.timeout != SpringTransactionDefinition.TIMEOUT_DEFAULT) {
            return Duration.ofSeconds(definition.timeout.toLong())
        }
        return Duration.ZERO
    }

    override fun doSuspend(
        synchronizationManager: TransactionSynchronizationManager,
        transaction: Any
    ): Mono<Any> {
        return Mono.defer {
            val txObject = transaction as ConnectionFactoryTransactionObject
            txObject.setConnectionHolder(null)
            Mono.justOrEmpty(synchronizationManager.unbindResource(obtainSessionFactory()))
        }
    }

    override fun doResume(
        synchronizationManager: TransactionSynchronizationManager,
        transaction: Any?,
        suspendedResources: Any
    ): Mono<Void> {
        return Mono.defer {
            synchronizationManager.bindResource(obtainSessionFactory(), suspendedResources)
            Mono.empty()
        }
    }

    override fun doCommit(
        synchronizationManager: TransactionSynchronizationManager,
        status: GenericReactiveTransaction
    ): Mono<Void> {
        val txObject = status.transaction as ConnectionFactoryTransactionObject
        if (status.isDebug) {
            logger.debug("Committing transaction on StageSessionImpl [${txObject.getConnectionHolder().connection}]")
        }
        return txObject.commit()
    }

    override fun doRollback(
        synchronizationManager: TransactionSynchronizationManager,
        status: GenericReactiveTransaction
    ): Mono<Void> {
        val txObject = status.transaction as ConnectionFactoryTransactionObject
        if (status.isDebug) {
            logger.debug("Rolling back transaction on StageSessionImpl [${txObject.getConnectionHolder().connection}]")
        }
        return txObject.rollback()
    }

    override fun doSetRollbackOnly(
        synchronizationManager: TransactionSynchronizationManager,
        status: GenericReactiveTransaction
    ): Mono<Void> {
        return Mono.fromRunnable {
            val txObject = status.transaction as ConnectionFactoryTransactionObject
            if (status.isDebug) {
                logger.debug("Setting transaction [${txObject.getConnectionHolder().connection}] rollback-only")
            }
            txObject.setRollbackOnly()
        }
    }

    override fun doCleanupAfterCompletion(
        synchronizationManager: TransactionSynchronizationManager,
        transaction: Any
    ): Mono<Void> {
        return Mono.defer {
            val txObject = transaction as ConnectionFactoryTransactionObject
            try {
                if (txObject.isNewConnectionHolder) {
                    // Remove the connection holder from the context, if exposed.
                    synchronizationManager.unbindResource(obtainSessionFactory())

                    val con = txObject.getConnectionHolder().connection
                    if (logger.isDebugEnabled) {
                        logger.debug("Releasing StageSessionImpl [$con] after transaction")
                    }
                    var releaseMono = ConnectionFactoryUtils.releaseConnection(con, obtainSessionFactory())
                    if (logger.isDebugEnabled) {
                        releaseMono = releaseMono.doOnError { ex ->
                            logger.debug("Error ignored during connection release: $ex")
                        }
                    }
                    return@defer releaseMono.onErrorComplete()
                }
            } finally {
                txObject.getConnectionHolder().clear()
            }
            Mono.empty()
        }
    }

    protected fun prepareTransactionalConnection(con: StageSessionImpl, definition: SpringTransactionDefinition): Mono<Void> {
        if (this.isEnforceReadOnly && definition.isReadOnly) {
            return Mono.fromCompletionStage(con.reactiveConnection.execute("SET TRANSACTION READ ONLY"))
        }
        return Mono.empty()
    }

    private class ConnectionFactoryTransactionObject {
        private var connectionHolder: ConnectionHolder? = null

        var isNewConnectionHolder: Boolean = false
            private set

        fun setConnectionHolder(connectionHolder: ConnectionHolder?, newConnectionHolder: Boolean) {
            setConnectionHolder(connectionHolder)
            this.isNewConnectionHolder = newConnectionHolder
        }

        fun setConnectionHolder(connectionHolder: ConnectionHolder?) {
            this.connectionHolder = connectionHolder
        }

        fun getConnectionHolder(): ConnectionHolder {
            Assert.state(this.connectionHolder != null, "No ConnectionHolder available")
            return this.connectionHolder!!
        }

        fun hasConnectionHolder(): Boolean = this.connectionHolder != null

        val isTransactionActive: Boolean
            get() = this.connectionHolder?.isTransactionActive == true

        fun commit(): Mono<Void> {
            return Mono.defer { Mono.just(getConnectionHolder().connection.reactiveConnection) }
                .flatMap { Mono.fromCompletionStage(it.commitTransaction()) }
        }

        fun rollback(): Mono<Void> {
            return Mono.defer { Mono.just(getConnectionHolder().connection.reactiveConnection) }
                .flatMap { Mono.fromCompletionStage(it.rollbackTransaction()) }
        }

        fun setRollbackOnly() {
            getConnectionHolder().setRollbackOnly()
        }
    }
}
