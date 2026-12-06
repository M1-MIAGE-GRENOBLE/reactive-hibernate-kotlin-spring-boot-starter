package fr.uga.miage.test

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import reactor.test.StepVerifier

/** 3. Les requêtes : dérivées, @Query JPQL, @Query native, @Modifying. */
class ReactiveQueriesIT : AbstractIT() {
    @Autowired lateinit var repo: PersonRepository

    @BeforeEach
    fun seed() {
        repo.deleteAll().block()
        repo.saveAll(
            listOf(
                Person(name = "Alice", age = 25, city = "Paris"),
                Person(name = "Alain", age = 40, city = "Paris"),
                Person(name = "Bob", age = 35, city = "Lyon"),
                Person(name = "Carl", age = 15, city = "Nice"),
            )
        ).blockLast()
    }

    // --- dérivées ---
    @Test fun `findByName`() {
        StepVerifier.create(repo.findByName("Bob")).assertNext { assert(it.city == "Lyon") }.verifyComplete()
        StepVerifier.create(repo.findByName("Nobody")).verifyComplete()
    }

    @Test fun `findByCity`() {
        StepVerifier.create(repo.findByCity("Paris").map { it.name }.collectList())
            .assertNext { assert(it.toSet() == setOf("Alice", "Alain")) }.verifyComplete()
    }

    @Test fun `findByCityAndAgeGreaterThan`() {
        StepVerifier.create(repo.findByCityAndAgeGreaterThan("Paris", 30).map { it.name })
            .expectNext("Alain").verifyComplete()
    }

    @Test fun `findByAgeBetween`() {
        StepVerifier.create(repo.findByAgeBetween(20, 36).map { it.name }.collectList())
            .assertNext { assert(it.toSet() == setOf("Alice", "Bob")) }.verifyComplete()
    }

    @Test fun `findByNameStartingWith`() {
        StepVerifier.create(repo.findByNameStartingWith("Al").count()).expectNext(2L).verifyComplete()
    }

    @Test fun `findByCityOrderByAgeDesc`() {
        StepVerifier.create(repo.findByCityOrderByAgeDesc("Paris").map { it.name })
            .expectNext("Alain", "Alice").verifyComplete()
    }

    @Test fun `findTop2ByOrderByAgeDesc`() {
        StepVerifier.create(repo.findTop2ByOrderByAgeDesc().map { it.name })
            .expectNext("Alain", "Bob").verifyComplete()
    }

    @Test fun `findByCityIn`() {
        StepVerifier.create(repo.findByCityIn(listOf("Lyon", "Nice")).count()).expectNext(2L).verifyComplete()
    }

    @Test fun `findByCity paginé`() {
        StepVerifier.create(repo.findByCity("Paris", PageRequest.of(0, 1, Sort.by("age"))))
            .assertNext {
                assert(it.totalElements == 2L)
                assert(it.content.single().name == "Alice")
            }.verifyComplete()
    }

    @Test fun `countBy et existsBy`() {
        StepVerifier.create(repo.countByCity("Paris")).expectNext(2L).verifyComplete()
        StepVerifier.create(repo.existsByName("Bob")).expectNext(true).verifyComplete()
        StepVerifier.create(repo.existsByName("Zed")).expectNext(false).verifyComplete()
    }

    @Test fun `deleteBy`() {
        StepVerifier.create(repo.deleteByCity("Paris")).expectNext(2L).verifyComplete()
        StepVerifier.create(repo.count()).expectNext(2L).verifyComplete()
    }

    // --- @Query JPQL ---
    @Test fun `Query JPQL paramètre nommé`() {
        StepVerifier.create(repo.olderThan(35).map { it.name }).expectNext("Bob", "Alain").verifyComplete()
    }

    @Test fun `Query JPQL paramètre positionnel`() {
        StepVerifier.create(repo.byNamePositional("Carl")).assertNext { assert(it.age == 15) }.verifyComplete()
    }

    @Test fun `Query JPQL count`() {
        StepVerifier.create(repo.countJpql("Paris")).expectNext(2L).verifyComplete()
    }

    @Test fun `Query JPQL projection scalaire`() {
        StepVerifier.create(repo.namesIn("Paris")).expectNext("Alain", "Alice").verifyComplete()
    }

    // --- @Query native ---
    @Test fun `Query native`() {
        StepVerifier.create(repo.youngerNative(30).map { it.name }).expectNext("Carl", "Alice").verifyComplete()
    }

    // --- @Modifying ---
    @Test fun `Modifying update`() {
        StepVerifier.create(repo.moveCity("Paris", "Marseille")).expectNext(2).verifyComplete()
        StepVerifier.create(repo.countByCity("Marseille")).expectNext(2L).verifyComplete()
        StepVerifier.create(repo.countByCity("Paris")).expectNext(0L).verifyComplete()
    }
}
