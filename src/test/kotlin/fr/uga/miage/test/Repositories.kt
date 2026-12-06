package fr.uga.miage.test

import fr.uga.miage.data.jpa.reactive.repository.ReactiveJpaRepository
import fr.uga.miage.data.jpa.reactive.repository.ReactiveJpaSpecificationExecutor
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.transaction.annotation.Transactional
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

/** Repository bloquant classique (Spring Data JPA). */
interface BookRepository : JpaRepository<Book, Long> {
    fun findByTitle(title: String): List<Book>
}

/** Repository réactif. */
interface PersonRepository : ReactiveJpaRepository<Person, Long>, ReactiveJpaSpecificationExecutor<Person> {
    // requêtes dérivées
    fun findByName(name: String): Mono<Person>
    fun findByCity(city: String): Flux<Person>
    fun findByCityAndAgeGreaterThan(city: String, age: Int): Flux<Person>
    fun findByAgeBetween(from: Int, to: Int): Flux<Person>
    fun findByNameStartingWith(prefix: String): Flux<Person>
    fun findByCityOrderByAgeDesc(city: String): Flux<Person>
    fun findTop2ByOrderByAgeDesc(): Flux<Person>
    fun findByCityIn(cities: Collection<String>): Flux<Person>
    fun findByCity(city: String, pageable: Pageable): Mono<org.springframework.data.domain.Page<Person>>
    fun countByCity(city: String): Mono<Long>
    fun existsByName(name: String): Mono<Boolean>

    @Transactional
    fun deleteByCity(city: String): Mono<Long>

    // @Query JPQL
    @Query("select p from Person p where p.age >= :min order by p.age")
    fun olderThan(@Param("min") min: Int): Flux<Person>

    @Query("select p from Person p where p.name = ?1")
    fun byNamePositional(name: String): Mono<Person>

    @Query("select count(p) from Person p where p.city = :city")
    fun countJpql(@Param("city") city: String): Mono<Long>

    @Query("select p.name from Person p where p.city = :city order by p.name")
    fun namesIn(@Param("city") city: String): Flux<String>

    // @Query native
    @Query("select * from person where age < :max order by age", nativeQuery = true)
    fun youngerNative(@Param("max") max: Int): Flux<Person>

    // @Modifying
    @Transactional
    @Modifying
    @Query("update Person p set p.city = :to where p.city = :from")
    fun moveCity(@Param("from") from: String, @Param("to") to: String): Mono<Int>
}

/** Repository dédié aux tests de @Lock. */
interface LockedPersonRepository : fr.uga.miage.data.jpa.reactive.repository.ReactiveCrudRepository<Person, Long> {
    // @Lock sur les méthodes CRUD redéclarées
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    override fun findById(id: Long): Mono<Person>

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    override fun findAll(): Flux<Person>

    // @Lock sur une requête dérivée
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    fun findByName(name: String): Mono<Person>

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_READ)
    fun findByCity(city: String): Flux<Person>

    // @Lock sur une @Query JPQL
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Person p where p.name = :name")
    fun lockedByQuery(@Param("name") name: String): Mono<Person>

    // sans @Lock : témoin
    fun findByAge(age: Int): Mono<Person>
}

/** Entité auditée (@EnableReactiveJpaAuditing). */
interface ArticleRepository : ReactiveJpaRepository<Article, Long>

/** Repository bloquant sur la MÊME entité que [PersonRepository] (réactif). */
interface BlockingPersonRepository : JpaRepository<Person, Long>
