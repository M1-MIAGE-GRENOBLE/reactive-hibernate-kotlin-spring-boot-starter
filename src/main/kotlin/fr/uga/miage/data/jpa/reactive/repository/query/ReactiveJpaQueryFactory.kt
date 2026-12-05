package fr.uga.miage.data.jpa.reactive.repository.query

import org.hibernate.reactive.stage.Stage
import org.springframework.data.jpa.repository.QueryRewriter
import org.springframework.data.repository.query.ValueExpressionDelegate
import jakarta.persistence.EntityManager
import org.springframework.data.repository.query.QueryCreationException
import org.springframework.data.jpa.repository.query.JpaQueryMethod
import org.springframework.lang.Nullable

enum class ReactiveJpaQueryFactory {
    INSTANCE;

    fun fromMethodWithQueryString(
        method: ReactiveJpaQueryMethod,
        sessionFactory: Stage.SessionFactory,
        queryString: String,
        @Nullable countQueryString: String?,
        queryRewriter: QueryRewriter,
        valueExpressionDelegate: ValueExpressionDelegate
    ): AbstractReactiveJpaQuery {
        if (method.isScrollQuery()) {
            throw QueryCreationException.create(
                method, "Scroll queries are not supported using String-based queries"
            )
        }

        return if (method.isNativeQuery())
            NativeReactiveJpaQuery(
                method,
                sessionFactory,
                queryString,
                countQueryString,
                queryRewriter,
                valueExpressionDelegate
            )
        else
            SimpleReactiveJpaQuery(
                method,
                sessionFactory,
                queryString,
                countQueryString,
                queryRewriter,
                valueExpressionDelegate
            )
    } // TODO
    /* public StoredProcedureJpaQuery fromProcedureAnnotation(JpaQueryMethod method, EntityManager em) {

    if (method.isScrollQuery()) {
      throw QueryCreationException.create(method, "Scroll queries are not supported using stored procedures");
    }

    return new StoredProcedureJpaQuery(method, em);
  }*/
}
