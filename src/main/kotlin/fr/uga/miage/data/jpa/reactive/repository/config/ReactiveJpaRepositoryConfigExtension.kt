package fr.uga.miage.data.jpa.reactive.repository.config

import fr.uga.miage.data.jpa.reactive.repository.ReactiveCrudRepository
import fr.uga.miage.data.jpa.reactive.repository.support.ReactiveJpaRepositoryFactoryBean
import jakarta.persistence.Entity
import jakarta.persistence.MappedSuperclass
import org.springframework.beans.factory.support.BeanDefinitionBuilder
import org.springframework.beans.factory.support.BeanDefinitionRegistry
import org.springframework.beans.factory.support.RootBeanDefinition
import org.springframework.core.annotation.AnnotationAttributes
import org.springframework.data.jpa.repository.config.JpaMetamodelMappingContextFactoryBean
import org.springframework.data.jpa.repository.support.JpaEvaluationContextExtension
import org.springframework.data.repository.config.AnnotationRepositoryConfigurationSource
import org.springframework.data.repository.config.RepositoryConfigurationExtensionSupport
import org.springframework.data.repository.config.RepositoryConfigurationSource
import org.springframework.data.repository.core.RepositoryMetadata
import java.util.Locale
import java.util.Optional
import java.util.function.Supplier

/**
 * @author nicomr70
 */
class ReactiveJpaRepositoryConfigExtension : RepositoryConfigurationExtensionSupport() {
    override fun getModuleName(): String = "REACTIVE_JPA"

    override fun getRepositoryFactoryBeanClassName(): String = ReactiveJpaRepositoryFactoryBean::class.java.name

    override fun getModulePrefix(): String = moduleName.lowercase(Locale.US)

    override fun getIdentifyingAnnotations(): Collection<Class<out Annotation>> =
        listOf(Entity::class.java, MappedSuperclass::class.java)

    override fun getIdentifyingTypes(): Collection<Class<*>> = setOf(ReactiveCrudRepository::class.java)

    override fun postProcess(
        builder: BeanDefinitionBuilder,
        config: AnnotationRepositoryConfigurationSource
    ) {

        val attributes: AnnotationAttributes = config.getAttributes()

        val reactiveJpaEntityOperationsRef: String = attributes.getString("reactiveJpaEntityOperationsRef")
        //    if (StringUtils.hasText(reactiveJpaEntityOperationsRef)) {
        builder.addPropertyReference("entityOperations", reactiveJpaEntityOperationsRef)
        builder.addPropertyValue(ESCAPE_CHARACTER_PROPERTY, getEscapeCharacter(config).orElse('\\'))
        //    } else {
        //      //TODO
        //    }
    }

    override fun registerBeansForRoot(
        registry: BeanDefinitionRegistry, config: RepositoryConfigurationSource
    ) {
        super.registerBeansForRoot(registry, config)

        //    registerSharedEntityMangerIfNotAlreadyRegistered(registry, config);
        val source: Any? = config.getSource()

        //    registerLazyIfNotAlreadyRegistered(
        //        () -> new RootBeanDefinition(EntityManagerBeanDefinitionRegistrarPostProcessor.class),
        // registry,
        //        EM_BEAN_DEFINITION_REGISTRAR_POST_PROCESSOR_BEAN_NAME, source);
        RepositoryConfigurationExtensionSupport.registerLazyIfNotAlreadyRegistered(
            Supplier { RootBeanDefinition(JpaMetamodelMappingContextFactoryBean::class.java) },
            registry,
            JPA_MAPPING_CONTEXT_BEAN_NAME,
            source
        )

        //    registerLazyIfNotAlreadyRegistered(() -> new RootBeanDefinition(PAB_POST_PROCESSOR),
        // registry,
        //        AnnotationConfigUtils.PERSISTENCE_ANNOTATION_PROCESSOR_BEAN_NAME, source);

        // Register bean definition for DefaultJpaContext

        //    registerLazyIfNotAlreadyRegistered(() -> {
        //
        //      RootBeanDefinition contextDefinition = new RootBeanDefinition(DefaultJpaContext.class);
        //      contextDefinition.setAutowireMode(AbstractBeanDefinition.AUTOWIRE_CONSTRUCTOR);
        //
        //      return contextDefinition;
        //
        //    }, registry, JPA_CONTEXT_BEAN_NAME, source);
        RepositoryConfigurationExtensionSupport.registerIfNotAlreadyRegistered(
            Supplier { RootBeanDefinition(JPA_METAMODEL_CACHE_CLEANUP_CLASSNAME) },
            registry,
            JPA_METAMODEL_CACHE_CLEANUP_CLASSNAME,
            source
        )

        // EvaluationContextExtension for JPA specific SpEL functions
        RepositoryConfigurationExtensionSupport.registerIfNotAlreadyRegistered(
            Supplier {
                val value: Any =
                    if (AnnotationRepositoryConfigurationSource::class.java.isInstance(config) //
                    )
                        config.getRequiredAttribute<Char>(ESCAPE_CHARACTER_PROPERTY, Char::class.javaObjectType) //
                    else
                        config.getAttribute(ESCAPE_CHARACTER_PROPERTY).orElse("\\")
                val builder: BeanDefinitionBuilder =
                    BeanDefinitionBuilder.rootBeanDefinition(JpaEvaluationContextExtension::class.java)
                builder.addConstructorArgValue(value)
                builder.getBeanDefinition()
            },
            registry,
            JpaEvaluationContextExtension::class.java.getName(),
            source
        )
    }

    override fun useRepositoryConfiguration(metadata: RepositoryMetadata): Boolean {
        return metadata.isReactiveRepository()
    }

    companion object {
        private const val JPA_METAMODEL_CACHE_CLEANUP_CLASSNAME =
            "org.springframework.data.jpa.util.JpaMetamodelCacheCleanup"
        private const val JPA_MAPPING_CONTEXT_BEAN_NAME = "jpaMappingContext"
        private const val ESCAPE_CHARACTER_PROPERTY = "escapeCharacter"

        private fun getEscapeCharacter(source: RepositoryConfigurationSource): Optional<Char> {
            try {
                return source.getAttribute<Char>(ESCAPE_CHARACTER_PROPERTY, Char::class.javaObjectType)
            } catch (`___`: IllegalArgumentException) {
                return Optional.empty<Char>()
            }
        }
    }
}
