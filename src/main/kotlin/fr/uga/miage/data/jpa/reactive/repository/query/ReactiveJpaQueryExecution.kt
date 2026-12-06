package fr.uga.miage.data.jpa.reactive.repository.query

import org.hibernate.reactive.stage.Stage
import org.reactivestreams.Publisher
import org.springframework.data.support.PageableExecutionUtils
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.util.concurrent.CompletionStage
import java.util.function.LongSupplier

/**
 * @author nicomr70
 */
abstract class ReactiveJpaQueryExecution {

    fun execute(
        query: AbstractReactiveJpaQuery,
        accessor: ReactiveJpaParametersParameterAccessor,
        session: Mono<Stage.Session>
    ): Publisher<*> {
        return doExecute(query.createQuery(session, accessor), query, accessor, session)
    }

    protected abstract fun doExecute(
        query: Mono<Stage.AbstractQuery>,
        reactiveJpaQuery: AbstractReactiveJpaQuery,
        accessor: ReactiveJpaParametersParameterAccessor,
        session: Mono<Stage.Session>
    ): Publisher<*>

    @Suppress("UNCHECKED_CAST")
    protected fun resultList(query: Stage.AbstractQuery): Mono<List<Any>> =
        Mono.defer { Mono.fromCompletionStage((query as Stage.SelectionQuery<Any>).resultList) }

    class CollectionExecution : ReactiveJpaQueryExecution() {
        override fun doExecute(
            query: Mono<Stage.AbstractQuery>,
            reactiveJpaQuery: AbstractReactiveJpaQuery,
            accessor: ReactiveJpaParametersParameterAccessor,
            session: Mono<Stage.Session>
        ): Publisher<*> {
            return query
                .flatMap { q -> resultList(q) }
                .flatMapMany { Flux.fromIterable(it) }
        }
    }

    class SingleEntityExecution : ReactiveJpaQueryExecution() {
        @Suppress("UNCHECKED_CAST")
        override fun doExecute(
            query: Mono<Stage.AbstractQuery>,
            reactiveJpaQuery: AbstractReactiveJpaQuery,
            accessor: ReactiveJpaParametersParameterAccessor,
            session: Mono<Stage.Session>
        ): Publisher<*> {
            return query.flatMap { q ->
                Mono.defer { Mono.fromCompletionStage((q as Stage.SelectionQuery<Any>).singleResult) }
            }
        }
    }

    class PagedExecution : ReactiveJpaQueryExecution() {
        @Suppress("UNCHECKED_CAST")
        override fun doExecute(
            query: Mono<Stage.AbstractQuery>,
            reactiveJpaQuery: AbstractReactiveJpaQuery,
            accessor: ReactiveJpaParametersParameterAccessor,
            session: Mono<Stage.Session>
        ): Publisher<*> {
            return query
                .flatMap { q -> resultList(q) }
                .zipWhen {
                    reactiveJpaQuery.createCountQuery(session, accessor)
                        .flatMap { q ->
                            Mono.fromCompletionStage((q as Stage.SelectionQuery<Long>).resultList)
                        }
                        .map { counts -> counts.sumOf { it } }
                }
                .map { t ->
                    PageableExecutionUtils.getPage(t.t1, accessor.pageable, LongSupplier { t.t2 })
                }
        }
    }

    class ModifyingExecution : ReactiveJpaQueryExecution() {
        override fun doExecute(
            query: Mono<Stage.AbstractQuery>,
            reactiveJpaQuery: AbstractReactiveJpaQuery,
            accessor: ReactiveJpaParametersParameterAccessor,
            session: Mono<Stage.Session>
        ): Publisher<*> = executeUpdate(query)
    }

    class DeleteExecution(private val sessionFactory: Stage.SessionFactory?) : ReactiveJpaQueryExecution() {
        override fun doExecute(
            query: Mono<Stage.AbstractQuery>,
            reactiveJpaQuery: AbstractReactiveJpaQuery,
            accessor: ReactiveJpaParametersParameterAccessor,
            session: Mono<Stage.Session>
        ): Publisher<*> = executeUpdate(query).map { it.toLong() }
    }

    class ExistsExecution : ReactiveJpaQueryExecution() {
        override fun doExecute(
            query: Mono<Stage.AbstractQuery>,
            reactiveJpaQuery: AbstractReactiveJpaQuery,
            accessor: ReactiveJpaParametersParameterAccessor,
            session: Mono<Stage.Session>
        ): Publisher<*> {
            return query
                .flatMap { q -> resultList(q) }
                .map { it.isNotEmpty() }
        }
    }

    class ProcedureExecution(private val collectionQuery: Boolean) : ReactiveJpaQueryExecution() {
        override fun doExecute(
            query: Mono<Stage.AbstractQuery>,
            reactiveJpaQuery: AbstractReactiveJpaQuery,
            accessor: ReactiveJpaParametersParameterAccessor,
            session: Mono<Stage.Session>
        ): Publisher<*> {
            // TODO
            return Mono.empty<Any>()
        }

        companion object {
            private const val NO_SURROUNDING_TRANSACTION =
                "You're trying to execute a @Procedure method without a surrounding transaction that keeps the connection open so that the ResultSet can actually be consumed; Make sure the consumer code uses @Transactional or any other way of declaring a (read-only) transaction"
        }
    }

    companion object {
        private fun executeUpdate(query: Mono<Stage.AbstractQuery>): Mono<Int> {
            return query.flatMap { q ->
                Mono.defer { Mono.fromCompletionStage((q as Stage.MutationQuery).executeUpdate()) }
            }
        }
    }
}
