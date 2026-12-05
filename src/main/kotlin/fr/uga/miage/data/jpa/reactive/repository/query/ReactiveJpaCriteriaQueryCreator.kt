package fr.uga.miage.data.jpa.reactive.repository.query

import fr.uga.miage.data.jpa.reactive.repository.query.QueryUtils.toExpressionRecursively
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.CriteriaQuery
import jakarta.persistence.criteria.Predicate
import jakarta.persistence.criteria.Root
import jakarta.persistence.criteria.Selection
import jakarta.persistence.metamodel.EntityType
import jakarta.persistence.metamodel.SingularAttribute
import org.springframework.data.core.PropertyPath
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.query.EscapeCharacter
import org.springframework.data.repository.query.ReturnedType
import org.springframework.data.repository.query.parser.Part
import org.springframework.data.repository.query.parser.PartTree

/**
 * @author nicomr70
 */
open class ReactiveJpaCriteriaQueryCreator(
    tree: PartTree,
    type: ReturnedType,
    protected val builder: CriteriaBuilder,
    protected val provider: ParameterMetadataProvider
) : AbstractQueryCreator<CriteriaQuery<*>, Predicate>(tree) {
    protected val query: CriteriaQuery<*>
    protected val root: Root<*>
    protected val returnedType: ReturnedType = type
    protected val escape: EscapeCharacter = provider.escape

    init {
        val criteriaQuery: CriteriaQuery<*> = createCriteriaQuery(builder, type)

        this.query = criteriaQuery.distinct(tree.isDistinct && !tree.isCountProjection)
        @Suppress("UNCHECKED_CAST")
        this.root = query.from(type.domainType as Class<Any>)
    }

    protected open fun createCriteriaQuery(builder: CriteriaBuilder, type: ReturnedType): CriteriaQuery<*> {
        val typeToRead: Class<*>? = if (tree.isDelete) type.domainType else type.typeToRead

        return if (typeToRead == null || tree.isExistsProjection) {
            builder.createTupleQuery()
        } else {
            builder.createQuery(typeToRead)
        }
    }

    override val parameterExpressions: List<ParameterMetadataProvider.ParameterMetadata<*>>
        get() = provider.expressions

    override fun create(part: Part, iterator: Iterator<Any?>): Predicate = toPredicate(part, root)

    override fun and(part: Part, base: Predicate, iterator: Iterator<Any?>): Predicate =
        builder.and(base, toPredicate(part, root))

    override fun or(base: Predicate, criteria: Predicate): Predicate = builder.or(base, criteria)

    override fun complete(criteria: Predicate?, sort: Sort): CriteriaQuery<*> =
        complete(criteria, sort, query, builder, root)

    @Suppress("UNCHECKED_CAST")
    protected open fun complete(
        predicate: Predicate?,
        sort: Sort,
        query: CriteriaQuery<*>,
        builder: CriteriaBuilder,
        root: Root<*>
    ): CriteriaQuery<*> {
        var result = query as CriteriaQuery<Any>
        val typedRoot = root as Root<Any>

        if (returnedType.needsCustomConstruction()) {
            val requiredSelection = getRequiredSelection(sort, returnedType)
            val selections = ArrayList<Selection<*>>()

            for (property in requiredSelection) {
                val path: PropertyPath = PropertyPath.from(property, returnedType.domainType)
                selections.add(toExpressionRecursively<Any>(root, path, true).alias(property))
            }

            val typeToRead = returnedType.returnedType
            result = if (typeToRead.isInterface) {
                result.multiselect(selections)
            } else {
                result.select(builder.construct(typeToRead as Class<Any>, *selections.toTypedArray()))
            }
        } else if (tree.isExistsProjection) {
            val model = typedRoot.model as EntityType<Any>
            result = if (model.hasSingleIdAttribute()) {
                val id = model.getId(model.idType.javaType) as SingularAttribute<Any, Any>
                result.multiselect(typedRoot.get(id).alias(id.name))
            } else {
                result.multiselect(
                    model.idClassAttributes.map {
                        typedRoot.get(it as SingularAttribute<Any, Any>).alias(it.name) as Selection<*>
                    }
                )
            }
        } else {
            result = result.select(typedRoot)
        }

        val select = result.orderBy(QueryUtils.toOrders(sort, root, builder))

        return if (predicate == null) select else select.where(predicate)
    }

    @Suppress("UNUSED_PARAMETER")
    fun getRequiredSelection(sort: Sort?, returnedType: ReturnedType): Collection<String> {
        return returnedType.inputProperties
    }

    private fun toPredicate(part: Part, root: Root<*>): Predicate =
        PredicateBuilder(provider, builder, part, root, escape).build()
}
