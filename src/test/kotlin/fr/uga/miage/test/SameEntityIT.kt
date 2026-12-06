package fr.uga.miage.test

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.NoUniqueBeanDefinitionException
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.ReactiveTransactionManager
import org.springframework.transaction.TransactionManager
import reactor.test.StepVerifier

/** Vérifie les affirmations du README sur la cohabitation JPA bloquant / réactif. */
class SameEntityIT : AbstractIT() {
    @Autowired lateinit var blocking: BlockingPersonRepository
    @Autowired lateinit var reactive: PersonRepository
    @Autowired lateinit var services: MixedServices
    @Autowired lateinit var ctx: ApplicationContext

    @BeforeEach
    fun clean() { blocking.deleteAll() }

    @Test
    fun `même entité écrite en bloquant lue en réactif`() {
        blocking.save(Person(name = "B", age = 1, city = "X"))
        StepVerifier.create(reactive.findByName("B")).assertNext { assertEquals("X", it.city) }.verifyComplete()
    }

    @Test
    fun `même entité écrite en réactif lue en bloquant`() {
        reactive.save(Person(name = "R", age = 1, city = "Y")).block()
        assertEquals(1, blocking.findAll().count { it.name == "R" })
    }

    @Test
    fun `PlatformTransactionManager sans qualifier est le bloquant`() {
        val tm = ctx.getBean(PlatformTransactionManager::class.java)
        assertTrue(tm !is ReactiveTransactionManager)
    }

    @Test
    fun `ReactiveTransactionManager sans qualifier est le réactif`() {
        assertTrue(ctx.getBean(ReactiveTransactionManager::class.java) is ReactiveTransactionManager)
    }

    @Test
    fun `TransactionManager sans qualifier est ambigu (2 candidats)`() {
        // documenté dans le README : il faut un type plus précis ou un qualifier
        assertThrows(NoUniqueBeanDefinitionException::class.java) { ctx.getBean(TransactionManager::class.java) }
    }

    @Test
    fun `@Transactional bloquant commit`() {
        services.blockingSaveOk("ok")
        assertEquals(1, blocking.findAll().count { it.name == "ok" })
    }

    @Test
    fun `@Transactional bloquant rollback`() {
        assertThrows(IllegalStateException::class.java) { services.blockingSaveThenFail("nope") }
        assertEquals(0, blocking.findAll().count { it.name == "nope" })
    }

    @Test
    fun `@Transactional réactif commit`() {
        StepVerifier.create(services.reactiveSaveOk("rok")).expectNextCount(1).verifyComplete()
        assertEquals(1, blocking.findAll().count { it.name == "rok" })
    }

    @Test
    fun `@Transactional réactif rollback`() {
        StepVerifier.create(services.reactiveSaveThenFail("rnope")).expectError(IllegalStateException::class.java).verify()
        assertEquals(0, blocking.findAll().count { it.name == "rnope" })
    }
}
