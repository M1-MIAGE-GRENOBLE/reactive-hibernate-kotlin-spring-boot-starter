package fr.uga.miage.test

import javax.sql.DataSource
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import reactor.core.publisher.Mono

/**
 * Exécute [lockingCall] dans une transaction réactive, puis, **tant que la transaction est ouverte**, tente depuis une
 * autre connexion (JDBC) de verrouiller la ligne `person` [personId] avec `FOR UPDATE NOWAIT`.
 * Retourne `true` si la ligne était verrouillée par la transaction réactive (la tentative a échoué).
 */
@Service
class LockService(private val dataSource: DataSource) {

    @Transactional
    fun lockedDuringTx(personId: Long, lockingCall: () -> Mono<*>): Mono<Boolean> =
        lockingCall().then(probe(personId))

    private fun probe(personId: Long): Mono<Boolean> = Mono.fromCallable {
        try {
            dataSource.connection.use { c ->
                c.autoCommit = false
                try {
                    c.prepareStatement("select id from person where id = ? for update nowait").use {
                        it.setLong(1, personId)
                        it.executeQuery().close()
                    }
                } finally {
                    c.rollback()
                }
            }
            false
        } catch (e: Exception) {
            true // 55P03 lock_not_available
        }
    } // pas de subscribeOn : Hibernate Reactive exige de rester sur le thread Vert.x jusqu'à la fin de la transaction

    /** Idem, une fois la transaction terminée. */
    fun lockedNow(personId: Long): Boolean = probe(personId).block()!!
}
