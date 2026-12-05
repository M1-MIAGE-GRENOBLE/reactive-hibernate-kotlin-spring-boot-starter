package fr.uga.miage.data.jpa.reactive.repository

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

interface ReactiveJpaSpecificationExecutor<T: Any> {
    fun findOne(spec: Specification<T>): Mono<T>

    fun findAll(spec: Specification<T>): Flux<T>

    fun findAll(spec: Specification<T>, sort: Sort): Flux<T>

    fun findAllToList(spec: Specification<T>): Mono<MutableList<T>>

    fun findAll(spec: Specification<T>, pageable: Pageable): Mono<Page<T>>

    fun count(spec: Specification<T>): Mono<Long>

    fun exists(spec: Specification<T>): Mono<Boolean>

    fun delete(spec: Specification<T>): Mono<Long>
}
