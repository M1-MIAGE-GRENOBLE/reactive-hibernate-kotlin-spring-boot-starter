package fr.uga.miage.jpa.reactive

import fr.uga.miage.data.jpa.reactive.core.StageReactiveJpaEntityOperations
import fr.uga.miage.data.jpa.reactive.core.StageReactiveJpaEntityTemplate
import org.hibernate.reactive.provider.ReactivePersistenceProvider
import org.hibernate.reactive.stage.Stage
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration
import org.springframework.boot.jpa.autoconfigure.JpaProperties
import org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean

/**
 * Auto-configuration du JPA réactif, traitée **après** celle de Boot : la JPA bloquante (si elle est présente)
 * est configurée d'abord par Boot, puis la couche réactive s'y ajoute sans avoir à la reconfigurer.
 * Sans cet ordre, nos `EntityManagerFactory` / `TransactionManager` réactifs désactiveraient ceux de Boot
 * (`@ConditionalOnMissingBean`).
 */
@AutoConfiguration(after = [HibernateJpaAutoConfiguration::class, TransactionAutoConfiguration::class])
@ConditionalOnClass(LocalContainerEntityManagerFactoryBean::class, ReactivePersistenceProvider::class)
@EnableConfigurationProperties(JpaProperties::class)
@Import(ReactiveHibernateJpaConfiguration::class)
class ReactiveHibernateJpaAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    fun reactiveJpaEntityTemplate(sessionFactory: Stage.SessionFactory): StageReactiveJpaEntityOperations =
        StageReactiveJpaEntityTemplate(sessionFactory)
}
