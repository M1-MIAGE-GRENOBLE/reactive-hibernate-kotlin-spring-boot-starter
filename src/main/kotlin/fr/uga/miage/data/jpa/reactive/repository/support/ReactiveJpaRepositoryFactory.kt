package fr.uga.miage.data.jpa.reactive.repository.support

import fr.uga.miage.data.jpa.reactive.core.StageReactiveJpaEntityOperations
import fr.uga.miage.data.jpa.reactive.repository.query.ReactiveJpaQueryLookupStrategy
import fr.uga.miage.data.jpa.reactive.repository.query.ReactiveJpaQueryMethodFactory
import fr.uga.miage.data.jpa.reactive.repository.query.ReactiveQueryRewriterProvider
import jakarta.persistence.EntityManagerFactory
import org.hibernate.reactive.stage.Stage
import org.springframework.beans.factory.BeanClassLoaderAware
import org.springframework.data.domain.Persistable
import org.springframework.data.jpa.repository.query.EscapeCharacter
import org.springframework.data.jpa.repository.support.JpaMetamodelEntityInformation
import org.springframework.data.jpa.repository.support.JpaPersistableEntityInformation
import org.springframework.data.repository.core.EntityInformation
import org.springframework.data.repository.core.RepositoryInformation
import org.springframework.data.repository.core.RepositoryMetadata
import org.springframework.data.repository.core.support.ReactiveRepositoryFactorySupport
import org.springframework.data.repository.query.QueryLookupStrategy
import org.springframework.data.repository.query.ValueExpressionDelegate
import java.util.Optional

/**
 * @author Bao.Ngo
 */
class ReactiveJpaRepositoryFactory(
    protected val entityOperations: StageReactiveJpaEntityOperations,
    protected val sessionFactory: Stage.SessionFactory,
    protected val entityManagerFactory: EntityManagerFactory
) : ReactiveRepositoryFactorySupport(), BeanClassLoaderAware {
    protected var classLoader: ClassLoader? = null
    var escapeCharacter: EscapeCharacter = EscapeCharacter.DEFAULT

    lateinit var queryMethodFactory: ReactiveJpaQueryMethodFactory
    lateinit var queryRewriterProvider: ReactiveQueryRewriterProvider

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any, ID : Any> getEntityInformation(domainClass: Class<T>): EntityInformation<T, ID> {
        val metamodel = sessionFactory.metamodel
        val persistenceUnitUtil = entityManagerFactory.persistenceUnitUtil
        return if (Persistable::class.java.isAssignableFrom(domainClass)) {
            JpaPersistableEntityInformation(
                domainClass as Class<Persistable<Any>>, metamodel, persistenceUnitUtil
            ) as EntityInformation<T, ID>
        } else {
            JpaMetamodelEntityInformation<T, ID>(domainClass, metamodel, persistenceUnitUtil)
        }
    }

    @Suppress("UNCHECKED_CAST")
    override fun getTargetRepository(repositoryInformation: RepositoryInformation): Any {
        val entityInformation: EntityInformation<Any, Any> =
            getEntityInformation(repositoryInformation.domainType as Class<Any>)
        val repository = getTargetRepositoryViaReflection<ReactiveJpaRepositoryImplementation<*, *>>(
            repositoryInformation, entityInformation, sessionFactory, entityOperations
        )
        repository.setEscapeCharacter(escapeCharacter)

        return repository
    }

    override fun getRepositoryBaseClass(metadata: RepositoryMetadata): Class<*> {
        return SimpleReactiveJpaRepository::class.java
    }

    override fun getQueryLookupStrategy(
        key: QueryLookupStrategy.Key?,
        valueExpressionDelegate: ValueExpressionDelegate
    ): Optional<QueryLookupStrategy> {
        return Optional.of(
            ReactiveJpaQueryLookupStrategy.create(
                entityManagerFactory,
                sessionFactory,
                queryMethodFactory,
                key,
                valueExpressionDelegate,
                queryRewriterProvider,
                escapeCharacter
            )
        )
    }

    override fun setBeanClassLoader(classLoader: ClassLoader) {
        super.setBeanClassLoader(classLoader)
        this.classLoader = classLoader
    }

    public override fun getRepositoryMetadata(repositoryInterface: Class<*>): RepositoryMetadata {
        return super.getRepositoryMetadata(repositoryInterface)
    }
}
