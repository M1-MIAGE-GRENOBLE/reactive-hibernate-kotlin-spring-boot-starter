package fr.uga.miage.data.jpa.reactive.repository.query

import org.hibernate.reactive.query.ReactiveQuery
import org.hibernate.reactive.stage.Stage
import org.hibernate.reactive.stage.impl.StageQueryImpl
import org.springframework.util.ReflectionUtils

/**
 * @author nicomr70
 */
class DefaultReactiveJpaQueryExtractor : ReactiveJpaQueryExtractor {
    override fun extractQueryString(query: Stage.AbstractQuery): String? {
        if (query is StageQueryImpl<*>) {
            try {
                val delegate = ReflectionUtils.findField(StageQueryImpl::class.java, "delegate")
                checkNotNull(delegate) { "Field delegate not found on " + StageQueryImpl::class.java }
                ReflectionUtils.makeAccessible(delegate)
                val q = delegate.get(query) as ReactiveQuery<*>
                return q.queryString
            } catch (e: IllegalAccessException) {
                throw RuntimeException(e)
            }
        }

        throw IllegalArgumentException("Don't know how to extract the query string from $query")
    }

    override fun canExtractQuery(): Boolean = true
}
