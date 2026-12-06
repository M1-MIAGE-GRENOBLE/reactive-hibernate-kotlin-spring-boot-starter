package fr.uga.miage.jpa.reactive.connection

import org.hibernate.reactive.common.spi.Implementor
import org.hibernate.reactive.stage.Stage
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.core.scheduler.Scheduler
import reactor.core.scheduler.Schedulers
import java.util.concurrent.ConcurrentHashMap

/**
 * Hibernate Reactive exige que toute opération sur une session (ouverture comprise) s'exécute sur un thread
 * Vert.x (HR000068 / HR000069 sinon). Un appelant venant de `main`, d'un thread Netty ou de `block()`
 * n'en est pas un : on le fait donc basculer dans un contexte Vert.x, via le service `Context` d'Hibernate Reactive
 * (qui s'exécute en place si on est déjà dans un contexte Vert.x, sinon en crée un nouveau, isolé).
 */
object VertxScheduling {
    private val schedulers = ConcurrentHashMap<Stage.SessionFactory, Scheduler>()

    private fun scheduler(sessionFactory: Stage.SessionFactory): Scheduler =
        schedulers.computeIfAbsent(sessionFactory) {
            Schedulers.fromExecutor((it as Implementor).context)
        }

    fun <T : Any> onVertx(sessionFactory: Stage.SessionFactory, mono: Mono<T>): Mono<T> =
        mono.subscribeOn(scheduler(sessionFactory))

    fun <T : Any> onVertx(sessionFactory: Stage.SessionFactory, flux: Flux<T>): Flux<T> =
        flux.subscribeOn(scheduler(sessionFactory))
}
