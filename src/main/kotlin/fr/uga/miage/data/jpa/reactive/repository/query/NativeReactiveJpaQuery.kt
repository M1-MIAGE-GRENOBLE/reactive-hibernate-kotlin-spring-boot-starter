package fr.uga.miage.data.jpa.reactive.repository.query

import jakarta.persistence.Tuple
import org.hibernate.reactive.stage.Stage
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.QueryRewriter
import org.springframework.data.jpa.repository.query.InvalidJpaQueryMethodException
import org.springframework.data.repository.query.ReturnedType
import org.springframework.data.repository.query.ValueExpressionDelegate
import reactor.core.publisher.Mono

/**
 * @author nicomr70
 */
class NativeReactiveJpaQuery(
    method: ReactiveJpaQueryMethod,
    sessionFactory: Stage.SessionFactory,
    queryString: String,
    countQueryString: String?,
    rewriter: QueryRewriter,
    valueExpressionDelegate: ValueExpressionDelegate
) : AbstractStringBasedReactiveJpaQuery(
    method,
    sessionFactory,
    queryString,
    countQueryString,
    rewriter,
    valueExpressionDelegate
) {
    init {
        val parameters = method.parameters

        if (parameters.hasSortParameter() && !queryString.contains("#sort")) {
            throw InvalidJpaQueryMethodException(
                "Cannot use native queries with dynamic sorting in method $method"
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun createReactiveJpaQuery(
        session: Mono<Stage.Session>,
        queryString: String,
        method: ReactiveJpaQueryMethod,
        sort: Sort,
        pageable: Pageable?,
        returnedType: ReturnedType
    ): Mono<Stage.AbstractQuery> {
        return session.map<Stage.AbstractQuery> { s ->
            val type = getTypeToQueryFor(returnedType)
            if (type == null) {
                s.createNativeQuery<Any>(potentiallyRewriteQuery(queryString, sort, pageable))
            } else {
                s.createNativeQuery(potentiallyRewriteQuery(queryString, sort, pageable), type as Class<Any>)
            }
        }
    }

    private fun getTypeToQueryFor(returnedType: ReturnedType): Class<*>? {
        val result: Class<*>? = if (queryMethod.isQueryForEntity) returnedType.domainType else null

        if (this.query.hasConstructorExpression() || this.query.isDefaultProjection) {
            return result
        }

        return if (returnedType.isProjecting && !metamodel.isJpaManaged(returnedType.returnedType)) {
            Tuple::class.java
        } else {
            result
        }
    }
}
