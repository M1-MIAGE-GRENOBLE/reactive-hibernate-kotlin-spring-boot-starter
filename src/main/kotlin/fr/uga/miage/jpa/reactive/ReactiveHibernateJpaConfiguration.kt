package fr.uga.miage.jpa.reactive

import fr.uga.miage.jpa.pu.CustomPersistenceUnitManager
import fr.uga.miage.jpa.reactive.connection.ReactiveHibernateTransactionManager
import jakarta.persistence.EntityManagerFactory
import jakarta.transaction.Status
import jakarta.transaction.Synchronization
import jakarta.transaction.SystemException
import jakarta.transaction.Transaction
import jakarta.transaction.UserTransaction
import org.apache.commons.lang3.StringUtils
import org.hibernate.boot.model.naming.ImplicitNamingStrategy
import org.hibernate.boot.model.naming.PhysicalNamingStrategy
import org.hibernate.cfg.AvailableSettings
import org.hibernate.cfg.TransactionSettings
import org.hibernate.engine.transaction.jta.platform.spi.JtaPlatform
import org.hibernate.reactive.provider.ReactivePersistenceProvider
import org.hibernate.reactive.stage.Stage
import org.springframework.beans.factory.BeanCreationException
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.BeanFactory
import org.springframework.beans.factory.config.BeanDefinition
import org.springframework.beans.factory.support.AbstractBeanDefinition
import org.springframework.beans.factory.support.BeanDefinitionBuilder
import org.springframework.beans.factory.support.BeanDefinitionRegistry
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor
import org.springframework.core.Ordered
import org.springframework.core.PriorityOrdered
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory
import org.springframework.transaction.interceptor.TransactionAttributeSource
import fr.uga.miage.jpa.reactive.connection.ReactiveAwareTransactionAttributeSource
import org.springframework.boot.autoconfigure.AutoConfigurationPackages
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.hibernate.autoconfigure.HibernateProperties
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer
import org.springframework.boot.hibernate.autoconfigure.HibernateSettings
import org.springframework.boot.jpa.autoconfigure.JpaProperties
import org.springframework.boot.persistence.autoconfigure.EntityScanPackages
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment
import org.springframework.orm.jpa.JpaVendorAdapter
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean
import org.springframework.orm.jpa.hibernate.SpringBeanContainer
import org.springframework.orm.jpa.persistenceunit.PersistenceUnitManager
import org.springframework.orm.jpa.vendor.AbstractJpaVendorAdapter
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter
import org.springframework.transaction.TransactionManager
import org.springframework.util.ClassUtils
import java.util.function.Supplier

/**
 * @author nicomr70
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(HibernateProperties::class)
class ReactiveHibernateJpaConfiguration(
    private val properties: JpaProperties,
    private val beanFactory: ConfigurableListableBeanFactory,
    private val environment: Environment,
    private val hibernateProperties: HibernateProperties,
    physicalNamingStrategy: ObjectProvider<PhysicalNamingStrategy>,
    implicitNamingStrategy: ObjectProvider<ImplicitNamingStrategy>,
    hibernatePropertiesCustomizers: ObjectProvider<HibernatePropertiesCustomizer>
) {
    private val hibernatePropertiesCustomizers: List<HibernatePropertiesCustomizer> =
        determineHibernatePropertiesCustomizers(
            physicalNamingStrategy.getIfAvailable(),
            implicitNamingStrategy.getIfAvailable(),
            beanFactory,
            hibernatePropertiesCustomizers.orderedStream().toList()
        )

    private fun determineHibernatePropertiesCustomizers(
        physicalNamingStrategy: PhysicalNamingStrategy?,
        implicitNamingStrategy: ImplicitNamingStrategy?,
        beanFactory: ConfigurableListableBeanFactory,
        hibernatePropertiesCustomizers: List<HibernatePropertiesCustomizer>
    ): List<HibernatePropertiesCustomizer> {
        val customizers = ArrayList<HibernatePropertiesCustomizer>()
        if (ClassUtils.isPresent(
                "org.hibernate.resource.beans.container.spi.BeanContainer", javaClass.classLoader
            )
        ) {
            customizers.add(HibernatePropertiesCustomizer { props ->
                props[AvailableSettings.BEAN_CONTAINER] = SpringBeanContainer(beanFactory)
            })
        }
        if (physicalNamingStrategy != null || implicitNamingStrategy != null) {
            customizers.add(
                NamingStrategiesHibernatePropertiesCustomizer(physicalNamingStrategy, implicitNamingStrategy)
            )
        }
        customizers.addAll(hibernatePropertiesCustomizers)
        return customizers
    }

    @Bean(REACTIVE_JPA_VENDOR_ADAPTER)
    @ConditionalOnMissingBean(name = [REACTIVE_JPA_VENDOR_ADAPTER])
    fun reactiveJpaVendorAdapter(): JpaVendorAdapter = createJpaVendorAdapter().apply {
        setShowSql(properties.isShowSql)
        properties.database?.let { setDatabase(it) }
        properties.databasePlatform?.let { setDatabasePlatform(it) }
        setGenerateDdl(properties.isGenerateDdl)
    }

    @Bean(REACTIVE_ENTITY_MANAGER_FACTORY_BUILDER)
    @ConditionalOnMissingBean(name = [REACTIVE_ENTITY_MANAGER_FACTORY_BUILDER])
    fun reactiveEntityManagerFactoryBuilder(
        @Qualifier(REACTIVE_JPA_VENDOR_ADAPTER) jpaVendorAdapter: JpaVendorAdapter,
        persistenceUnitManager: ObjectProvider<PersistenceUnitManager>,
        customizers: ObjectProvider<EntityManagerFactoryBuilderCustomizer>
    ): EntityManagerFactoryBuilder {
        val jpaProps: Map<String, String> =
            withDataSourceProperties(this.properties.properties).mapValues { it.value.toString() }
        if (StringUtils.isBlank(jpaProps["jakarta.persistence.jdbc.url"])) {
            throw EntityManagerFactoryBeanCreationException(
                "Failed to determine a suitable jakarta.persistence.jdbc.url Connection URL", jpaProps
            )
        }

        val builder = EntityManagerFactoryBuilder(
            jpaVendorAdapter, jpaProps, persistenceUnitManager.getIfAvailable()
        )
        customizers.orderedStream().forEach { customizer -> customizer.customize(builder) }
        return builder
    }

    // Pas candidat à l'autowiring par type : l'`EntityManagerFactory` injecté sans qualifier reste celui de la JPA bloquante.
    @Bean(name = [REACTIVE_ENTITY_MANAGER_FACTORY], autowireCandidate = false)
    @ConditionalOnMissingBean(name = [REACTIVE_ENTITY_MANAGER_FACTORY])
    fun reactiveEntityManagerFactory(
        @Qualifier(REACTIVE_ENTITY_MANAGER_FACTORY_BUILDER) factoryBuilder: EntityManagerFactoryBuilder
    ): LocalContainerEntityManagerFactoryBean {
        val vendorProperties = withDataSourceProperties(this.vendorProperties)
        customizeVendorProperties(vendorProperties)
        val factoryBean = factoryBuilder
            .builder()
            .properties(vendorProperties)
            .mappingResources(*this.mappingResources)
            .build()
        factoryBean.setPersistenceProviderClass(ReactivePersistenceProvider::class.java)
        val persistenceUnitManager = CustomPersistenceUnitManager(factoryBean.jpaPropertyMap)
        val packagesToScan = this.packagesToScan
        persistenceUnitManager.setPackagesToScan(*packagesToScan)
        factoryBean.setPersistenceUnitManager(persistenceUnitManager)
        factoryBean.setPackagesToScan(*packagesToScan)
        persistenceUnitManager.afterPropertiesSet()

        return factoryBean
    }

    @Bean(REACTIVE_SESSION_FACTORY)
    fun reactiveSessionFactory(): Stage.SessionFactory =
        beanFactory.getBean(REACTIVE_ENTITY_MANAGER_FACTORY, EntityManagerFactory::class.java)
            .unwrap(Stage.SessionFactory::class.java)

    @Bean(REACTIVE_TRANSACTION_MANAGER)
    fun reactiveTransactionManager(
        @Qualifier(REACTIVE_SESSION_FACTORY) sessionFactory: Stage.SessionFactory
    ): TransactionManager =
        ReactiveHibernateTransactionManager(sessionFactory)

    /**
     * Complète [target] avec la connexion lue dans `spring.datasource.*` (url, username, password).
     * Une propriété déjà définie explicitement (`spring.jpa.properties.jakarta.persistence.jdbc.*`) reste prioritaire.
     */
    private fun withDataSourceProperties(source: Map<String, Any>): MutableMap<String, Any> {
        val result = LinkedHashMap(source)
        DATASOURCE_MAPPING.forEach { (springKey, jpaKey) ->
            val value = environment.getProperty(springKey)
            if (!value.isNullOrBlank() && result[jpaKey]?.toString().isNullOrBlank()) {
                result[jpaKey] = value
            }
        }
        return result
    }

    private val mappingResources: Array<String>
        get() = this.properties.mappingResources.toTypedArray()

    protected fun customizeVendorProperties(vendorProperties: MutableMap<String, Any>) {
        if (!vendorProperties.containsKey(TransactionSettings.JTA_PLATFORM)) {
            configureJtaPlatform(vendorProperties)
        }
    }

    private fun configureJtaPlatform(vendorProperties: MutableMap<String, Any>) {
        // Reactive Hibernate does not support JTA: make sure Hibernate doesn't attempt to auto-detect a JTA platform
        vendorProperties[TransactionSettings.JTA_PLATFORM] = NoJtaPlatform.INSTANCE
    }

    protected val vendorProperties: MutableMap<String, Any>
        get() {
            val defaultDdlMode = Supplier { "none" }
            return LinkedHashMap(
                this.hibernateProperties.determineHibernateProperties(
                    this.properties.properties,
                    HibernateSettings()
                        .ddlAuto(defaultDdlMode)
                        .hibernatePropertiesCustomizers(this.hibernatePropertiesCustomizers)
                )
            )
        }

    protected val packagesToScan: Array<String>
        get() {
            var packages: List<String> = EntityScanPackages.get(this.beanFactory).packageNames
            if (packages.isEmpty() && AutoConfigurationPackages.has(this.beanFactory)) {
                packages = AutoConfigurationPackages.get(this.beanFactory)
            }
            return packages.toTypedArray()
        }

    protected fun createJpaVendorAdapter(): AbstractJpaVendorAdapter = HibernateJpaVendorAdapter()

    companion object {
        /**
         * Enveloppe le `TransactionAttributeSource` de Spring pour que `@Transactional` (sans manager précisé)
         * choisisse le manager réactif ou bloquant selon le type de retour de la méthode.
         * `static` pour ne pas initialiser cette configuration trop tôt.
         */
        @JvmStatic
        @Bean
        fun reactiveAwareTransactionAttributeSourceRegistrar(): BeanDefinitionRegistryPostProcessor =
            TransactionAttributeSourceRegistrar()

        /**
         * Substitue, dans le registre, le bean `transactionAttributeSource` de Spring par notre wrapper.
         *
         * On passe par la définition et non par un `BeanPostProcessor` : le bean est créé par l'infrastructure
         * transactionnelle avant l'enregistrement des BPP ordinaires, qui ne le voient donc jamais.
         * La définition d'origine est conservée sous un autre nom (hors autowiring) et déléguée par le wrapper.
         */
        private class TransactionAttributeSourceRegistrar : BeanDefinitionRegistryPostProcessor, PriorityOrdered {
            override fun getOrder(): Int = Ordered.LOWEST_PRECEDENCE

            override fun postProcessBeanDefinitionRegistry(registry: BeanDefinitionRegistry) {
                if (!registry.containsBeanDefinition(SOURCE_BEAN) || registry.containsBeanDefinition(DELEGATE_BEAN)) return

                val original = registry.getBeanDefinition(SOURCE_BEAN)
                registry.removeBeanDefinition(SOURCE_BEAN)
                (original as? AbstractBeanDefinition)?.isAutowireCandidate = false
                registry.registerBeanDefinition(DELEGATE_BEAN, original)

                val wrapper = BeanDefinitionBuilder
                    .rootBeanDefinition(TransactionAttributeSource::class.java) {
                        ReactiveAwareTransactionAttributeSource(
                            (registry as BeanFactory).getBean(DELEGATE_BEAN, TransactionAttributeSource::class.java)
                        )
                    }
                    .setRole(BeanDefinition.ROLE_INFRASTRUCTURE)
                    .beanDefinition
                registry.registerBeanDefinition(SOURCE_BEAN, wrapper)
            }

            override fun postProcessBeanFactory(beanFactory: ConfigurableListableBeanFactory) {}

            private companion object {
                const val SOURCE_BEAN = "transactionAttributeSource"
                const val DELEGATE_BEAN = "reactiveDelegateTransactionAttributeSource"
            }
        }

        private val DATASOURCE_MAPPING = mapOf(
            "spring.datasource.url" to "jakarta.persistence.jdbc.url",
            "spring.datasource.username" to "jakarta.persistence.jdbc.user",
            "spring.datasource.password" to "jakarta.persistence.jdbc.password"
        )

        const val REACTIVE_JPA_VENDOR_ADAPTER = "reactiveJpaVendorAdapter"
        const val REACTIVE_ENTITY_MANAGER_FACTORY_BUILDER = "reactiveEntityManagerFactoryBuilder"
        const val REACTIVE_ENTITY_MANAGER_FACTORY = "reactiveEntityManagerFactory"
        const val REACTIVE_SESSION_FACTORY = "reactiveSessionFactory"
        const val REACTIVE_TRANSACTION_MANAGER = "reactiveTransactionManager"
    }

    private class NoJtaPlatform : JtaPlatform {
        override fun retrieveTransactionManager(): jakarta.transaction.TransactionManager? = null

        override fun retrieveUserTransaction(): UserTransaction? = null

        override fun getTransactionIdentifier(transaction: Transaction): Any? = null

        override fun registerSynchronization(synchronization: Synchronization) {}

        override fun canRegisterSynchronization(): Boolean = false

        @Throws(SystemException::class)
        override fun getCurrentStatus(): Int = Status.STATUS_UNKNOWN

        companion object {
            val INSTANCE: NoJtaPlatform = NoJtaPlatform()
        }
    }

    private class NamingStrategiesHibernatePropertiesCustomizer(
        private val physicalNamingStrategy: PhysicalNamingStrategy?,
        private val implicitNamingStrategy: ImplicitNamingStrategy?
    ) : HibernatePropertiesCustomizer {
        override fun customize(hibernateProperties: MutableMap<String, Any>) {
            physicalNamingStrategy?.let { hibernateProperties["hibernate.physical_naming_strategy"] = it }
            implicitNamingStrategy?.let { hibernateProperties["hibernate.implicit_naming_strategy"] = it }
        }
    }

    class EntityManagerFactoryBeanCreationException(msg: String, val jpaProps: Map<String, String>) :
        BeanCreationException(msg)
}
