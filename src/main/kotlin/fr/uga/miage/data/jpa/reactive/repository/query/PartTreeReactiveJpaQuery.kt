package fr.uga.miage.data.jpa.reactive.repository.query

import fr.uga.miage.data.jpa.reactive.repository.query.QueryParameterSetter.QueryMetadataCache
import jakarta.persistence.EntityManagerFactory
import jakarta.persistence.criteria.CommonAbstractCriteria
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.CriteriaDelete
import jakarta.persistence.criteria.CriteriaQuery
import jakarta.persistence.criteria.Predicate
import org.hibernate.reactive.stage.Stage
import org.springframework.data.domain.OffsetScrollPosition
import org.springframework.data.domain.ScrollPosition
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.query.EscapeCharacter
import org.springframework.data.jpa.repository.support.JpaMetamodelEntityInformation
import org.springframework.data.repository.query.ReturnedType
import org.springframework.data.repository.query.parser.Part
import org.springframework.data.repository.query.parser.PartTree
import reactor.core.publisher.Mono

class PartTreeReactiveJpaQuery @JvmOverloads constructor(
    method: ReactiveJpaQueryMethod,
    entityManagerFactory: EntityManagerFactory,
    sessionFactory: Stage.SessionFactory,
    private val escape: EscapeCharacter = EscapeCharacter.DEFAULT
) : AbstractReactiveJpaQuery(method, sessionFactory) {
    private val tree: PartTree
    private val parameters: ReactiveJpaParameters = method.parameters

    private val query: QueryPreparer<*>
    private val countQuery: QueryPreparer<*>
    private val entityInformation: JpaMetamodelEntityInformation<*, Any>

    init {
        val domainClass: Class<*> = method.entityInformation.javaType
        val persistenceUnitUtil = entityManagerFactory.persistenceUnitUtil

        @Suppress("UNCHECKED_CAST")
        this.entityInformation = JpaMetamodelEntityInformation<Any, Any>(
            domainClass as Class<Any>, sessionFactory.metamodel, persistenceUnitUtil
        )

        val recreationRequired = parameters.hasDynamicProjection()
                || parameters.potentiallySortsDynamically()
                || method.isScrollQuery

        try {
            this.tree = PartTree(method.name, domainClass)
            validate(tree, parameters, method.toString())
            this.countQuery = CountQueryPreparer(recreationRequired)
            this.query = if (tree.isCountProjection) {
                countQuery
            } else if (tree.isDelete) {
                DeleteQueryPreparer(recreationRequired)
            } else {
                SelectQueryPreparer(recreationRequired)
            }
        } catch (o_O: Exception) {
            throw IllegalArgumentException(
                String.format("Failed to create query for method %s; %s", method, o_O.message), o_O
            )
        }
    }

    override fun doCreateQuery(
        session: Mono<Stage.Session>,
        accessor: ReactiveJpaParametersParameterAccessor,
        method: ReactiveJpaQueryMethod
    ): Mono<Stage.AbstractQuery> {
        return query.createQuery(session, accessor)
    }

    override fun doCreateCountQuery(
        session: Mono<Stage.Session>,
        accessor: ReactiveJpaParametersParameterAccessor
    ): Mono<Stage.AbstractQuery> {
        return countQuery.createQuery(session, accessor)
    }

    override fun getExecution(): ReactiveJpaQueryExecution {
        if (this.tree.isDelete) {
            return ReactiveJpaQueryExecution.DeleteExecution(sessionFactory)
        } else if (this.tree.isExistsProjection) {
            return ReactiveJpaQueryExecution.ExistsExecution()
        }

        return super.getExecution()
    }

    abstract inner class QueryPreparer<C : CommonAbstractCriteria>(recreateQueries: Boolean) {
        protected val cachedCriteria: C?
        protected val cachedParameterBinder: ParameterBinder?
        protected val metadataCache: QueryMetadataCache = QueryMetadataCache()

        init {
            val creator = createCreator(null)

            if (recreateQueries) {
                this.cachedCriteria = null
                this.cachedParameterBinder = null
            } else {
                this.cachedCriteria = creator.createQuery()
                this.cachedParameterBinder = getBinder(creator.parameterExpressions)
            }
        }

        fun createQuery(
            session: Mono<Stage.Session>,
            accessor: ReactiveJpaParametersParameterAccessor
        ): Mono<Stage.AbstractQuery> {
            return session.flatMap { s ->
                var criteriaQuery: C? = cachedCriteria
                var parameterBinder: ParameterBinder? = cachedParameterBinder

                if (criteriaQuery == null || accessor.hasBindableNullValue()) {
                    val creator = createCreator(accessor)
                    criteriaQuery = creator.createQuery(getDynamicSort(accessor))
                    parameterBinder = getBinder(creator.parameterExpressions)
                }

                if (parameterBinder == null) {
                    return@flatMap Mono.error<Stage.AbstractQuery>(IllegalStateException("ParameterBinder is null"))
                }

                val jpaQuery = createQuery(s, criteriaQuery!!)
                val scrollPosition = if (accessor.parameters.hasScrollPositionParameter()) {
                    accessor.scrollPosition
                } else {
                    null
                }

                invokeBinding(parameterBinder, jpaQuery, accessor, this.metadataCache)
                    .map { restrictMaxResultsIfNecessary(it, scrollPosition) }
            }
        }

        protected open fun restrictMaxResultsIfNecessary(
            query: Stage.AbstractQuery,
            scrollPosition: ScrollPosition?
        ): Stage.AbstractQuery {
            val tmp = query as Stage.SelectionQuery<*>
            if (scrollPosition is OffsetScrollPosition) {
                tmp.setFirstResult(Math.toIntExact(scrollPosition.offset))
            }

            if (tree.isLimiting) {
                val maxResults = tree.maxResults!!
                if (tmp.maxResults != Int.MAX_VALUE) {
                    // In order to return the correct results, we have to adjust the first result offset to be
                    // returned if:
                    // - a Pageable parameter is present
                    // - AND the requested page number > 0
                    // - AND the requested page size was bigger than the derived result limitation via the
                    //   First/Top keyword.
                    if (tmp.maxResults > maxResults && tmp.firstResult > 0) {
                        tmp.setFirstResult(tmp.firstResult - (tmp.maxResults - maxResults))
                    }
                }

                tmp.setMaxResults(maxResults)
            }

            if (tree.isExistsProjection) {
                tmp.setMaxResults(1)
            }

            return tmp
        }

        protected abstract fun createQuery(session: Stage.Session, criteria: C): Stage.AbstractQuery

        protected abstract fun createCreator(accessor: ReactiveJpaParametersParameterAccessor?): AbstractQueryCreator<C, Predicate>

        protected open fun invokeBinding(
            binder: ParameterBinder,
            query: Stage.AbstractQuery,
            accessor: ReactiveJpaParametersParameterAccessor,
            metadataCache: QueryMetadataCache
        ): Mono<Stage.AbstractQuery> {
            val metadata = metadataCache.getMetadata("query", query)

            return binder.bindAndPrepare(query, metadata, accessor)
        }

        private fun getBinder(expressions: List<ParameterMetadataProvider.ParameterMetadata<*>>): ParameterBinder {
            return ParameterBinderFactory.createCriteriaBinder(parameters, expressions)
        }

        private fun getDynamicSort(accessor: ReactiveJpaParametersParameterAccessor): Sort {
            return if (parameters.potentiallySortsDynamically()) accessor.sort else Sort.unsorted()
        }
    }

    private fun newProvider(
        builder: CriteriaBuilder,
        accessor: ReactiveJpaParametersParameterAccessor?
    ): ParameterMetadataProvider {
        return if (accessor != null) {
            ParameterMetadataProvider(builder, accessor, escape)
        } else {
            ParameterMetadataProvider(builder, parameters, escape)
        }
    }

    private inner class CountQueryPreparer(recreateQueries: Boolean) : QueryPreparer<CriteriaQuery<*>>(recreateQueries) {
        @Suppress("UNCHECKED_CAST")
        override fun createQuery(session: Stage.Session, criteria: CriteriaQuery<*>): Stage.AbstractQuery {
            return session.createQuery(criteria as CriteriaQuery<Any>)
        }

        override fun createCreator(
            accessor: ReactiveJpaParametersParameterAccessor?
        ): ReactiveJpaCountQueryCreator {
            val builder = sessionFactory.criteriaBuilder
            val provider = newProvider(builder, accessor)

            return ReactiveJpaCountQueryCreator(tree, queryMethod.resultProcessor.returnedType, builder, provider)
        }

        override fun invokeBinding(
            binder: ParameterBinder,
            query: Stage.AbstractQuery,
            accessor: ReactiveJpaParametersParameterAccessor,
            metadataCache: QueryMetadataCache
        ): Mono<Stage.AbstractQuery> {
            val metadata = metadataCache.getMetadata("countquery", query)

            return binder.bind(query, metadata, accessor)
        }
    }

    private inner class SelectQueryPreparer(recreateQueries: Boolean) : QueryPreparer<CriteriaQuery<*>>(recreateQueries) {
        @Suppress("UNCHECKED_CAST")
        override fun createQuery(session: Stage.Session, criteria: CriteriaQuery<*>): Stage.AbstractQuery {
            return session.createQuery(criteria as CriteriaQuery<Any>)
        }

        override fun createCreator(
            accessor: ReactiveJpaParametersParameterAccessor?
        ): ReactiveJpaCriteriaQueryCreator {
            val builder = sessionFactory.criteriaBuilder
            val processor = queryMethod.resultProcessor

            val provider = newProvider(builder, accessor)
            val returnedType: ReturnedType = if (accessor != null) {
                processor.withDynamicProjection(accessor).returnedType
            } else {
                processor.returnedType
            }

            return ReactiveJpaCriteriaQueryCreator(tree, returnedType, builder, provider)
        }
    }

    private inner class DeleteQueryPreparer(recreateQueries: Boolean) : QueryPreparer<CriteriaDelete<*>>(recreateQueries) {
        override fun createCreator(
            accessor: ReactiveJpaParametersParameterAccessor?
        ): ReactiveJpaCriteriaDeleteQueryCreator {
            val builder = sessionFactory.criteriaBuilder
            val provider = newProvider(builder, accessor)

            return ReactiveJpaCriteriaDeleteQueryCreator(
                tree, queryMethod.resultProcessor.returnedType, builder, provider
            )
        }

        @Suppress("UNCHECKED_CAST")
        override fun createQuery(session: Stage.Session, criteria: CriteriaDelete<*>): Stage.AbstractQuery {
            return session.createQuery(criteria as CriteriaDelete<Any>)
        }

        override fun restrictMaxResultsIfNecessary(
            query: Stage.AbstractQuery,
            scrollPosition: ScrollPosition?
        ): Stage.AbstractQuery = query
    }

    companion object {
        private fun validate(tree: PartTree, parameters: ReactiveJpaParameters, methodName: String) {
            var argCount = 0
            for (orPart in tree) {
                for (part in orPart) {
                    val numberOfArguments = part.numberOfArguments
                    for (i in 0..<numberOfArguments) {
                        throwExceptionOnArgumentMismatch(methodName, part, parameters, argCount)
                        argCount++
                    }
                }
            }
        }

        private fun throwExceptionOnArgumentMismatch(
            methodName: String,
            part: Part,
            parameters: ReactiveJpaParameters,
            index: Int
        ) {
            val type = part.type
            val property = part.property.toDotPath()

            check(parameters.bindableParameters.hasParameterAt(index)) {
                String.format(
                    "Method %s expects at least %d arguments but only found %d; This leaves an operator of type %s for property %s unbound",
                    methodName, index + 1, index, type.name, property
                )
            }

            val parameter = parameters.getBindableParameter(index)

            check(!(expectsCollection(type) && !parameterIsCollectionLike(parameter))) {
                wrongParameterTypeMessage(methodName, property, type, "Collection", parameter)
            }
            check(!(!expectsCollection(type) && !parameterIsScalarLike(parameter))) {
                wrongParameterTypeMessage(methodName, property, type, "scalar", parameter)
            }
        }

        private fun wrongParameterTypeMessage(
            methodName: String,
            property: String,
            operatorType: Part.Type,
            expectedArgumentType: String,
            parameter: ReactiveJpaParameters.JpaParameter
        ): String {
            return String.format(
                "Operator %s on %s requires a %s argument, found %s in method %s",
                operatorType.name, property, expectedArgumentType, parameter.type, methodName
            )
        }

        private fun parameterIsCollectionLike(parameter: ReactiveJpaParameters.JpaParameter): Boolean {
            return Iterable::class.java.isAssignableFrom(parameter.type) || parameter.type.isArray
        }

        private fun parameterIsScalarLike(parameter: ReactiveJpaParameters.JpaParameter): Boolean {
            return !Iterable::class.java.isAssignableFrom(parameter.type)
        }

        private fun expectsCollection(type: Part.Type): Boolean {
            return type == Part.Type.IN || type == Part.Type.NOT_IN
        }
    }
}
