package fr.uga.miage.data.jpa.reactive.repository.auto

import fr.uga.miage.data.jpa.reactive.repository.ReactiveCrudRepository
import fr.uga.miage.data.jpa.reactive.repository.config.EnableReactiveJpaRepositories
import fr.uga.miage.data.jpa.reactive.repository.config.ReactiveJpaRepositoryConfigExtension
import fr.uga.miage.data.jpa.reactive.repository.support.ReactiveJpaRepositoryFactoryBean
import fr.uga.miage.jpa.reactive.ReactiveHibernateJpaAutoConfiguration
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.data.AbstractRepositoryConfigurationSourceSupport
import org.springframework.context.annotation.Import
import org.springframework.data.repository.config.RepositoryConfigurationExtension

/**
 * Détecte les repositories réactifs dans les packages de l'application, sans `@EnableReactiveJpaRepositories`.
 * Ne s'applique pas si l'application l'a déjà déclaré.
 */
@AutoConfiguration(after = [ReactiveHibernateJpaAutoConfiguration::class])
@ConditionalOnClass(ReactiveCrudRepository::class)
@ConditionalOnMissingBean(ReactiveJpaRepositoryFactoryBean::class, ReactiveJpaRepositoryConfigExtension::class)
@Import(ReactiveJpaRepositoriesAutoConfiguration.Registrar::class)
class ReactiveJpaRepositoriesAutoConfiguration {

    internal class Registrar : AbstractRepositoryConfigurationSourceSupport() {
        override fun getAnnotation(): Class<out Annotation> = EnableReactiveJpaRepositories::class.java

        override fun getConfiguration(): Class<*> = EnableReactiveRepositoriesConfiguration::class.java

        override fun getRepositoryConfigurationExtension(): RepositoryConfigurationExtension =
            ReactiveJpaRepositoryConfigExtension()

        @EnableReactiveJpaRepositories
        private class EnableReactiveRepositoriesConfiguration
    }
}
