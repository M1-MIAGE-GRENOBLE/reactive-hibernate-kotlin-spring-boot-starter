package fr.uga.miage.data.jpa.reactive.repository.config

import org.springframework.data.repository.config.RepositoryBeanDefinitionRegistrarSupport
import org.springframework.data.repository.config.RepositoryConfigurationExtension

/**
 * @author nicomr70
 */
internal class ReactiveJpaRepositoriesRegistrar : RepositoryBeanDefinitionRegistrarSupport() {
    override fun getAnnotation(): Class<out Annotation>  = EnableReactiveJpaRepositories::class.java
    override fun getExtension(): RepositoryConfigurationExtension  = ReactiveJpaRepositoryConfigExtension()
    @EnableReactiveJpaRepositories
    private class EnableReactiveRepositoriesConfiguration
}
