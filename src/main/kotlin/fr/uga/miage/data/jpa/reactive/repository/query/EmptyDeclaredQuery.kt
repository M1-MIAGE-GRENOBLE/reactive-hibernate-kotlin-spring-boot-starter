package fr.uga.miage.data.jpa.reactive.repository.query

import org.springframework.util.Assert

class EmptyDeclaredQuery : DeclaredQuery {
    override fun hasNamedParameter(): Boolean = false

    override fun usesJdbcStyleParameters(): Boolean = false

    override val queryString: String
        get() = ""

    override val alias: String?
        get() = null

    override fun hasConstructorExpression(): Boolean = false

    override val isDefaultProjection: Boolean
        get() = false

    override val parameterBindings: List<ParameterBinding>
        get() = emptyList()

    override fun deriveCountQuery(countQuery: String?, countQueryProjection: String?): DeclaredQuery {
        Assert.hasText(countQuery, "CountQuery must not be empty")

        return DeclaredQuery.of(countQuery, false)
    }

    companion object {
        val EMPTY_QUERY: DeclaredQuery = EmptyDeclaredQuery()
    }
}
