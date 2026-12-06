package fr.uga.miage.test

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import reactor.core.publisher.Mono

@Service
class MixedServices(
    private val blocking: BlockingPersonRepository,
    private val reactive: PersonRepository,
) {
    @Transactional
    fun blockingSaveThenFail(name: String) {
        blocking.save(Person(name = name, age = 1, city = "tx"))
        throw IllegalStateException("rollback")
    }

    @Transactional
    fun reactiveSaveThenFail(name: String): Mono<Void> =
        reactive.save(Person(name = name, age = 1, city = "tx"))
            .then(Mono.error(IllegalStateException("rollback")))

    @Transactional
    fun blockingSaveOk(name: String): Person = blocking.save(Person(name = name, age = 1, city = "tx"))

    @Transactional
    fun reactiveSaveOk(name: String): Mono<Person> = reactive.save(Person(name = name, age = 1, city = "tx"))
}
