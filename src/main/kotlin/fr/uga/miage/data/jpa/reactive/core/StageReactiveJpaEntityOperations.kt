package fr.uga.miage.data.jpa.reactive.core

import org.hibernate.reactive.stage.Stage
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

/**
 * @author nicomr70
 */
interface StageReactiveJpaEntityOperations {
    fun <T: Any> persist(entity: T): Mono<T>

    fun <T: Any> persist(entity: Iterable<T>): Flux<T>

    /** Met à jour une entité déjà existante (détachée) et retourne l'instance gérée. */
    fun <T : Any> merge(entity: T): Mono<T>

    /**
     * Initialise une association lazy (collection ou proxy) sur la session de la transaction courante.
     * Doit être appelé dans une transaction (`@Transactional`), sur une entité chargée dans cette même transaction.
     */
    fun <A : Any> fetch(association: A): Mono<A>

    /**
     * Initialise l'association [association] de [entity] puis la retourne.
     * Ex. : `operations.fetch(order) { it.items }`
     */
    fun <T : Any, A : Any> fetch(entity: T, association: (T) -> A?): Mono<A>

    fun sessionFactory(): Stage.SessionFactory
}
