package fr.uga.miage.data.jpa.reactive.repository.query

import fr.uga.miage.jpa.reactive.connection.SessionContextHolder
import jakarta.persistence.EntityGraph
import jakarta.persistence.LockModeType
import jakarta.persistence.QueryHint
import org.hibernate.reactive.stage.Stage
import org.reactivestreams.Publisher
import org.springframework.data.jpa.util.JpaMetamodel
import org.springframework.data.repository.query.RepositoryQuery
import org.springframework.data.repository.query.ReturnedType
import org.springframework.data.util.Lazy
import reactor.core.publisher.Mono
import reactor.util.function.Tuple2
import java.util.Optional
import java.util.function.Supplier

/**
 * @author nicomr70
 */
abstract class AbstractReactiveJpaQuery(
    method: ReactiveJpaQueryMethod,
    protected val sessionFactory: Stage.SessionFactory
) : RepositoryQuery {

    private val reactiveQueryMethod: ReactiveJpaQueryMethod = method

    override fun getQueryMethod(): ReactiveJpaQueryMethod = reactiveQueryMethod
    protected val metamodel: JpaMetamodel = JpaMetamodel.of(sessionFactory.metamodel)

    private val configuredExecution: ReactiveJpaQueryExecution? by lazy {
        if (method.isCollectionQuery()) {
            ReactiveJpaQueryExecution.CollectionExecution()
        } else if (method.isPageQuery) {
            ReactiveJpaQueryExecution.PagedExecution()
        } else if (method.isModifyingQuery()) {
            null
        } else {
            ReactiveJpaQueryExecution.SingleEntityExecution()
        }
    }

    val parameterBinder: Lazy<ParameterBinder> = Lazy.of(Supplier { createBinder() })

    override fun execute(parameters: Array<Any?>): Publisher<*> {
        return doExecute(getExecution(), parameters)
    }

    private fun doExecute(execution: ReactiveJpaQueryExecution, parameters: Array<Any?>): Publisher<*> {
        return obtainParameterAccessor(parameters)
            .zipWhen { a -> Mono.fromSupplier { queryMethod.resultProcessor.withDynamicProjection(a) } }
            .cache()
            .flatMapMany<Any> { tuple ->
                val withDynamicProjection = tuple.t2
                val accessor = tuple.t1
                withDynamicProjection.processResult<Publisher<Any>>(
                    execution.execute(this, accessor, SessionContextHolder.currentSession())
                )!!
            }
    }

    private fun obtainParameterAccessor(parameters: Array<Any?>): Mono<ReactiveJpaParametersParameterAccessor> {
        return ReactiveJpaParametersParameterAccessor(
            this.queryMethod, queryMethod.parameters, parameters, sessionFactory
        ).resolveParameters()
    }

    protected open fun getExecution(): ReactiveJpaQueryExecution {
        val execution = this.configuredExecution

        if (execution != null) {
            return execution
        }

        return if (queryMethod.isModifyingQuery()) {
            ReactiveJpaQueryExecution.ModifyingExecution()
        } else {
            ReactiveJpaQueryExecution.SingleEntityExecution()
        }
    }

    @Suppress("UNUSED_PARAMETER")
    protected fun <T : Stage.AbstractQuery> applyHints(query: T, method: ReactiveJpaQueryMethod): T {
        // No hints supported yet
        return query
    }

    @Suppress("UNUSED_PARAMETER")
    protected fun <T : Stage.AbstractQuery> applyQueryHint(query: T, hint: QueryHint) {
        // TODO: no hints supported yet
    }

    private fun applyLockMode(query: Stage.AbstractQuery, method: ReactiveJpaQueryMethod): Stage.AbstractQuery {
        return doApplyLockMode(query, method.getLockModeType())
    }

    protected open fun createBinder(): ParameterBinder {
        return ParameterBinderFactory.createBinder(this.queryMethod.parameters)
    }

    fun createQuery(
        session: Mono<Stage.Session>,
        parameters: ReactiveJpaParametersParameterAccessor
    ): Mono<Stage.AbstractQuery> {
        return createQueryKeepSession(session, parameters, this.queryMethod)
            .map { t ->
                applyLockMode(
                    applyEntityGraphConfiguration(applyHints(t.t2, this.queryMethod), t.t1, this.queryMethod),
                    this.queryMethod
                )
            }
    }

    private fun applyEntityGraphConfiguration(
        query: Stage.AbstractQuery,
        session: Stage.Session,
        method: ReactiveJpaQueryMethod
    ): Stage.AbstractQuery {
        val entityGraph = method.entityGraph

        if (entityGraph != null) {
            val hintsForEntityGraphs = Jpa21Utils.getFetchGraphHint(
                session,
                entityGraph,
                this.queryMethod.entityInformation.javaType
            )
            hintsForEntityGraphs.forEach { _, v -> doApplyEntityGraphConfiguration(query, v as EntityGraph<*>) }
        }

        return query
    }

    // may be used for PagedExecution
    fun createCountQuery(
        session: Mono<Stage.Session>,
        values: ReactiveJpaParametersParameterAccessor
    ): Mono<Stage.AbstractQuery> {
        return doCreateCountQuery(session, values)
    }

    @Suppress("UNUSED_PARAMETER")
    protected open fun getTypeToRead(returnedType: ReturnedType): Optional<Class<*>> {
        // TODO
        return Optional.empty()
    }

    protected fun createQueryKeepSession(
        session: Mono<Stage.Session>,
        accessor: ReactiveJpaParametersParameterAccessor,
        method: ReactiveJpaQueryMethod
    ): Mono<Tuple2<Stage.Session, Stage.AbstractQuery>> {
        return session.zipWhen { s -> doCreateQuery(Mono.just(s), accessor, method) }
    }

    protected abstract fun doCreateQuery(
        session: Mono<Stage.Session>,
        accessor: ReactiveJpaParametersParameterAccessor,
        method: ReactiveJpaQueryMethod
    ): Mono<Stage.AbstractQuery>

    protected abstract fun doCreateCountQuery(
        session: Mono<Stage.Session>,
        accessor: ReactiveJpaParametersParameterAccessor
    ): Mono<Stage.AbstractQuery>

    companion object {
        @Suppress("UNCHECKED_CAST")
        private fun doApplyLockMode(query: Stage.AbstractQuery, lockModeType: LockModeType?): Stage.AbstractQuery {
            if (lockModeType == null) {
                return query
            }

            if (query is Stage.SelectionQuery<*>) {
                return query.setLockMode(lockModeType)
            }

            return query
        }

        @Suppress("UNCHECKED_CAST")
        private fun doApplyEntityGraphConfiguration(
            query: Stage.AbstractQuery,
            entityGraph: EntityGraph<*>
        ): Stage.AbstractQuery {
            if (query is Stage.SelectionQuery<*>) {
                return (query as Stage.SelectionQuery<Any>).setPlan(entityGraph as EntityGraph<Any>)
            }

            return query
        }
    }
}
