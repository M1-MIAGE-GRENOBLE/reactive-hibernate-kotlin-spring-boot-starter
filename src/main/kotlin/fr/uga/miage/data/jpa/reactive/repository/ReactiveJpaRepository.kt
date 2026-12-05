package fr.uga.miage.data.jpa.reactive.repository

import org.springframework.data.repository.NoRepositoryBean

/**
 * @author Bao.Ngo
 */
@NoRepositoryBean
interface ReactiveJpaRepository<T: Any, ID: Any>
    : ReactiveCrudRepository<T, ID>, ReactivePagingAndSortingRepository<T, ID>
