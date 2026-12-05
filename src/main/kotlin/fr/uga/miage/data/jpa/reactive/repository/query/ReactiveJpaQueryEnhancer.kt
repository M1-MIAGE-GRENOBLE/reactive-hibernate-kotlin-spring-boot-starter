package fr.uga.miage.data.jpa.reactive.repository.query

import org.springframework.data.domain.Sort
import org.springframework.data.projection.SpelAwareProxyProjectionFactory
import org.springframework.data.repository.query.ReturnedType
import org.springframework.data.jpa.repository.query.DeclaredQuery as SpringDeclaredQuery
import org.springframework.data.jpa.repository.query.QueryEnhancer as SpringQueryEnhancer

/**
 * Adapte le [QueryEnhancer] de spring-data-jpa (parseur HQL/JPQL ANTLR) à l'interface de la lib.
 *
 * Depuis Spring Data JPA 4, les anciens `HqlQueryParser` / `JpqlQueryParser` n'existent plus :
 * on passe par l'API publique [SpringQueryEnhancer.create].
 *
 * @author nicomr70
 */
class ReactiveJpaQueryEnhancer private constructor(
    override val query: DeclaredQuery,
    private val delegate: SpringQueryEnhancer
) : QueryEnhancer {

    override fun applySorting(sort: Sort): String = delegate.rewrite(RewriteInformation(sort))

    override fun applySorting(sort: Sort, alias: String?): String = applySorting(sort)

    override fun detectAlias(): String? = delegate.detectAlias()

    override fun createCountQueryFor(countProjection: String?): String = delegate.createCountQueryFor(countProjection)

    override fun hasConstructorExpression(): Boolean = delegate.hasConstructorExpression()

    override val projection: String
        get() = delegate.projection

    override val joinAliases: Set<String>
        get() = emptySet()

    /** Pas de projection DTO ici : le type retourné est le type du domaine, la requête n'est donc pas réécrite pour ça. */
    private class RewriteInformation(private val sort: Sort) : SpringQueryEnhancer.QueryRewriteInformation {
        override fun getSort(): Sort = sort

        override fun getReturnedType(): ReturnedType =
            ReturnedType.of(Any::class.java, Any::class.java, SpelAwareProxyProjectionFactory())
    }

    companion object {
        // Le sélecteur de spring-data-jpa choisit lui-même HQL (Hibernate présent) ou JPQL.
        fun forJpql(query: DeclaredQuery): ReactiveJpaQueryEnhancer = create(query)

        fun forHql(query: DeclaredQuery): ReactiveJpaQueryEnhancer = create(query)

        private fun create(query: DeclaredQuery) =
            ReactiveJpaQueryEnhancer(
                query,
                SpringQueryEnhancer.create(SpringDeclaredQuery.jpqlQuery(query.queryString))
            )
    }
}
