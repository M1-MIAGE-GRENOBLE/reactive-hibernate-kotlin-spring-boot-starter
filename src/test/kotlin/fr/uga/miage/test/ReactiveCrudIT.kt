package fr.uga.miage.test

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import reactor.test.StepVerifier

/** 1. Toutes les fonctionnalités fournies par le starter (CRUD, tri, pagination, specifications). */
class ReactiveCrudIT : AbstractIT() {
    @Autowired lateinit var repo: PersonRepository

    private fun p(name: String, age: Int, city: String = "Paris") = Person(name = name, age = age, city = city)

    @BeforeEach
    fun clean() { repo.deleteAll().block() }

    @Test
    fun `save assigne un id`() {
        StepVerifier.create(repo.save(p("Alice", 30)))
            .assertNext { assert(it.id != null) }.verifyComplete()
    }

    @Test
    fun `saveAll findAll count`() {
        StepVerifier.create(repo.saveAll(listOf(p("A", 1), p("B", 2), p("C", 3))).collectList())
            .assertNext { assert(it.size == 3) }.verifyComplete()
        StepVerifier.create(repo.findAll().count()).expectNext(3L).verifyComplete()
        StepVerifier.create(repo.count()).expectNext(3L).verifyComplete()
    }

    @Test
    fun `findById existsById`() {
        val id = repo.save(p("Alice", 30)).block()!!.id!!
        StepVerifier.create(repo.findById(id)).assertNext { assert(it.name == "Alice") }.verifyComplete()
        StepVerifier.create(repo.findById(-1)).verifyComplete()
        StepVerifier.create(repo.existsById(id)).expectNext(true).verifyComplete()
        StepVerifier.create(repo.existsById(-1)).expectNext(false).verifyComplete()
    }

    @Test
    fun `save met à jour une entité existante`() {
        val saved = repo.save(p("Alice", 30)).block()!!
        saved.age = 31
        repo.save(saved).block()
        StepVerifier.create(repo.findById(saved.id!!)).assertNext { assert(it.age == 31) }.verifyComplete()
        StepVerifier.create(repo.count()).expectNext(1L).verifyComplete()
    }

    @Test
    fun `findAllById`() {
        val ids = repo.saveAll(listOf(p("A", 1), p("B", 2), p("C", 3))).collectList().block()!!.map { it.id!! }
        StepVerifier.create(repo.findAllById(ids.take(2)).count()).expectNext(2L).verifyComplete()
    }

    @Test
    fun `deleteById delete deleteAllById deleteAll`() {
        val all = repo.saveAll(listOf(p("A", 1), p("B", 2), p("C", 3), p("D", 4))).collectList().block()!!
        StepVerifier.create(repo.deleteById(all[0].id!!)).verifyComplete()
        StepVerifier.create(repo.delete(all[1])).verifyComplete()
        StepVerifier.create(repo.count()).expectNext(2L).verifyComplete()
        StepVerifier.create(repo.deleteAllById(listOf(all[2].id!!))).verifyComplete()
        StepVerifier.create(repo.count()).expectNext(1L).verifyComplete()
        StepVerifier.create(repo.deleteAll()).verifyComplete()
        StepVerifier.create(repo.count()).expectNext(0L).verifyComplete()
    }

    @Test
    fun `deleteAll(entities)`() {
        val all = repo.saveAll(listOf(p("A", 1), p("B", 2), p("C", 3))).collectList().block()!!
        StepVerifier.create(repo.deleteAll(all.take(2))).verifyComplete()
        StepVerifier.create(repo.findAll().map { it.name }).expectNext("C").verifyComplete()
    }

    @Test
    fun `findAll avec tri`() {
        repo.saveAll(listOf(p("B", 2), p("A", 1), p("C", 3))).blockLast()
        StepVerifier.create(repo.findAll(Sort.by(Sort.Direction.DESC, "age")).map { it.name })
            .expectNext("C", "B", "A").verifyComplete()
    }

    @Test
    fun `findAll avec pagination`() {
        repo.saveAll((1..5).map { p("P$it", it) }).blockLast()
        StepVerifier.create(repo.findAll(PageRequest.of(1, 2, Sort.by("age"))))
            .assertNext {
                assert(it.totalElements == 5L)
                assert(it.totalPages == 3)
                assert(it.content.map { p -> p.name } == listOf("P3", "P4"))
            }.verifyComplete()
    }

    // --- Specifications ---
    private fun cityIs(c: String) = Specification<Person> { r, _, cb -> cb.equal(r.get<String>("city"), c) }

    @Test
    fun `specifications`() {
        repo.saveAll(listOf(p("A", 10, "Paris"), p("B", 20, "Paris"), p("C", 30, "Lyon"))).blockLast()
        StepVerifier.create(repo.findAll(cityIs("Paris")).count()).expectNext(2L).verifyComplete()
        StepVerifier.create(repo.findOne(cityIs("Lyon"))).assertNext { assert(it.name == "C") }.verifyComplete()
        StepVerifier.create(repo.findAll(cityIs("Paris"), Sort.by(Sort.Direction.DESC, "age")).map { it.name })
            .expectNext("B", "A").verifyComplete()
        StepVerifier.create(repo.findAllToList(cityIs("Paris"))).assertNext { assert(it.size == 2) }.verifyComplete()
        StepVerifier.create(repo.findAll(cityIs("Paris"), PageRequest.of(0, 1)))
            .assertNext { assert(it.totalElements == 2L && it.content.size == 1) }.verifyComplete()
        StepVerifier.create(repo.count(cityIs("Paris"))).expectNext(2L).verifyComplete()
        StepVerifier.create(repo.exists(cityIs("Lyon"))).expectNext(true).verifyComplete()
        StepVerifier.create(repo.exists(cityIs("Nice"))).expectNext(false).verifyComplete()
        StepVerifier.create(repo.delete(cityIs("Paris"))).expectNext(2L).verifyComplete()
        StepVerifier.create(repo.count()).expectNext(1L).verifyComplete()
    }
}
