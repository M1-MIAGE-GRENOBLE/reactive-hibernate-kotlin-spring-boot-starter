package fr.uga.miage.data.jpa.reactive.repository.query

import fr.uga.miage.data.jpa.reactive.repository.query.QueryParameterSetter.QueryMetadataCache
import org.hibernate.reactive.stage.Stage
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.QueryRewriter
import org.springframework.data.repository.query.ReturnedType
import org.springframework.data.repository.query.ValueExpressionDelegate
import org.springframework.expression.spel.standard.SpelExpressionParser
import org.springframework.util.Assert
import reactor.core.publisher.Mono
import reactor.util.function.Tuples

/**
 * @author nicomr70
 */
open class AbstractStringBasedReactiveJpaQuery(
    method: ReactiveJpaQueryMethod,
    sessionFactory: Stage.SessionFactory,
    queryString: String,
    countQueryString: String?,
    protected val queryRewriter: QueryRewriter,
    protected val valueExpressionDelegate: ValueExpressionDelegate
) : AbstractReactiveJpaQuery(method, sessionFactory) {
    val query: DeclaredQuery
    val countQuery: DeclaredQuery by lazy {
        val derived = query.deriveCountQuery(countQueryString, method.countQueryProjection)
        ExpressionBasedStringQuery.from(derived, method.entityInformation, ENTITY_NAME_PARSER, method.isNativeQuery())
    }
    protected val metadataCache: QueryMetadataCache = QueryMetadataCache()

    init {
        Assert.hasText(queryString, "Query string must not be null or empty")

        this.query = ExpressionBasedStringQuery(
            queryString, method.entityInformation, ENTITY_NAME_PARSER, method.isNativeQuery()
        )

        Assert.isTrue(
            method.isNativeQuery() || !query.usesJdbcStyleParameters(),
            "JDBC style parameters (?) are not supported for JPA queries"
        )
    }

    override fun doCreateQuery(
        session: Mono<Stage.Session>,
        accessor: ReactiveJpaParametersParameterAccessor,
        method: ReactiveJpaQueryMethod
    ): Mono<Stage.AbstractQuery> {
        return Mono.zip(
            Mono.fromSupplier { QueryEnhancerFactory.forQuery(query).applySorting(accessor.sort, query.alias) },
            Mono.fromSupplier { queryMethod.resultProcessor.withDynamicProjection(accessor) }
        )
            .flatMap { tuple2 ->
                val sortedQueryString = tuple2.t1
                val processor = tuple2.t2
                createReactiveJpaQuery(
                    session,
                    sortedQueryString,
                    method,
                    accessor.sort,
                    accessor.pageable,
                    processor.returnedType
                ).zipWhen { q -> Mono.fromSupplier { metadataCache.getMetadata(sortedQueryString, q) } }
            }
            .flatMap { tuple2 ->
                // it is ok to reuse the binding contained in the ParameterBinder although we create a new
                // query String because the parameters in the query do not change.
                parameterBinder.get().bindAndPrepare(tuple2.t1, tuple2.t2, accessor)
            }
    }

    override fun createBinder(): ParameterBinder {
        return ParameterBinderFactory.createQueryAwareBinder(queryMethod.parameters, query, valueExpressionDelegate)
    }

    override fun doCreateCountQuery(
        session: Mono<Stage.Session>,
        accessor: ReactiveJpaParametersParameterAccessor
    ): Mono<Stage.AbstractQuery> {
        return session
            .map { s ->
                val queryString = countQuery.queryString
                val q: Stage.SelectionQuery<*> =
                    if (queryMethod.isNativeQuery()) {
                        s.createNativeQuery<Any>(queryString)
                    } else {
                        s.createQuery(queryString, Long::class.javaObjectType)
                    }
                Tuples.of(q, metadataCache.getMetadata(queryString, q))
            }
            .flatMap { tuple2 ->
                val q: Stage.AbstractQuery = tuple2.t1
                val metadata = tuple2.t2
                parameterBinder.get()
                    .bind(metadata.withQuery(q), accessor, QueryParameterSetter.ErrorHandling.LENIENT)
                    .thenReturn(q)
            }
    }

    @Suppress("UNCHECKED_CAST")
    protected open fun createReactiveJpaQuery(
        session: Mono<Stage.Session>,
        queryString: String,
        method: ReactiveJpaQueryMethod,
        sort: Sort,
        pageable: Pageable?,
        returnedType: ReturnedType
    ): Mono<Stage.AbstractQuery> {
        return session.map<Stage.AbstractQuery> { s ->
            if (method.isModifyingQuery()) {
                return@map createReactiveJpaQueryForModifying(queryString, method, s, sort, pageable, returnedType)
            }
            if (this.query.hasConstructorExpression() || this.query.isDefaultProjection) {
                return@map s.createQuery<Any>(potentiallyRewriteQuery(queryString, sort, pageable))
            }

            val typeToRead = getTypeToRead(returnedType)
            if (typeToRead.isEmpty) {
                s.createQuery<Any>(potentiallyRewriteQuery(queryString, sort, pageable))
            } else {
                s.createQuery(potentiallyRewriteQuery(queryString, sort, pageable), typeToRead.get() as Class<Any>)
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    private fun createReactiveJpaQueryForModifying(
        queryString: String,
        method: ReactiveJpaQueryMethod,
        session: Stage.Session,
        sort: Sort,
        pageable: Pageable?,
        returnedType: ReturnedType
    ): Stage.AbstractQuery {
        return session.createMutationQuery(potentiallyRewriteQuery(queryString, sort, pageable))
    }

    protected fun potentiallyRewriteQuery(originalQuery: String, sort: Sort, pageable: Pageable?): String {
        return if (pageable != null && pageable.isPaged) {
            queryRewriter.rewrite(originalQuery, pageable)
        } else {
            queryRewriter.rewrite(originalQuery, sort)
        }
    }

    companion object {
        private val ENTITY_NAME_PARSER = SpelExpressionParser()
    }
}
