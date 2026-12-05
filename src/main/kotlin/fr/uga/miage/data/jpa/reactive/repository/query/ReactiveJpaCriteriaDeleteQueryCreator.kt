package fr.uga.miage.data.jpa.reactive.repository.query

import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.CriteriaDelete
import jakarta.persistence.criteria.Predicate
import jakarta.persistence.criteria.Root
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.repository.query.EscapeCharacter
import org.springframework.data.repository.query.ReturnedType
import org.springframework.data.repository.query.parser.Part
import org.springframework.data.repository.query.parser.PartTree

/**
 * @author nicomr70
 */
class ReactiveJpaCriteriaDeleteQueryCreator(
    tree: PartTree,
    type: ReturnedType,
    private val builder: CriteriaBuilder,
    private val provider: ParameterMetadataProvider
) : AbstractQueryCreator<CriteriaDelete<*>, Predicate>(tree) {
    private val query: CriteriaDelete<*>
    private val root: Root<*>
    private val returnedType: ReturnedType = type
    private val escape: EscapeCharacter = provider.escape

    init {
        @Suppress("UNCHECKED_CAST")
        val domainType = type.domainType as Class<Any>
        val criteriaDelete = builder.createCriteriaDelete(domainType)

        this.query = criteriaDelete
        this.root = criteriaDelete.from(domainType)
    }

    override val parameterExpressions: List<ParameterMetadataProvider.ParameterMetadata<*>>
        get() = provider.expressions

    override fun create(part: Part, iterator: Iterator<Any?>): Predicate = toPredicate(part, root)

    override fun and(part: Part, base: Predicate, iterator: Iterator<Any?>): Predicate =
        builder.and(base, toPredicate(part, root))

    override fun or(base: Predicate, criteria: Predicate): Predicate = builder.or(base, criteria)

    override fun complete(criteria: Predicate?, sort: Sort): CriteriaDelete<*> {
        return if (criteria == null) query else query.where(criteria)
    }

    @Suppress("UNUSED_PARAMETER")
    fun getRequiredSelection(sort: Sort?, returnedType: ReturnedType): Collection<String> {
        return returnedType.inputProperties
    }

    private fun toPredicate(part: Part, root: Root<*>): Predicate =
        PredicateBuilder(provider, builder, part, root, escape).build()
}
