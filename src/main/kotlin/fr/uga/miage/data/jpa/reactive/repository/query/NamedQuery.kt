package fr.uga.miage.data.jpa.reactive.repository.query

import fr.uga.miage.data.jpa.reactive.repository.query.QueryParameterSetter.QueryMetadataCache
import jakarta.persistence.EntityManagerFactory
import jakarta.persistence.Tuple
import org.apache.commons.logging.Log
import org.apache.commons.logging.LogFactory
import org.hibernate.reactive.stage.Stage
import org.springframework.data.repository.query.QueryCreationException
import org.springframework.data.repository.query.RepositoryQuery
import org.springframework.data.repository.query.ReturnedType
import reactor.core.publisher.Mono
import java.util.Optional
import java.util.concurrent.locks.ReentrantLock

/**
 * @author nicomr70
 */
class NamedQuery private constructor(
    method: ReactiveJpaQueryMethod,
    sessionFactory: Stage.SessionFactory,
    emf: EntityManagerFactory
) : AbstractReactiveJpaQuery(method, sessionFactory) {
    private val queryName: String = method.namedQueryName
    private val countQueryName: String = method.namedCountQueryName
    private val countProjection: String? = method.countQueryProjection
    private val metadataCache = QueryMetadataCache()

    private val lock = ReentrantLock()

    private val namedCountQueryIsPresent: Boolean
    private var declaredQuery: DeclaredQuery? = null

    @Volatile
    private var fullyInitialized = false

    init {
        val parameters = method.parameters
        check(!parameters.hasSortParameter()) {
            String.format(
                "Finder method %s is backed by a NamedQuery and must "
                        + "not contain a sort parameter as we cannot modify the query; Use @Query instead",
                method
            )
        }

        if (parameters.hasPageableParameter()) {
            LOG.warn(
                String.format(
                    "Finder method %s is backed by a NamedQuery but contains a Pageable parameter; Sorting delivered via this Pageable will not be applied",
                    method
                )
            )
        }

        this.namedCountQueryIsPresent = hasNamedQuery(emf, countQueryName)
    }

    @Suppress("UNCHECKED_CAST")
    override fun doCreateQuery(
        session: Mono<Stage.Session>,
        accessor: ReactiveJpaParametersParameterAccessor,
        method: ReactiveJpaQueryMethod
    ): Mono<Stage.AbstractQuery> {
        val processor = queryMethod.resultProcessor.withDynamicProjection(accessor)

        return session
            .doOnNext { initialize(it) }
            .zipWhen { Mono.fromSupplier { getTypeToRead(processor.returnedType) } }
            .map<Stage.SelectionQuery<Any>> { t ->
                val s = t.t1
                val typeToRead = t.t2
                if (typeToRead.isEmpty) {
                    s.createNamedQuery<Any>(queryName)
                } else {
                    s.createNamedQuery(queryName, typeToRead.get() as Class<Any>)
                }
            }
            .zipWhen { q -> Mono.fromSupplier { metadataCache.getMetadata(queryName, q) } }
            .flatMap { t -> parameterBinder.get().bindAndPrepare(t.t1, t.t2, accessor) }
    }

    override fun doCreateCountQuery(
        session: Mono<Stage.Session>,
        accessor: ReactiveJpaParametersParameterAccessor
    ): Mono<Stage.AbstractQuery> {
        return session
            .doOnNext { initialize(it) }
            .flatMap { s ->
                val cacheKey: String
                val countQuery: Stage.AbstractQuery
                if (namedCountQueryIsPresent) {
                    cacheKey = countQueryName
                    countQuery = s.createNamedQuery(countQueryName, Long::class.javaObjectType)
                } else {
                    val countQueryString = declaredQuery!!.deriveCountQuery(null, countProjection).queryString
                    cacheKey = countQueryString
                    countQuery = s.createQuery(countQueryString, Long::class.javaObjectType)
                }

                val metadata = metadataCache.getMetadata(cacheKey, countQuery)
                parameterBinder.get().bind(countQuery, metadata, accessor)
            }
    }

    override fun getTypeToRead(returnedType: ReturnedType): Optional<Class<*>> {
        if (queryMethod.isNativeQuery()) {
            val type = returnedType.returnedType
            val domainType = returnedType.domainType

            // Domain or subtype -> use return type
            if (domainType.isAssignableFrom(type)) {
                return Optional.of(type)
            }

            // Domain type supertype -> use domain type
            if (type.isAssignableFrom(domainType)) {
                return Optional.of(domainType)
            }

            // Tuples for projection interfaces or explicit SQL mappings for everything else
            return if (type.isInterface) Optional.of(Tuple::class.java) else Optional.empty()
        }

        return if (declaredQuery!!.hasConstructorExpression()) Optional.empty() else super.getTypeToRead(returnedType)
    }

    private fun initialize(session: Stage.Session) {
        if (fullyInitialized) {
            return
        }

        lock.lock()
        try {
            val extractor = queryMethod.queryExtractor

            val query = session.createNamedQuery<Any>(queryName)
            val queryString = extractor.extractQueryString(query)
            this.declaredQuery = DeclaredQuery.of(queryString, false)

            val needToCreateCountQuery = !namedCountQueryIsPresent && queryMethod.parameters.hasLimitingParameters()

            if (needToCreateCountQuery && !extractor.canExtractQuery()) {
                throw QueryCreationException.create(queryMethod, CANNOT_EXTRACT_QUERY)
            }

            fullyInitialized = true
        } finally {
            lock.unlock()
        }
    }

    companion object {
        private const val CANNOT_EXTRACT_QUERY =
            "Your persistence provider does not support extracting the JPQL query from a " +
                    "named query thus you can't use Pageable inside your query method; Make sure you " +
                    "have a JpaDialect configured at your EntityManagerFactoryBean as this affects " +
                    "discovering the concrete persistence provider"

        private val LOG: Log = LogFactory.getLog(NamedQuery::class.java)

        fun lookupFrom(
            method: ReactiveJpaQueryMethod,
            sessionFactory: Stage.SessionFactory,
            emf: EntityManagerFactory
        ): RepositoryQuery? {
            val queryName = method.namedQueryName

            if (LOG.isDebugEnabled) {
                LOG.debug(String.format("Looking up named query %s", queryName))
            }

            if (!hasNamedQuery(emf, queryName)) {
                return null
            }

            if (method.isScrollQuery) {
                throw QueryCreationException.create(
                    method, "Scroll queries are not supported using String-based queries"
                )
            }

            return try {
                val query: RepositoryQuery = NamedQuery(method, sessionFactory, emf)
                if (LOG.isDebugEnabled) {
                    LOG.debug(String.format("Found named query %s", queryName))
                }
                query
            } catch (e: IllegalArgumentException) {
                null
            }
        }

        fun hasNamedQuery(emf: EntityManagerFactory, queryName: String): Boolean {
            try {
                emf.createEntityManager().use { lookupEm ->
                    lookupEm.createNamedQuery(queryName)
                    return true
                }
            } catch (e: IllegalArgumentException) {
                if (LOG.isDebugEnabled) {
                    LOG.debug(String.format("Did not find named query %s", queryName))
                }
                return false
            }
        }
    }
}
