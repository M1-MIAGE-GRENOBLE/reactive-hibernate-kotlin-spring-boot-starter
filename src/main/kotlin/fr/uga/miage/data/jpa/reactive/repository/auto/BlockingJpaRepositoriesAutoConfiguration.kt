package fr.uga.miage.data.jpa.reactive.repository.auto

import fr.uga.miage.data.jpa.reactive.repository.ReactiveCrudRepository
import org.springframework.boot.LazyInitializationExcludeFilter
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.data.AbstractRepositoryConfigurationSourceSupport
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.FilterType
import org.springframework.context.annotation.Import
import org.springframework.core.env.Environment
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.config.EnableJpaRepositories
import org.springframework.data.jpa.repository.config.JpaRepositoryConfigExtension
import org.springframework.data.jpa.repository.support.JpaRepositoryFactoryBean
import org.springframework.data.repository.config.BootstrapMode
import org.springframework.data.repository.config.RepositoryConfigurationExtension
import java.util.Locale
import javax.sql.DataSource

/**
 * Remplace `DataJpaRepositoriesAutoConfiguration` de Boot, qui scanne tout le package de l'application et
 * refuserait nos repositories réactifs (« Reactive Repositories are not supported by JPA »).
 *
 * Même scan et mêmes conditions que Boot, avec une seule différence : les repositories qui étendent
 * [ReactiveCrudRepository] sont exclus. Passe **avant** celle de Boot, qui se désactive alors
 * (`@ConditionalOnMissingBean(JpaRepositoryConfigExtension)`). L'application n'a rien à écrire.
 * Elle ne s'applique pas si l'application déclare déjà son propre `@EnableJpaRepositories`.
 */
@AutoConfiguration(
    after = [HibernateJpaAutoConfiguration::class],
    beforeName = ["org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration"]
)
@ConditionalOnBean(DataSource::class)
@ConditionalOnClass(JpaRepository::class)
@ConditionalOnMissingBean(JpaRepositoryFactoryBean::class, JpaRepositoryConfigExtension::class)
@ConditionalOnBooleanProperty(name = ["spring.data.jpa.repositories.enabled"], matchIfMissing = true)
@Import(BlockingJpaRepositoriesAutoConfiguration.Registrar::class)
class BlockingJpaRepositoriesAutoConfiguration {

    companion object {
        /** Comme Boot : le nettoyage du cache de métamodèle JPA ne doit pas être paresseux. */
        @JvmStatic
        @Bean
        fun eagerJpaMetamodelCacheCleanup(): LazyInitializationExcludeFilter =
            LazyInitializationExcludeFilter { name, _, _ ->
                name == "org.springframework.data.jpa.util.JpaMetamodelCacheCleanup"
            }
    }

    internal class Registrar : AbstractRepositoryConfigurationSourceSupport() {
        private var bootstrapMode: BootstrapMode? = null

        override fun getAnnotation(): Class<out Annotation> = EnableJpaRepositories::class.java

        override fun getConfiguration(): Class<*> = EnableJpaRepositoriesConfiguration::class.java

        override fun getRepositoryConfigurationExtension(): RepositoryConfigurationExtension =
            JpaRepositoryConfigExtension()

        override fun getBootstrapMode(): BootstrapMode = bootstrapMode ?: BootstrapMode.DEFAULT

        override fun setEnvironment(environment: Environment) {
            super.setEnvironment(environment)
            environment.getProperty("spring.data.jpa.repositories.bootstrap-mode")
                ?.takeIf { it.isNotBlank() }
                ?.let { bootstrapMode = BootstrapMode.valueOf(it.uppercase(Locale.ENGLISH)) }
        }

        @EnableJpaRepositories(
            excludeFilters = [ComponentScan.Filter(
                type = FilterType.ASSIGNABLE_TYPE,
                classes = [ReactiveCrudRepository::class]
            )]
        )
        private class EnableJpaRepositoriesConfiguration
    }
}
