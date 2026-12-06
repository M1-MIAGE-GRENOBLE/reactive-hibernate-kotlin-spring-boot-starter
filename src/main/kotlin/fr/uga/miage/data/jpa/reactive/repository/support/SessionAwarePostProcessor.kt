package fr.uga.miage.data.jpa.reactive.repository.support

import fr.uga.miage.jpa.reactive.connection.VertxScheduling
import fr.uga.miage.jpa.reactive.connection.ConnectionHolder
import fr.uga.miage.jpa.reactive.connection.SessionContextHolder
import fr.uga.miage.jpa.reactive.connection.TransactionUtils
import org.aopalliance.intercept.MethodInterceptor
import org.aopalliance.intercept.MethodInvocation
import org.hibernate.reactive.stage.Stage
import org.springframework.aop.framework.ProxyFactory
import org.springframework.data.repository.core.RepositoryInformation
import org.springframework.data.repository.core.support.RepositoryProxyPostProcessor
import org.springframework.transaction.reactive.TransactionSynchronizationManager
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

/**
 * @author Bao.Ngo
 */
class SessionAwarePostProcessor(private val sessionFactory: Stage.SessionFactory) : RepositoryProxyPostProcessor {

    override fun postProcess(factory: ProxyFactory, repositoryInformation: RepositoryInformation) {
        factory.addAdvice(SessionAwareInterceptor(sessionFactory))
    }

    class SessionAwareInterceptor(private val sessionFactory: Stage.SessionFactory) : MethodInterceptor {

        @Suppress("UNCHECKED_CAST")
        @Throws(Throwable::class)
        override fun invoke(invocation: MethodInvocation): Any? {
            val proceed = invocation.proceed()
            val session: Mono<Stage.Session> = currentSession(sessionFactory)
            val transactionAvailable: Mono<Boolean> = TransactionUtils.isTransactionAvailable(sessionFactory)
            if (proceed is Mono<*>) {
                return VertxScheduling.onVertx(sessionFactory, Mono.usingWhen(
                    Mono.just("dummy"),
                    { _ -> (proceed as Mono<Any>).contextWrite(SessionContextHolder.set(session)) },
                    { _ -> closeNormally(transactionAvailable, session) },
                    { _, t -> closeExceptionally(t, transactionAvailable, session) },
                    { _ -> closeNormally(transactionAvailable, session) }
                ))
            } else if (proceed is Flux<*>) {
                return VertxScheduling.onVertx(sessionFactory, Flux.usingWhen(
                    Mono.just("dummy"),
                    { _ -> (proceed as Flux<Any>).contextWrite(SessionContextHolder.set(session)) },
                    { _ -> closeNormally(transactionAvailable, session) },
                    { _, t -> closeExceptionally(t, transactionAvailable, session) },
                    { _ -> closeNormally(transactionAvailable, session) }
                ))
            }

            return proceed
        }

        companion object {
            private fun currentSession(sessionFactory: Stage.SessionFactory): Mono<Stage.Session> {
                return TransactionSynchronizationManager.forCurrentTransaction()
                    .mapNotNull { tsm -> tsm.getResource(sessionFactory) }
                    .filter { it is ConnectionHolder }
                    .onErrorResume { Mono.empty() }
                    .map<Stage.Session> { (it as ConnectionHolder).connection }
                    .switchIfEmpty(Mono.defer { Mono.fromCompletionStage(sessionFactory.openSession()) })
                    .cache()
            }

            private fun closeExceptionally(
                t: Throwable,
                transactionAvailable: Mono<Boolean>,
                session: Mono<Stage.Session>
            ): Mono<Any> {
                return transactionAvailable.flatMap { available ->
                    if (available) {
                        Mono.error<Any>(t)
                    } else {
                        session
                            .flatMap { s -> Mono.defer { Mono.fromCompletionStage(s.close()) } }
                            .then(Mono.error<Any>(t))
                    }
                }
            }

            private fun closeNormally(
                transactionAvailable: Mono<Boolean>,
                session: Mono<Stage.Session>
            ): Mono<Void> {
                return transactionAvailable.flatMap { available ->
                    if (available) {
                        Mono.empty<Void>()
                    } else {
                        session.flatMap { s -> Mono.defer { Mono.fromCompletionStage(s.close()) } }
                    }
                }
            }
        }
    }
}
