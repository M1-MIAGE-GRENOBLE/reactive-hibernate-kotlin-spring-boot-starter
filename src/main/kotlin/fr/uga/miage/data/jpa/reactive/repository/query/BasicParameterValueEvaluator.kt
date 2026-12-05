package fr.uga.miage.data.jpa.reactive.repository.query

import reactor.core.publisher.Mono
import java.util.Optional

/**
 * @author nicomr70
 */
class BasicParameterValueEvaluator(private val parameter: ReactiveJpaParameters.JpaParameter) :
    ParameterValueEvaluator {
    override fun evaluate(accessor: ReactiveJpaParametersParameterAccessor): Mono<Optional<Any>> {
        return Mono.just(accessor).map { a -> Optional.ofNullable(a.getValue<Any>(parameter)) }
    }
}
