package fr.uga.miage.data.jpa.reactive.repository.query

import org.hibernate.reactive.stage.Stage
import org.springframework.data.jpa.support.PageableUtils
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

/**
 * @author nicomr70
 */
class ParameterBinder @JvmOverloads constructor(
    private val parameters: ReactiveJpaParameters,
    private val parameterSetters: Iterable<QueryParameterSetter>,
    private val useJpaForPaging: Boolean = true
) {

    fun <T : Stage.AbstractQuery> bind(
        jpaQuery: T,
        metadata: QueryParameterSetter.QueryMetadata,
        accessor: ReactiveJpaParametersParameterAccessor
    ): Mono<T> {
        return bind(metadata.withQuery(jpaQuery), accessor, QueryParameterSetter.ErrorHandling.STRICT)
            .thenReturn(jpaQuery)
    }

    fun bind(
        query: QueryParameterSetter.BindableQuery,
        accessor: ReactiveJpaParametersParameterAccessor,
        errorHandling: QueryParameterSetter.ErrorHandling
    ): Mono<Void> {
        return Flux.fromIterable(parameterSetters)
            .concatMap { setter -> setter.setParameter(query, accessor, errorHandling) }
            .then()
    }

    fun bindAndPrepare(
        query: Stage.AbstractQuery,
        metadata: QueryParameterSetter.QueryMetadata,
        accessor: ReactiveJpaParametersParameterAccessor
    ): Mono<Stage.AbstractQuery> {
        return bind(query, metadata, accessor)
            .then(
                Mono.defer {
                    if (!useJpaForPaging || !parameters.hasLimitingParameters() || accessor.pageable.isUnpaged) {
                        return@defer Mono.just(query)
                    }
                    if (query is Stage.SelectionQuery<*>) {
                        query.setFirstResult(PageableUtils.getOffsetAsInteger(accessor.pageable))
                        query.setMaxResults(accessor.pageable.pageSize)
                    }
                    Mono.just(query)
                }
            )
    }

    companion object {
        const val PARAMETER_NEEDS_TO_BE_NAMED: String =
            "For queries with named parameters you need to provide names for method parameters; Use @Param for query method parameters, or when on Java 8+ use the javac flag -parameters"
    }
}
