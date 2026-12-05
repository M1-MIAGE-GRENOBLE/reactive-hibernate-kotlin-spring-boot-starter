package fr.uga.miage.data.jpa.reactive.repository.query

import org.springframework.data.expression.ReactiveValueEvaluationContextProvider
import org.springframework.data.expression.ValueEvaluationContextProvider
import org.springframework.data.expression.ValueExpression
import reactor.core.publisher.Mono
import java.util.Optional

/**
 * @author nicomr70
 */
class SpELParameterValueEvaluator(
    private val evaluationContextProvider: ValueEvaluationContextProvider,
    private val expression: ValueExpression
) : ParameterValueEvaluator {
    override fun evaluate(accessor: ReactiveJpaParametersParameterAccessor): Mono<Optional<Any>> {
        if (evaluationContextProvider is ReactiveValueEvaluationContextProvider) {
            return evaluationContextProvider
                .getEvaluationContextLater(accessor.values, expression.expressionDependencies)
                .map { context -> Optional.ofNullable(expression.evaluate(context)) }
        }
        return Mono.fromSupplier {
            Optional.ofNullable(
                expression.evaluate(
                    evaluationContextProvider.getEvaluationContext(accessor.values, expression.expressionDependencies)
                )
            )
        }
    }
}
