package fr.uga.miage.data.jpa.reactive.repository.query

import org.hibernate.reactive.stage.Stage
import org.springframework.data.jpa.repository.QueryRewriter
import org.springframework.data.repository.query.ValueExpressionDelegate

class SimpleReactiveJpaQuery(
    method: ReactiveJpaQueryMethod,
    sessionFactory: Stage.SessionFactory,
    queryString: String,
    countQueryString: String?,
    queryRewriter: QueryRewriter,
    valueExpressionDelegate: ValueExpressionDelegate
) : AbstractStringBasedReactiveJpaQuery(
    method,
    sessionFactory,
    queryString,
    countQueryString,
    queryRewriter,
    valueExpressionDelegate
) {
    constructor(
        method: ReactiveJpaQueryMethod,
        sessionFactory: Stage.SessionFactory,
        countQueryString: String?,
        queryRewriter: QueryRewriter,
        valueExpressionDelegate: ValueExpressionDelegate
    ) : this(
        method,
        sessionFactory,
        method.requiredAnnotatedQuery,
        countQueryString,
        queryRewriter,
        valueExpressionDelegate
    )
}
