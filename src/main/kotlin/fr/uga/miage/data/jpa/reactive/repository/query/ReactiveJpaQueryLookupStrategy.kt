package fr.uga.miage.data.jpa.reactive.repository.query

import jakarta.persistence.EntityManagerFactory
import org.apache.commons.logging.Log
import org.apache.commons.logging.LogFactory
import org.hibernate.reactive.stage.Stage
import org.springframework.data.jpa.provider.PersistenceProvider
import org.springframework.data.jpa.repository.QueryRewriter
import org.springframework.data.jpa.repository.query.EscapeCharacter
import org.springframework.data.projection.ProjectionFactory
import org.springframework.data.repository.core.NamedQueries
import org.springframework.data.repository.core.RepositoryMetadata
import org.springframework.data.repository.query.QueryLookupStrategy
import org.springframework.data.repository.query.QueryMethod
import org.springframework.data.repository.query.RepositoryQuery
import org.springframework.data.repository.query.ValueExpressionDelegate
import org.springframework.util.StringUtils
import java.lang.reflect.Method

object ReactiveJpaQueryLookupStrategy {
    private val LOG: Log = LogFactory.getLog(ReactiveJpaQueryLookupStrategy::class.java)

    private val NO_QUERY: RepositoryQuery = NoQuery()

    fun create(
        entityManagerFactory: EntityManagerFactory,
        sessionFactory: Stage.SessionFactory,
        queryMethodFactory: ReactiveJpaQueryMethodFactory,
        key: QueryLookupStrategy.Key?,
        valueExpressionDelegate: ValueExpressionDelegate,
        queryRewriterProvider: ReactiveQueryRewriterProvider,
        escape: EscapeCharacter
    ): QueryLookupStrategy {
        return when (key ?: QueryLookupStrategy.Key.CREATE_IF_NOT_FOUND) {
            QueryLookupStrategy.Key.CREATE -> CreateQueryLookupStrategy(
                entityManagerFactory, sessionFactory, queryMethodFactory, queryRewriterProvider, escape
            )

            QueryLookupStrategy.Key.USE_DECLARED_QUERY -> DeclaredQueryLookupStrategy(
                entityManagerFactory, sessionFactory, queryMethodFactory, valueExpressionDelegate, queryRewriterProvider
            )

            QueryLookupStrategy.Key.CREATE_IF_NOT_FOUND -> CreateIfNotFoundQueryLookupStrategy(
                sessionFactory,
                queryMethodFactory,
                CreateQueryLookupStrategy(
                    entityManagerFactory, sessionFactory, queryMethodFactory, queryRewriterProvider, escape
                ),
                DeclaredQueryLookupStrategy(
                    entityManagerFactory, sessionFactory, queryMethodFactory, valueExpressionDelegate,
                    queryRewriterProvider
                ),
                queryRewriterProvider
            )
        }
    }

    abstract class AbstractQueryLookupStrategy(
        protected val sessionFactory: Stage.SessionFactory,
        protected val queryMethodFactory: ReactiveJpaQueryMethodFactory,
        protected val queryRewriterProvider: ReactiveQueryRewriterProvider
    ) : QueryLookupStrategy {

        override fun resolveQuery(
            method: Method,
            metadata: RepositoryMetadata,
            factory: ProjectionFactory,
            namedQueries: NamedQueries
        ): RepositoryQuery {
            val queryMethod = queryMethodFactory.build0(method, metadata, factory)
            return resolveQuery(
                queryMethod,
                queryRewriterProvider.getQueryRewriter(queryMethod),
                sessionFactory,
                namedQueries
            )
        }

        abstract fun resolveQuery(
            method: ReactiveJpaQueryMethod,
            queryRewriter: QueryRewriter,
            sessionFactory: Stage.SessionFactory,
            namedQueries: NamedQueries
        ): RepositoryQuery
    }

    class CreateQueryLookupStrategy(
        private val entityManagerFactory: EntityManagerFactory,
        sessionFactory: Stage.SessionFactory,
        queryMethodFactory: ReactiveJpaQueryMethodFactory,
        queryRewriterProvider: ReactiveQueryRewriterProvider,
        private val escape: EscapeCharacter
    ) : AbstractQueryLookupStrategy(sessionFactory, queryMethodFactory, queryRewriterProvider) {

        override fun resolveQuery(
            method: ReactiveJpaQueryMethod,
            queryRewriter: QueryRewriter,
            sessionFactory: Stage.SessionFactory,
            namedQueries: NamedQueries
        ): RepositoryQuery {
            return PartTreeReactiveJpaQuery(method, entityManagerFactory, sessionFactory, escape)
        }
    }

    class DeclaredQueryLookupStrategy(
        private val entityManagerFactory: EntityManagerFactory,
        sessionFactory: Stage.SessionFactory,
        queryMethodFactory: ReactiveJpaQueryMethodFactory,
        private val valueExpressionDelegate: ValueExpressionDelegate,
        queryRewriterProvider: ReactiveQueryRewriterProvider
    ) : AbstractQueryLookupStrategy(sessionFactory, queryMethodFactory, queryRewriterProvider) {

        override fun resolveQuery(
            method: ReactiveJpaQueryMethod,
            queryRewriter: QueryRewriter,
            sessionFactory: Stage.SessionFactory,
            namedQueries: NamedQueries
        ): RepositoryQuery {
            // TODO: stored procedures are not supported yet

            if (StringUtils.hasText(method.annotatedQuery)) {
                if (method.hasAnnotatedQueryName()) {
                    LOG.warn(
                        String.format(
                            "Query method %s is annotated with both, a query and a query name; Using the declared query",
                            method
                        )
                    )
                }

                return ReactiveJpaQueryFactory.INSTANCE.fromMethodWithQueryString(
                    method,
                    sessionFactory,
                    method.requiredAnnotatedQuery,
                    getCountQuery(method, namedQueries, entityManagerFactory),
                    queryRewriter,
                    valueExpressionDelegate
                )
            }

            val name = method.namedQueryName
            if (namedQueries.hasQuery(name)) {
                return ReactiveJpaQueryFactory.INSTANCE.fromMethodWithQueryString(
                    method,
                    sessionFactory,
                    namedQueries.getQuery(name),
                    getCountQuery(method, namedQueries, entityManagerFactory),
                    queryRewriter,
                    valueExpressionDelegate
                )
            }

            return NamedQuery.lookupFrom(method, sessionFactory, entityManagerFactory) ?: NO_QUERY
        }

        private fun getCountQuery(
            method: ReactiveJpaQueryMethod,
            namedQueries: NamedQueries,
            emf: EntityManagerFactory
        ): String? {
            if (StringUtils.hasText(method.countQuery)) {
                return method.countQuery
            }

            val queryName = method.namedCountQueryName

            if (!StringUtils.hasText(queryName)) {
                return method.countQuery
            }

            if (namedQueries.hasQuery(queryName)) {
                return namedQueries.getQuery(queryName)
            }

            if (NamedQuery.hasNamedQuery(emf, queryName)) {
                try {
                    emf.createEntityManager().use { em ->
                        return PersistenceProvider.fromEntityManager(em)
                            .extractQueryString(em.createNamedQuery(queryName))
                    }
                } catch (e: Exception) {
                    LOG.warn(e.message, e)
                }
            }

            return null
        }
    }

    class CreateIfNotFoundQueryLookupStrategy(
        sessionFactory: Stage.SessionFactory,
        queryMethodFactory: ReactiveJpaQueryMethodFactory,
        private val createStrategy: CreateQueryLookupStrategy,
        private val lookupStrategy: DeclaredQueryLookupStrategy,
        queryRewriterProvider: ReactiveQueryRewriterProvider
    ) : AbstractQueryLookupStrategy(sessionFactory, queryMethodFactory, queryRewriterProvider) {

        override fun resolveQuery(
            method: ReactiveJpaQueryMethod,
            queryRewriter: QueryRewriter,
            sessionFactory: Stage.SessionFactory,
            namedQueries: NamedQueries
        ): RepositoryQuery {
            val lookupQuery = lookupStrategy.resolveQuery(method, queryRewriter, sessionFactory, namedQueries)

            if (lookupQuery !== NO_QUERY) {
                return lookupQuery
            }

            return createStrategy.resolveQuery(method, queryRewriter, sessionFactory, namedQueries)
        }
    }

    class NoQuery : RepositoryQuery {
        override fun execute(parameters: Array<Any?>): Any? {
            throw IllegalStateException("NoQuery should not be executed!")
        }

        override fun getQueryMethod(): QueryMethod {
            throw IllegalStateException("NoQuery does not have a QueryMethod!")
        }
    }
}
