package fr.uga.miage.test

import fr.uga.miage.data.jpa.reactive.config.EnableReactiveJpaAuditing
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.domain.ReactiveAuditorAware
import reactor.core.publisher.Mono
import java.util.concurrent.atomic.AtomicReference

/** Auditeur courant, modifiable par les tests. `null` = aucun utilisateur authentifié. */
object CurrentUser {
    val name = AtomicReference<String?>("alice")
}

@Configuration(proxyBeanMethods = false)
@EnableReactiveJpaAuditing(auditorAwareRef = "testAuditor")
class AuditingTestConfig {
    @Bean
    fun testAuditor(): ReactiveAuditorAware<String> =
        ReactiveAuditorAware { Mono.justOrEmpty(CurrentUser.name.get()) }
}
