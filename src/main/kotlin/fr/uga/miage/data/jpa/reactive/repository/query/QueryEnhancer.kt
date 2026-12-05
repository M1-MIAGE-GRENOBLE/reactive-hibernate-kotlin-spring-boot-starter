package fr.uga.miage.data.jpa.reactive.repository.query

import org.springframework.data.domain.Sort

/**
 * @author nicomr70
 */
interface QueryEnhancer {
    fun applySorting(sort: Sort): String {
        return applySorting(sort, detectAlias())
    }

    fun applySorting(sort: Sort, alias: String?): String

    fun detectAlias(): String?

    fun createCountQueryFor(): String {
        return createCountQueryFor(null)
    }

    fun createCountQueryFor(countProjection: String?): String

    fun hasConstructorExpression(): Boolean {
        return QueryUtils.hasConstructorExpression(this.query.queryString)
    }

    val projection: String

    val joinAliases: Set<String>

    val query: DeclaredQuery
}
