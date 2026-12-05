package fr.uga.miage.data.jpa.reactive.repository

import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.repository.NoRepositoryBean
import org.springframework.data.repository.Repository
import org.springframework.transaction.annotation.Transactional
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

/**
 * @author Bao.Ngo
 */
@NoRepositoryBean
interface ReactiveCrudRepository<T: Any, ID: Any> : Repository<T, ID> {
    fun findAll(): Flux<T>

    //  Uni<T> findById(ID id);
    fun findById(id: ID): Mono<T>

    fun getReferenceById(id: ID): Mono<T>

    @Transactional
    @Modifying
    fun save(entity: T): Mono<T>

    @Transactional
    fun saveAll(entities: Iterable<T>): Flux<T>

    fun existsById(id: ID): Mono<Boolean>

    fun findAllById(ids: Iterable<ID>): Flux<T>

    fun count(): Mono<Long>

    @Transactional
    fun deleteById(id: ID): Mono<Void>

    @Transactional
    fun delete(entity: T): Mono<Void>

    @Transactional
    fun deleteAllById(ids: Iterable<ID>): Mono<Void>

    @Transactional
    fun deleteAll(entities: Iterable<T>): Mono<Void>

    @Transactional
    fun deleteAll(): Mono<Void>
}
