package fr.uga.miage.data.jpa.reactive.repository.support

import fr.uga.miage.data.jpa.reactive.core.StageReactiveJpaEntityOperations
import fr.uga.miage.data.jpa.reactive.repository.query.Jpa21Utils
import fr.uga.miage.data.jpa.reactive.repository.query.QueryUtils
import fr.uga.miage.jpa.reactive.connection.SessionContextHolder.currentSession
import jakarta.persistence.NoResultException
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.CriteriaQuery
import jakarta.persistence.criteria.ParameterExpression
import jakarta.persistence.criteria.Path
import jakarta.persistence.criteria.Predicate
import jakarta.persistence.criteria.Root
import org.hibernate.reactive.stage.Stage
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.query.JpaEntityGraph
import org.springframework.data.jpa.repository.support.CrudMethodMetadata
import org.springframework.data.jpa.repository.support.JpaEntityInformation
import org.springframework.data.jpa.repository.support.MutableQueryHints
import org.springframework.data.jpa.support.PageableUtils
import org.springframework.data.support.PageableExecutionUtils
import org.springframework.data.util.ProxyUtils
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.util.function.Tuple2
import java.io.Serial
import java.util.function.LongSupplier

/**
 * @author Bao.Ngo
 */
@Suppress("UNCHECKED_CAST")
class SimpleReactiveJpaRepository<T : Any, ID : Any>(
    private val entityInformation: JpaEntityInformation<T, *>,
    private val sessionFactory: Stage.SessionFactory,
    private val entityOperations: StageReactiveJpaEntityOperations
) : ReactiveJpaRepositoryImplementation<T, ID> {

    private fun sessionAndMetadata(): Mono<Tuple2<Stage.Session, CrudMethodMetadata>> =
        currentSession().zipWhen { CrudMethodMetadataContextHolder.currentCrudMethodMetadata() }

    override fun findAll(): Flux<T> {
        return sessionAndMetadata()
            .flatMap { t ->
                Mono.defer {
                    Mono.fromCompletionStage(getQuery(t.t1, null, Sort.unsorted(), t.t2).resultList)
                }
            }
            .flatMapMany { Flux.fromIterable(it) }
    }

    override fun findById(id: ID): Mono<T> {
        return sessionAndMetadata()
            .flatMap { t ->
                val session = t.t1
                val lockModeType = t.t2.lockModeType
                // TODO: entity graph??
                Mono.defer {
                    Mono.fromCompletionStage(
                        if (lockModeType == null) {
                            session.find(this.domainClass, id)
                        } else {
                            session.find(this.domainClass, id, lockModeType)
                        }
                    )
                }
            }
    }

    override fun getReferenceById(id: ID): Mono<T> {
        return currentSession().map { session -> session.getReference(this.domainClass, id) }
    }

    // Comme Spring Data : `persist` pour une entité nouvelle, `merge` pour une entité existante.
    override fun save(entity: T): Mono<T> =
        if (entityInformation.isNew(entity)) entityOperations.persist(entity) else entityOperations.merge(entity)

    override fun saveAll(entities: Iterable<T>): Flux<T> {
        val list = entities.toList()
        return if (list.all { entityInformation.isNew(it) }) {
            entityOperations.persist(list)
        } else {
            Flux.fromIterable(list).concatMap { save(it) }
        }
    }

    override fun existsById(id: ID): Mono<Boolean> {
        if (entityInformation.idAttribute == null) {
            return findById(id).map { true }.defaultIfEmpty(false)
        }

        // TODO: composite ids always fall back to findById(id), which does the proper mapping for the parameter
        if (entityInformation.hasCompositeId()) {
            return findById(id).map { true }.defaultIfEmpty(false)
        }

        val idAttributeNames: Iterable<String> = entityInformation.idAttributeNames
        val entityName = entityInformation.entityName

        return Mono.zip(
            currentSession(),
            Mono.fromSupplier { QueryUtils.getExistsQueryString(entityName, "*", idAttributeNames) }
        ).flatMap { tuple ->
            val query = tuple.t1.createQuery(tuple.t2, Long::class.javaObjectType)
            Mono.defer {
                query.setParameter(idAttributeNames.iterator().next(), id)
                Mono.fromCompletionStage(query.singleResult)
                    .defaultIfEmpty(0L)
                    .map { it == 1L }
            }
        }
    }

    override fun findAllById(ids: Iterable<ID>): Flux<T> {
        if (!ids.iterator().hasNext()) {
            return Flux.empty()
        }

        // IllegalStateException: Illegal pop() with non-matching JdbcValuesSourceProcessingState
        if (entityInformation.hasCompositeId()) {
            return Flux.concat(ids.map { findById(it) })
        }

        return sessionAndMetadata()
            .flatMap { t ->
                Mono.defer {
                    val idCollection: Collection<*> = ids.toList()
                    val specification = ByIdsSpecification(entityInformation as JpaEntityInformation<T, *>)
                    val query = getQuery(t.t1, specification, Sort.unsorted(), t.t2)
                    Mono.fromCompletionStage(
                        query.setParameter(specification.parameter!!, idCollection).resultList
                    )
                }
            }
            .flatMapMany { Flux.fromIterable(it) }
    }

    override fun count(): Mono<Long> {
        return currentSession()
            .flatMap { session ->
                Mono.defer {
                    val query = session.createQuery(this.countQueryString, Long::class.javaObjectType)
                    Mono.fromCompletionStage(query.singleResult)
                }
            }
    }

    override fun deleteById(id: ID): Mono<Void> {
        return findById(id).flatMap { entity -> this.delete(entity) }
    }

    override fun delete(entity: T): Mono<Void> {
        if (entityInformation.isNew(entity)) {
            return Mono.empty()
        }

        return currentSession()
            .flatMap { session ->
                Mono.defer {
                    val type = ProxyUtils.getUserClass(entity) as Class<Any>
                    Mono.fromCompletionStage(session.find(type, entityInformation.getId(entity)!!))
                        .flatMap { e ->
                            if (session.contains(e)) {
                                deferRemoving(session, e).then(deferFlushing(session))
                            } else {
                                Mono.defer {
                                    Mono.fromCompletionStage(session.merge(e))
                                        .flatMap { r -> deferRemoving(session, r).then(deferFlushing(session)) }
                                }
                            }
                        }
                }
            }
    }

    override fun deleteAllById(ids: Iterable<ID>): Mono<Void> {
        if (!ids.iterator().hasNext()) {
            return Mono.empty()
        }

        return Flux.concat(ids.map { deleteById(it) }).then()
    }

    override fun deleteAll(entities: Iterable<T>): Mono<Void> {
        if (!entities.iterator().hasNext()) {
            return Mono.empty()
        }

        return Flux.concat(entities.map { delete(it) }).then()
    }

    override fun deleteAll(): Mono<Void> {
        return findAll().concatMap { entity -> this.delete(entity) }.then()
    }

    override fun findAll(sort: Sort): Flux<T> {
        return sessionAndMetadata()
            .flatMap { t ->
                Mono.defer {
                    Mono.fromCompletionStage(getQuery(t.t1, null, sort, t.t2).resultList)
                }
            }
            .flatMapMany { Flux.fromIterable(it) }
    }

    override fun findAll(pageable: Pageable): Mono<Page<T>> {
        if (pageable.isUnpaged) {
            return findAll().collectList().map<Page<T>> { content -> PageImpl(content) }
        }

        return findAll(currentSession(), null, pageable)
    }

    override fun findOne(spec: Specification<T>): Mono<T> {
        return sessionAndMetadata()
            .flatMap { t ->
                Mono.defer {
                    Mono.fromCompletionStage(
                        getQuery(t.t1, spec, Sort.unsorted(), t.t2)
                            .setMaxResults(2)
                            .singleResult
                    ).onErrorResume(NoResultException::class.java) { Mono.empty() }
                }
            }
    }

    override fun findAll(spec: Specification<T>): Flux<T> {
        return findAll(currentSession(), spec, Pageable.unpaged())
            .flatMapMany { page -> Flux.fromIterable(page.content) }
    }

    override fun findAll(spec: Specification<T>, sort: Sort): Flux<T> {
        return sessionAndMetadata()
            .flatMap { t ->
                Mono.defer {
                    Mono.fromCompletionStage(getQuery(t.t1, spec, sort, t.t2).resultList)
                }
            }
            .flatMapMany { Flux.fromIterable(it) }
    }

    override fun findAllToList(spec: Specification<T>): Mono<MutableList<T>> {
        return findAll(currentSession(), spec, Pageable.unpaged()).map { page -> page.content.toMutableList() }
    }

    override fun findAll(spec: Specification<T>, pageable: Pageable): Mono<Page<T>> {
        return findAll(currentSession(), spec, pageable)
    }

    override fun count(spec: Specification<T>): Mono<Long> {
        return currentSession()
            .flatMap { s -> executeCountQuery(getCountQuery(s, spec, this.domainClass)) }
    }

    override fun exists(spec: Specification<T>): Mono<Boolean> {
        return sessionAndMetadata()
            .flatMap { t ->
                val session = t.t1
                val builder = sessionFactory.criteriaBuilder
                val cq: CriteriaQuery<Int> = builder
                    .createQuery(Int::class.javaObjectType)
                    .select(builder.literal(1))

                applySpecificationToCriteria(spec, this.domainClass, cq)
                Mono.defer {
                    Mono.fromCompletionStage(
                        applyRepositoryMethodMetadata(session.createQuery(cq), session, t.t2)
                            .setMaxResults(1)
                            .resultList
                    ).map { it.size == 1 }
                }
            }
    }

    override fun delete(spec: Specification<T>): Mono<Long> {
        return currentSession()
            .flatMap { s ->
                val builder: CriteriaBuilder = sessionFactory.criteriaBuilder
                val delete = builder.createCriteriaDelete(this.domainClass)

                // Specification#toPredicate requires a CriteriaQuery: provide a throwaway one for delete statements
                val predicate = spec.toPredicate(delete.from(this.domainClass), builder.createQuery(this.domainClass), builder)

                if (predicate != null) {
                    delete.where(predicate)
                }
                Mono.defer { Mono.fromCompletionStage(s.createQuery(delete).executeUpdate()) }
                    .map { it.toLong() }
            }
    }

    protected val domainClass: Class<T>
        get() = entityInformation.javaType

    protected fun findAll(
        session: Mono<Stage.Session>,
        spec: Specification<T>?,
        pageable: Pageable
    ): Mono<Page<T>> {
        return session
            .zipWhen { CrudMethodMetadataContextHolder.currentCrudMethodMetadata() }
            .flatMap { t ->
                Mono.defer {
                    val query = getQuery(t.t1, spec, pageable, t.t2)
                    if (pageable.isUnpaged) {
                        Mono.fromCompletionStage(query.resultList).map<Page<T>> { content -> PageImpl(content) }
                    } else {
                        readPage(query, this.domainClass, pageable, spec, t.t1)
                    }
                }
            }
    }

    private fun readPage(
        query: Stage.SelectionQuery<T>,
        javaType: Class<T>,
        pageable: Pageable,
        spec: Specification<T>?,
        session: Stage.Session
    ): Mono<Page<T>> {
        if (pageable.isPaged) {
            query.setFirstResult(PageableUtils.getOffsetAsInteger(pageable))
            query.setMaxResults(pageable.pageSize)
        }

        return Mono.defer { Mono.fromCompletionStage(query.resultList) }
            .zipWhen { executeCountQuery(getCountQuery(session, spec, javaType)) }
            .map<Page<T>> { t -> PageableExecutionUtils.getPage(t.t1, pageable, LongSupplier { t.t2 }) }
    }

    protected fun getQuery(
        session: Stage.Session,
        spec: Specification<T>?,
        pageable: Pageable,
        metadata: CrudMethodMetadata
    ): Stage.SelectionQuery<T> {
        val sort = if (pageable.isPaged) pageable.sort else Sort.unsorted()
        return getQuery(session, spec, this.domainClass, sort, metadata)
    }

    private val countQueryString: String
        get() {
            val countQuery = String.format(QueryUtils.COUNT_QUERY_STRING, "*", "%s")
            return QueryUtils.getQueryString(countQuery, entityInformation.entityName)
        }

    protected fun <S : T> getCountQuery(
        session: Stage.Session,
        spec: Specification<S>?,
        domainClass: Class<S>
    ): Stage.SelectionQuery<Long> {
        val builder: CriteriaBuilder = sessionFactory.criteriaBuilder
        val query = builder.createQuery(Long::class.javaObjectType)

        val root = applySpecificationToCriteria(spec, domainClass, query)

        if (query.isDistinct) {
            query.select(builder.countDistinct(root))
        } else {
            query.select(builder.count(root))
        }

        // Remove all Orders the Specifications might have applied
        query.orderBy(emptyList())

        return applyRepositoryMethodMetadataForCount(session.createQuery(query))
    }

    protected fun getQuery(
        session: Stage.Session,
        spec: Specification<T>?,
        sort: Sort,
        metadata: CrudMethodMetadata
    ): Stage.SelectionQuery<T> {
        return getQuery(session, spec, this.domainClass, sort, metadata)
    }

    protected fun <S : T> getQuery(
        session: Stage.Session,
        spec: Specification<S>?,
        domainClass: Class<S>,
        sort: Sort,
        metadata: CrudMethodMetadata
    ): Stage.SelectionQuery<S> {
        val builder: CriteriaBuilder = sessionFactory.criteriaBuilder
        val query = builder.createQuery(domainClass)

        val root = applySpecificationToCriteria(spec, domainClass, query)
        query.select(root)

        if (sort.isSorted) {
            query.orderBy(QueryUtils.toOrders(sort, root, builder))
        }

        return applyRepositoryMethodMetadata(session.createQuery(query), session, metadata)
    }

    private fun <S> applyRepositoryMethodMetadataForCount(query: Stage.SelectionQuery<S>): Stage.SelectionQuery<S> {
        // TODO: query hints for count
        return query
    }

    private fun <S> applyRepositoryMethodMetadata(
        query: Stage.SelectionQuery<S>,
        session: Stage.Session,
        metadata: CrudMethodMetadata
    ): Stage.SelectionQuery<S> {
        val lockModeType = metadata.lockModeType
        if (lockModeType != null) {
            query.setLockMode(lockModeType)
        }

        val entityGraph = metadata.entityGraph
        val queryHintsForEntityGraphs =
            if (entityGraph != null) {
                Jpa21Utils.getFetchGraphHint(session, getEntityGraph(entityGraph, metadata), this.domainClass)
            } else {
                MutableQueryHints()
            }
        queryHintsForEntityGraphs.forEach { _, v -> query.setPlan(v as jakarta.persistence.EntityGraph<S>) }

        return query
    }

    private fun getEntityGraph(entityGraph: EntityGraph, metadata: CrudMethodMetadata): JpaEntityGraph {
        val fallbackName = entityInformation.entityName + "." + metadata.method.name

        return JpaEntityGraph(entityGraph, fallbackName)
    }

    private fun <S, U : T> applySpecificationToCriteria(
        spec: Specification<U>?,
        domainClass: Class<U>,
        query: CriteriaQuery<S>
    ): Root<U> {
        val root = query.from(domainClass)

        if (spec == null) {
            return root
        }

        val builder: CriteriaBuilder = sessionFactory.criteriaBuilder
        val predicate = spec.toPredicate(root, query, builder)

        if (predicate != null) {
            query.where(predicate)
        }

        return root
    }

    class ByIdsSpecification<T : Any>(private val entityInformation: JpaEntityInformation<T, *>) : Specification<T> {
        var parameter: ParameterExpression<Collection<*>>? = null

        override fun toPredicate(root: Root<T>, query: CriteriaQuery<*>, cb: CriteriaBuilder): Predicate? {
            val path: Path<*> = root.get<Any>(entityInformation.idAttribute!!.name)
            parameter = cb.parameter(Collection::class.java) as ParameterExpression<Collection<*>>
            return path.`in`(parameter)
        }

        companion object {
            @Serial
            private const val serialVersionUID = 1L
        }
    }

    companion object {
        private fun deferRemoving(session: Stage.Session, e: Any): Mono<Void> {
            return Mono.defer { Mono.fromCompletionStage(session.remove(e)) }
        }

        private fun deferFlushing(session: Stage.Session): Mono<Void> {
            return Mono.defer { Mono.fromCompletionStage(session.flush()) }
        }

        private fun executeCountQuery(query: Stage.SelectionQuery<Long>): Mono<Long> {
            return Mono.defer { Mono.fromCompletionStage(query.resultList) }
                .map { totals -> totals.sumOf { it } }
        }
    }
}
