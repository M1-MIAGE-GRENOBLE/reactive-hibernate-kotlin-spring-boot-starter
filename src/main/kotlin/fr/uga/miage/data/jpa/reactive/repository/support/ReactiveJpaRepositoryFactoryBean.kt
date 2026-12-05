package fr.uga.miage.data.jpa.reactive.repository.support

import fr.uga.miage.data.jpa.reactive.core.StageReactiveJpaEntityOperations
import fr.uga.miage.data.jpa.reactive.repository.query.DefaultReactiveJpaQueryExtractor
import fr.uga.miage.data.jpa.reactive.repository.query.ReactiveJpaQueryMethodFactory
import fr.uga.miage.data.jpa.reactive.repository.query.ReactiveQueryRewriterProvider
import jakarta.persistence.EntityManagerFactory
import org.springframework.beans.BeansException
import org.springframework.beans.factory.BeanClassLoaderAware
import org.springframework.context.ApplicationContext
import org.springframework.context.ApplicationContextAware
import org.springframework.data.jpa.repository.query.EscapeCharacter
import org.springframework.data.repository.Repository
import org.springframework.data.repository.core.support.RepositoryFactoryBeanSupport
import org.springframework.data.repository.core.support.RepositoryFactorySupport

/**
 * @author Bao.Ngo
 */
class ReactiveJpaRepositoryFactoryBean<T : Repository<S, ID>, S : Any, ID : Any>(
    repositoryInterface: Class<out T>
) : RepositoryFactoryBeanSupport<T, S, ID>(repositoryInterface), ApplicationContextAware, BeanClassLoaderAware {

    private var applicationContext: ApplicationContext? = null

    lateinit var entityOperations: StageReactiveJpaEntityOperations

    /** Exposé en `Char` (getter + setter) pour que la propriété `escapeCharacter` soit un vrai JavaBean property. */
    var escapeCharacter: Char = EscapeCharacter.DEFAULT.escapeCharacter

    @Throws(BeansException::class)
    override fun setApplicationContext(applicationContext: ApplicationContext) {
        this.applicationContext = applicationContext
    }

    override fun createRepositoryFactory(): RepositoryFactorySupport {
        val factory = ReactiveJpaRepositoryFactory(
            entityOperations,
            entityOperations.sessionFactory(),
            applicationContext!!.getBean("reactiveEntityManagerFactory", EntityManagerFactory::class.java)
        )
        factory.escapeCharacter = EscapeCharacter.of(escapeCharacter)
        factory.queryMethodFactory = ReactiveJpaQueryMethodFactory(DefaultReactiveJpaQueryExtractor())
        factory.queryRewriterProvider = ReactiveQueryRewriterProvider.simple()

        factory.addRepositoryProxyPostProcessor(CrudMethodMetadataPostProcessor())
        factory.addRepositoryProxyPostProcessor(SessionAwarePostProcessor(entityOperations.sessionFactory()))
        factory.addRepositoryProxyPostProcessor(
            PersistenceExceptionHandlerPostProcessor(entityOperations.sessionFactory())
        )

        return factory
    }
}
