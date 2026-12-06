package fr.uga.miage.test

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import reactor.test.StepVerifier

/** Vérifie que @Lock est réellement appliqué (SELECT ... FOR UPDATE) sur chaque type de méthode. */
class ReactiveLockIT : AbstractIT() {
    @Autowired lateinit var repo: LockedPersonRepository
    @Autowired lateinit var service: LockService

    private var id = 0L

    @BeforeEach
    fun seed() {
        repo.deleteAll().block()
        id = repo.save(Person(name = "Bob", age = 35, city = "Lyon")).block()!!.id!!
    }

    private fun assertLocked(call: () -> reactor.core.publisher.Mono<*>) {
        StepVerifier.create(service.lockedDuringTx(id, call)).expectNext(true).verifyComplete()
    }

    @Test fun `témoin sans @Lock la ligne n'est pas verrouillée`() {
        StepVerifier.create(service.lockedDuringTx(id) { repo.findByAge(35) }).expectNext(false).verifyComplete()
    }

    @Test fun `@Lock sur findById`() { assertLocked { repo.findById(id) } }

    @Test fun `@Lock sur findAll`() { assertLocked { repo.findAll().then() } }

    @Test fun `@Lock sur requête dérivée`() { assertLocked { repo.findByName("Bob") } }

    @Test fun `@Lock PESSIMISTIC_READ sur requête dérivée`() { assertLocked { repo.findByCity("Lyon").then() } }

    @Test fun `@Lock sur @Query JPQL`() { assertLocked { repo.lockedByQuery("Bob") } }

    @Test fun `le verrou est libéré après la transaction`() {
        StepVerifier.create(service.lockedDuringTx(id) { repo.findByName("Bob") }).expectNext(true).verifyComplete()
        assertFalse(service.lockedNow(id))
    }
}
