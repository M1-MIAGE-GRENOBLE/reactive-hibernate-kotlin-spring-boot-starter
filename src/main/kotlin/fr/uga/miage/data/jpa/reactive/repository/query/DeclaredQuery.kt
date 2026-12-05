package fr.uga.miage.data.jpa.reactive.repository.query

interface DeclaredQuery {
    fun hasNamedParameter(): Boolean

    fun usesJdbcStyleParameters(): Boolean

    val queryString: String

    val alias: String?

    fun hasConstructorExpression(): Boolean

    val isDefaultProjection: Boolean

    val parameterBindings: List<ParameterBinding>

    fun deriveCountQuery(countQuery: String?, countQueryProjection: String?): DeclaredQuery

    fun usesPaging(): Boolean = false

    val isNativeQuery: Boolean
        get() = false

    companion object {
        fun of(query: String?, nativeQuery: Boolean): DeclaredQuery {
            return if (query.isNullOrEmpty()) EmptyDeclaredQuery.EMPTY_QUERY else StringQuery(query, nativeQuery)
        }
    }
}
