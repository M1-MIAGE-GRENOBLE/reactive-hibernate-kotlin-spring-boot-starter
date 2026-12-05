package fr.uga.miage.data.jpa.reactive.repository

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.repository.NoRepositoryBean
import org.springframework.data.repository.Repository
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

/**
 * @author Bao.Ngo
 */
@NoRepositoryBean
interface ReactivePagingAndSortingRepository<T : Any, ID : Any> : Repository<T, ID> {
    fun findAll(sort: Sort): Flux<T>

    fun findAll(pageable: Pageable): Mono<Page<T>>
}
