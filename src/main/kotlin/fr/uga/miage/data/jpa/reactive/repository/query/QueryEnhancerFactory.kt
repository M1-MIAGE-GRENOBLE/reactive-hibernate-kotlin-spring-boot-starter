package fr.uga.miage.data.jpa.reactive.repository.query

import org.apache.commons.logging.Log
import org.apache.commons.logging.LogFactory
import org.springframework.util.ClassUtils
import java.lang.Exception
import java.lang.RuntimeException

object QueryEnhancerFactory {
    private val LOG: Log = LogFactory.getLog(QueryEnhancerFactory::class.java)

    private val jSqlParserPresent = ClassUtils.isPresent(
        "net.sf.jsqlparser.parser.JSqlParser",
        org.springframework.data.jpa.repository.query.QueryEnhancerFactory::class.java
            .getClassLoader()
    )

    init {
        if (jSqlParserPresent) {
            LOG.info("JSqlParser is in classpath; If applicable, JSqlParser will be used")
        }
    }

    fun forQuery(query: DeclaredQuery): QueryEnhancer {
        // TODO
        if (query.isNativeQuery) {
            return DefaultQueryEnhancer(query)
        }

        try {
            return ReactiveJpaQueryEnhancer.forHql(query)
        } catch (e: Exception) {
            throw RuntimeException(e.message, e)
        }
    }
}
