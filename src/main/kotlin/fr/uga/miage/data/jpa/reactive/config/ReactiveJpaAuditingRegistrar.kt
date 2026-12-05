package fr.uga.miage.data.jpa.reactive.config

import fr.uga.miage.data.jpa.reactive.mapping.event.ReactiveAuditingEntityCallback
import org.springframework.beans.factory.config.BeanDefinition
import org.springframework.beans.factory.support.BeanDefinitionBuilder
import org.springframework.beans.factory.support.BeanDefinitionRegistry
import org.springframework.beans.factory.support.RootBeanDefinition
import org.springframework.data.auditing.ReactiveIsNewAwareAuditingHandler
import org.springframework.data.auditing.config.AuditingBeanDefinitionRegistrarSupport
import org.springframework.data.auditing.config.AuditingConfiguration
import org.springframework.data.config.ParsingUtils
import org.springframework.data.jpa.repository.config.JpaMetamodelMappingContextFactoryBean

/**
 * @author nicomr70
 */
internal class ReactiveJpaAuditingRegistrar : AuditingBeanDefinitionRegistrarSupport() {
    override fun getAnnotation(): Class<out Annotation> = EnableReactiveJpaAuditing::class.java
    override fun getAuditingHandlerBeanName(): String = "reactiveJpaAuditingHandler"

    override fun postProcess(
        builder: BeanDefinitionBuilder,
        configuration: AuditingConfiguration,
        registry: BeanDefinitionRegistry
    ) {
        builder.setFactoryMethod("from").addConstructorArgReference(JPA_MAPPING_CONTEXT_BEAN_NAME)
    }

    override fun getAuditHandlerBeanDefinitionBuilder(
        configuration: AuditingConfiguration
    ): BeanDefinitionBuilder = configureDefaultAuditHandlerAttributes(
        configuration,
        BeanDefinitionBuilder.rootBeanDefinition(ReactiveIsNewAwareAuditingHandler::class.java)
    )

    override fun registerAuditListenerBeanDefinition(
        auditingHandlerDefinition: BeanDefinition, registry: BeanDefinitionRegistry
    ) {

        if (registry.containsBeanDefinition(JPA_MAPPING_CONTEXT_BEAN_NAME).not()) {
            registry.registerBeanDefinition(
                JPA_MAPPING_CONTEXT_BEAN_NAME,  //
                RootBeanDefinition(JpaMetamodelMappingContextFactoryBean::class.java)
            )
        }

        BeanDefinitionBuilder.rootBeanDefinition(ReactiveAuditingEntityCallback::class.java)
            .apply {
                addConstructorArgValue(
                    ParsingUtils
                        .getObjectFactoryBeanDefinition(auditingHandlerBeanName, registry)
                )
            }.let {
                registerInfrastructureBeanWithId(
                    it.beanDefinition,
                    ReactiveAuditingEntityCallback::class.java.getName(),
                    registry
                )

            }
    }

    companion object {
        private const val JPA_MAPPING_CONTEXT_BEAN_NAME = "jpaMappingContext"
    }
}
