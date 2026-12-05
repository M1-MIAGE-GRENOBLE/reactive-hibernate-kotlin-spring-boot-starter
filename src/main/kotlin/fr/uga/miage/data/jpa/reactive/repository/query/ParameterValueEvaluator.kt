package fr.uga.miage.data.jpa.reactive.repository.query

import reactor.core.publisher.Mono
import java.util.Optional

/**
 * @author nicomr70
 */
interface ParameterValueEvaluator {
    fun evaluate(accessor: ReactiveJpaParametersParameterAccessor): Mono<Optional<Any>>
}
