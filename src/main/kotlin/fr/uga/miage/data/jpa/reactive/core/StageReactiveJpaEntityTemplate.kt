package fr.uga.miage.data.jpa.reactive.core

import fr.uga.miage.data.jpa.reactive.mapping.event.BeforeSaveCallback
import fr.uga.miage.jpa.reactive.connection.ConnectionHolder
import fr.uga.miage.jpa.reactive.connection.SessionContextHolder
import org.apache.commons.collections4.IterableUtils
import org.hibernate.reactive.stage.Stage
import org.springframework.beans.BeansException
import org.springframework.context.ApplicationContext
import org.springframework.context.ApplicationContextAware
import org.springframework.data.mapping.callback.ReactiveEntityCallbacks
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import org.springframework.transaction.reactive.TransactionSynchronizationManager
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers

/**
 * @author nicomr70
 */
class StageReactiveJpaEntityTemplate
    (sessionFactory: Stage.SessionFactory) : StageReactiveJpaEntityOperations, ApplicationContextAware {
    private val sessionFactory: Stage.SessionFactory
    private var entityCallbacks: ReactiveEntityCallbacks? = null

    init {
        this.sessionFactory = sessionFactory
    }

    override fun <T : Any> persist(entity: T): Mono<T> {
        return doInsert<T>(entity)
    }

    override fun <T : Any> persist(entities: Iterable<T>): Flux<T> {
        return doInsert<T>(entities)
    }

    override fun <T : Any> merge(entity: T): Mono<T> =
        maybeCallBeforeSave<T>(entity).flatMap { e ->
            SessionContextHolder.currentSession().flatMap { session ->
                Mono.defer {
                    Mono.fromCompletionStage(session.merge(e))
                        .flatMap { merged -> deferFlushing(session).thenReturn(merged) }
                }
            }
        }

    private fun <T : Any> doInsert(entities: Iterable<T>): Flux<T> {
        if (IterableUtils.isEmpty(entities)) {
            return Flux.empty<T>()
        }

        return SessionContextHolder.currentSession()
            .flatMap { session ->
                Flux.fromIterable(entities)
                    .concatMap { this.maybeCallBeforeSave(it) }
                    .collectList()
                    .flatMap {
                        Mono.defer {
                            Mono.fromCompletionStage(session.persist(*(it as List<Any>).toTypedArray()))
                                .then<Unit>(deferFlushing(session))
                                .thenReturn(it)
                        }
                    }
            }.flatMapMany { Flux.fromIterable(it) }
    }

    private fun <T : Any> doInsert(entity: T): Mono<T> {
        return maybeCallBeforeSave<T>(entity)
            .flatMap { e ->
                SessionContextHolder.currentSession()
                    .flatMap { session ->
                        Mono.defer {
                            Mono.fromCompletionStage(session.persist(e))
                                .then<Unit>(deferFlushing(session))
                                .thenReturn(e)
                        }
                    }
            }

        //    Mono<T> tMono = test.flatMap(v -> {
        //      return this.<T>maybeCallBeforeSave(entity);
        //    });
        //    return tMono.as(e -> {
        //      return toWrapper(e, Uni.class).chain(t -> session
        //          .persist(t)
        //          .chain(session::flush)
        //          .replaceWith(t)
        //          .emitOn(EXECUTOR)
        //          .runSubscriptionOn(EXECUTOR));
        //    })
        //    ;
    }

    private fun <T : Any> maybeCallBeforeSave(entity: T): Mono<T> =
        if (entityCallbacks != null) {
            entityCallbacks!!.callback<T>(BeforeSaveCallback::class.java, entity)
        } else {
            Mono.just(entity)
        }

    override fun <A : Any> fetch(association: A): Mono<A> =
        transactionSession().flatMap { session ->
            Mono.defer { Mono.fromCompletionStage(session.fetch(association)) }
        }

    override fun <T : Any, A : Any> fetch(entity: T, association: (T) -> A?): Mono<A> =
        Mono.defer {
            val target = association(entity)
            if (target == null) Mono.empty() else fetch(target)
        }

    /**
     * Session partagée de la transaction en cours (ou celle posée par un appel de repository).
     * Sans transaction, la session est fermée après chaque appel : le lazy loading est alors impossible.
     */
    private fun transactionSession(): Mono<Stage.Session> =
        SessionContextHolder.currentSession()
            .onErrorResume { _ ->
                TransactionSynchronizationManager.forCurrentTransaction()
                    .mapNotNull { it.getResource(sessionFactory) }
                    .filter { it is ConnectionHolder }
                    .map<Stage.Session> { (it as ConnectionHolder).connection }
                    .onErrorResume { Mono.empty() }
            }
            .switchIfEmpty(Mono.error(IllegalStateException(
                "fetch() nécessite une transaction active (@Transactional) : sans elle, la session est déjà fermée"
            )))

    override fun sessionFactory(): Stage.SessionFactory {
        return sessionFactory
    }

    @Throws(BeansException::class)
    override fun setApplicationContext(applicationContext: ApplicationContext) {
        if (entityCallbacks == null) {
            entityCallbacks  = ReactiveEntityCallbacks.create(applicationContext)
        }
    }

    companion object {
        private val EXECUTOR: ThreadPoolTaskExecutor

        init {
            EXECUTOR = ThreadPoolTaskExecutor()
            EXECUTOR.setCorePoolSize(Schedulers.DEFAULT_POOL_SIZE)
            EXECUTOR.setMaxPoolSize(Schedulers.DEFAULT_POOL_SIZE * 2)
            EXECUTOR.setThreadNamePrefix("custom-parallel-")
            EXECUTOR.initialize()
        }

        private fun deferFlushing(session: Stage.Session): Mono<Unit> {
            return Mono.defer<Unit> {
                Mono
                    .fromCompletionStage(session.flush())
                    .then(Mono.fromCallable { Unit })
            }
        }
    }
}
