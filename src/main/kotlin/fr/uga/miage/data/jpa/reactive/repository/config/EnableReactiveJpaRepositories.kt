package fr.uga.miage.data.jpa.reactive.repository.config

import fr.uga.miage.data.jpa.reactive.repository.support.ReactiveJpaRepositoryFactoryBean
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.Import
import org.springframework.data.repository.config.BootstrapMode
import org.springframework.data.repository.config.DefaultRepositoryBaseClass
import org.springframework.data.repository.query.QueryLookupStrategy
import java.lang.annotation.Inherited
import kotlin.reflect.KClass

/**
 * @author nicomr70
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@Inherited
@Import(ReactiveJpaRepositoriesRegistrar::class)
annotation class EnableReactiveJpaRepositories(
    vararg val value: String = [],
    val basePackages: Array<String> = [],
    val basePackageClasses: Array<KClass<*>> = [],
    val includeFilters: Array<ComponentScan.Filter> = [],
    val excludeFilters: Array<ComponentScan.Filter> = [],
    val repositoryImplementationPostfix: String = "Impl",
    val namedQueriesLocation: String = "",
    val queryLookupStrategy: QueryLookupStrategy.Key = QueryLookupStrategy.Key.CREATE_IF_NOT_FOUND,
    val repositoryFactoryBeanClass: KClass<*> = ReactiveJpaRepositoryFactoryBean::class,
    val repositoryBaseClass: KClass<*> = DefaultRepositoryBaseClass::class,  // JPA specific configuration
    val sessionFactoryRef: String = "reactiveSessionFactory",
    val reactiveJpaEntityOperationsRef: String = "reactiveJpaEntityTemplate",
    val considerNestedRepositories: Boolean = false,
    val enableDefaultTransactions: Boolean = true,
    val bootstrapMode: BootstrapMode = BootstrapMode.DEFAULT,
    val escapeCharacter: Char = '\\'
)
