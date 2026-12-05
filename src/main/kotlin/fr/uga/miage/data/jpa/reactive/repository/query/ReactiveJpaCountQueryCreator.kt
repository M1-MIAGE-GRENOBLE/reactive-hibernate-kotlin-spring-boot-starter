package fr.uga.miage.data.jpa.reactive.repository.query

import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.CriteriaQuery
import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.Predicate
import jakarta.persistence.criteria.Root
import org.springframework.data.domain.Sort
import org.springframework.data.repository.query.ReturnedType
import org.springframework.data.repository.query.parser.PartTree

/**
 * @author nicomr70
 */
class ReactiveJpaCountQueryCreator(
    tree: PartTree,
    type: ReturnedType,
    builder: CriteriaBuilder,
    provider: ParameterMetadataProvider
) : ReactiveJpaCriteriaQueryCreator(tree, type, builder, provider) {
    private val distinct: Boolean = tree.isDistinct

    override fun createCriteriaQuery(builder: CriteriaBuilder, type: ReturnedType): CriteriaQuery<*> {
        return builder.createQuery(Long::class.javaObjectType)
    }

    @Suppress("UNCHECKED_CAST")
    override fun complete(
        predicate: Predicate?,
        sort: Sort,
        query: CriteriaQuery<*>,
        builder: CriteriaBuilder,
        root: Root<*>
    ): CriteriaQuery<*> {
        val select = (query as CriteriaQuery<Long>).select(getCountQuery(builder, root))
        return if (predicate == null) select else select.where(predicate)
    }

    private fun getCountQuery(builder: CriteriaBuilder, root: Root<*>): Expression<Long> {
        return if (distinct) builder.countDistinct(root) else builder.count(root)
    }
}
