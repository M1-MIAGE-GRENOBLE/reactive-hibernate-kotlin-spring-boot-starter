package fr.uga.miage.data.jpa.reactive.repository.support

import fr.uga.miage.data.jpa.reactive.repository.ReactiveJpaRepository
import fr.uga.miage.data.jpa.reactive.repository.ReactiveJpaSpecificationExecutor
import org.springframework.data.jpa.repository.query.EscapeCharacter
import org.springframework.data.repository.NoRepositoryBean

/**
 * @author Bao.Ngo
 */
@NoRepositoryBean
interface ReactiveJpaRepositoryImplementation<T : Any, ID : Any> :
    ReactiveJpaRepository<T, ID>, ReactiveJpaSpecificationExecutor<T> {
    fun setEscapeCharacter(escapeCharacter: EscapeCharacter) {}
}
