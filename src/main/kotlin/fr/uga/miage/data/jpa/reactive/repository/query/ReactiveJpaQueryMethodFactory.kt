package fr.uga.miage.data.jpa.reactive.repository.query

import org.springframework.data.repository.core.RepositoryMetadata
import org.springframework.data.projection.ProjectionFactory
import org.springframework.data.jpa.repository.query.JpaQueryMethodFactory
import org.springframework.data.jpa.repository.query.JpaQueryMethod
import java.lang.UnsupportedOperationException
import java.lang.reflect.Method

/**
 * @author nicomr70
 */
class ReactiveJpaQueryMethodFactory(private val extractor: ReactiveJpaQueryExtractor) : JpaQueryMethodFactory {
    fun build0(
        method: Method, metadata: RepositoryMetadata, factory: ProjectionFactory
    ): ReactiveJpaQueryMethod {
        return ReactiveJpaQueryMethod(method, metadata, factory, extractor)
    }

    override fun build(
        method: Method, metadata: RepositoryMetadata, factory: ProjectionFactory
    ): JpaQueryMethod {
        throw UnsupportedOperationException()
    }
}
