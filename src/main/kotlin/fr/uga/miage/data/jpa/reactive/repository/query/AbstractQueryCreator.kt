package fr.uga.miage.data.jpa.reactive.repository.query

import org.springframework.data.domain.Sort
import org.springframework.data.repository.query.ParameterAccessor
import org.springframework.data.repository.query.parser.Part
import org.springframework.data.repository.query.parser.PartTree
import java.util.Collections
import java.util.Optional

/**
 * @author nicomr70
 */
abstract class AbstractQueryCreator<T : Any, S : Any> private constructor(
    protected val tree: PartTree,
    protected val parameters: Optional<ParameterAccessor>
) {
    constructor(tree: PartTree) : this(tree, Optional.empty())

    constructor(tree: PartTree, parameters: ParameterAccessor) : this(tree, Optional.of(parameters))

    abstract val parameterExpressions: List<ParameterMetadataProvider.ParameterMetadata<*>>

    @JvmOverloads
    fun createQuery(
        dynamicSort: Sort = parameters.map { it.sort }.orElse(Sort.unsorted())
    ): T {
        return complete(createCriteria(tree), tree.sort.and(dynamicSort))
    }

    private fun createCriteria(tree: PartTree): S? {
        var base: S? = null
        val iterator: Iterator<Any?> = parameters.map<Iterator<Any?>> { it.iterator() }
            .orElse(Collections.emptyIterator())

        for (node in tree) {
            val parts = node.iterator()

            check(parts.hasNext()) { String.format("No part found in PartTree %s", tree) }

            var criteria = create(parts.next(), iterator)
            while (parts.hasNext()) {
                criteria = and(parts.next(), criteria, iterator)
            }

            base = if (base == null) criteria else or(base, criteria)
        }

        return base
    }

    protected abstract fun create(part: Part, iterator: Iterator<Any?>): S

    protected abstract fun and(part: Part, base: S, iterator: Iterator<Any?>): S

    protected abstract fun or(base: S, criteria: S): S

    protected abstract fun complete(criteria: S?, sort: Sort): T
}
