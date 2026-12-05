package fr.uga.miage.data.jpa.reactive.repository.query

import jakarta.persistence.Parameter
import jakarta.persistence.TemporalType
import jakarta.persistence.criteria.ParameterExpression
import org.apache.commons.logging.LogFactory
import org.hibernate.reactive.stage.Stage
import org.springframework.data.core.NullableWrapperConverters
import org.springframework.util.Assert
import reactor.core.publisher.Mono
import java.util.Date

private val LOG = LogFactory.getLog(QueryParameterSetter::class.java)

/**
 * @author nicomr70
 */
fun interface QueryParameterSetter {
    fun setParameter(
        query: BindableQuery,
        accessor: ReactiveJpaParametersParameterAccessor,
        errorHandling: ErrorHandling
    ): Mono<Void>

    class NamedOrIndexedQueryParameterSetter(
        private val valueEvaluator: ParameterValueEvaluator,
        private val binding: ParameterBinding,
        private val parameter: Parameter<*>,
        private val temporalType: TemporalType?
    ) : QueryParameterSetter {

        @Suppress("UNCHECKED_CAST")
        override fun setParameter(
            query: BindableQuery,
            accessor: ReactiveJpaParametersParameterAccessor,
            errorHandling: ErrorHandling
        ): Mono<Void> {
            if (temporalType != null) {
                // TODO
                return Mono.empty()
            }

            return valueEvaluator
                .evaluate(accessor)
                .map { valueToBind -> binding.prepare(valueToBind) }
                .doOnNext { value ->
                    val unwrapped: Any? =
                        if (NullableWrapperConverters.supports(value.javaClass)) {
                            NullableWrapperConverters.unwrap(value)
                        } else {
                            value
                        }
                    if (parameter is ParameterExpression<*>) {
                        errorHandling.execute { query.setParameter(parameter as Parameter<Any?>, unwrapped) }
                    } else if (parameter.name != null) {
                        errorHandling.execute { query.setParameter(parameter.name, unwrapped) }
                    } else {
                        val position = parameter.position
                        if (position != null) {
                            errorHandling.execute { query.setParameter(position, unwrapped) }
                        }
                    }
                }
                .then()
        }
    }

    enum class ErrorHandling {
        STRICT {
            override fun execute(block: Runnable) {
                block.run()
            }
        },

        LENIENT {
            override fun execute(block: Runnable) {
                try {
                    block.run()
                } catch (rex: RuntimeException) {
                    LOG.info("Silently ignoring", rex)
                }
            }
        };

        abstract fun execute(block: Runnable)
    }

    class QueryMetadataCache {
        @Volatile
        private var cache: Map<String, QueryMetadata> = emptyMap()

        fun getMetadata(cacheKey: String, query: Stage.AbstractQuery): QueryMetadata {
            var queryMetadata = cache[cacheKey]

            if (queryMetadata == null) {
                queryMetadata = QueryMetadata(query)

                val newCache: Map<String, QueryMetadata> =
                    if (this.cache.isEmpty()) {
                        java.util.Collections.singletonMap(cacheKey, queryMetadata)
                    } else {
                        HashMap(this.cache).also { it[cacheKey] = queryMetadata }
                    }

                synchronized(this) {
                    this.cache = newCache
                }
            }

            return queryMetadata
        }
    }

    open class QueryMetadata {
        private val namedParameters = false
        val parameters: Set<Parameter<*>> = HashSet()
        private val registerExcessParameters = false

        constructor(@Suppress("UNUSED_PARAMETER") query: Stage.AbstractQuery)

        constructor(@Suppress("UNUSED_PARAMETER") metadata: QueryMetadata)

        fun withQuery(query: Stage.AbstractQuery): BindableQuery = BindableQuery(this, query)

        fun hasNamedParameters(): Boolean = this.namedParameters

        fun registerExcessParameters(): Boolean = this.registerExcessParameters
    }

    class BindableQuery : QueryMetadata {
        val query: Stage.AbstractQuery

        constructor(metadata: QueryMetadata, query: Stage.AbstractQuery) : super(metadata) {
            this.query = query
        }

        private constructor(query: Stage.AbstractQuery) : super(query) {
            this.query = query
        }

        fun <T> setParameter(param: Parameter<T>, value: T): Stage.AbstractQuery = query.setParameter(param, value)

        @Suppress("UNUSED_PARAMETER")
        fun setParameter(param: Parameter<Date>, value: Date, temporalType: TemporalType): Stage.AbstractQuery =
            query.setParameter(param, value)

        fun setParameter(name: String, value: Any?): Stage.AbstractQuery = query.setParameter(name, value)

        @Suppress("UNUSED_PARAMETER")
        fun setParameter(name: String, value: Date, temporalType: TemporalType): Stage.AbstractQuery =
            query.setParameter(name, value)

        fun setParameter(position: Int, value: Any?): Stage.AbstractQuery = query.setParameter(position, value)

        @Suppress("UNUSED_PARAMETER")
        fun setParameter(position: Int, value: Date, temporalType: TemporalType): Stage.AbstractQuery =
            query.setParameter(position, value)

        companion object {
            fun from(query: Stage.AbstractQuery): BindableQuery = BindableQuery(query)
        }
    }

    companion object {
        val NOOP: QueryParameterSetter = QueryParameterSetter { _, _, _ -> Mono.empty() }
    }
}
