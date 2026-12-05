package fr.uga.miage.data.jpa.reactive.repository.query

import org.springframework.data.domain.Sort

class DefaultQueryEnhancer(override val query: DeclaredQuery) : QueryEnhancer {
    override fun applySorting(sort: Sort, alias: String?): String {
        return QueryUtils.applySorting(this.query.queryString, sort, alias)
    }

    override fun detectAlias(): String? {
        return QueryUtils.detectAlias(this.query.queryString)
    }

    override fun createCountQueryFor(countProjection: String?): String {
        return QueryUtils.createCountQueryFor(
            this.query.queryString, countProjection, this.query.isNativeQuery
        )
    }

    override val projection: String
        get() = QueryUtils.getProjection(this.query.queryString)

    override val joinAliases: Set<String>
        get() = QueryUtils.getOuterJoinAliases(this.query.queryString)
}
