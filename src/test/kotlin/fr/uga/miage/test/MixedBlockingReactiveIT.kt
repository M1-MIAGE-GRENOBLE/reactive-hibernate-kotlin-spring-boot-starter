package fr.uga.miage.test

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext
import org.springframework.data.jpa.repository.support.SimpleJpaRepository
import org.springframework.transaction.annotation.Transactional
import reactor.test.StepVerifier

/** 2. Un repository JPA bloquant et un repository JPA réactif dans la même application. */
class MixedBlockingReactiveIT : AbstractIT() {
    @Autowired lateinit var books: BookRepository
    @Autowired lateinit var people: PersonRepository
    @Autowired lateinit var ctx: ApplicationContext

    @Test
    fun `les deux repositories sont créés avec la bonne implémentation`() {
        assertNotNull(books)
        assertNotNull(people)
        // `EntityManagerFactory` sans qualifier = celui de la JPA bloquante (l'EMF réactif n'est pas candidat à l'autowiring)
        assertNotNull(ctx.getBean(jakarta.persistence.EntityManagerFactory::class.java))
        assertNotNull(ctx.getBean("reactiveEntityManagerFactory"))
        assertNotNull(ctx.getBean(org.hibernate.reactive.stage.Stage.SessionFactory::class.java))
    }

    @Test
    fun `le repository bloquant fonctionne`() {
        books.deleteAll()
        books.save(Book(title = "Kotlin"))
        books.save(Book(title = "Spring"))
        assertEquals(2, books.count())
        assertEquals(1, books.findByTitle("Kotlin").size)
        assertEquals(2, books.findAll().size)
    }

    @Test
    fun `le repository réactif fonctionne en même temps`() {
        people.deleteAll().block()
        books.deleteAll()
        books.save(Book(title = "B1"))
        StepVerifier.create(people.save(Person(name = "Z", age = 1, city = "X"))).expectNextCount(1).verifyComplete()
        assertEquals(1, books.count())
        StepVerifier.create(people.count()).expectNext(1L).verifyComplete()
    }

    @Test
    @Transactional
    fun `le repository bloquant reste utilisable dans une transaction bloquante`() {
        val before = books.count()
        books.save(Book(title = "tx"))
        assertEquals(before + 1, books.count())
    }

    @Test
    fun `les données ne sont pas mélangées entre les deux`() {
        books.deleteAll()
        people.deleteAll().block()
        books.save(Book(title = "only-book"))
        StepVerifier.create(people.count()).expectNext(0L).verifyComplete()
        assertEquals(1, books.count())
    }
}
