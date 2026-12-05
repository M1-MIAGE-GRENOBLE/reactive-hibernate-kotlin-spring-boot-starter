package fr.uga.miage.data.jpa.reactive.repository.support

import jakarta.persistence.NoResultException
import org.aopalliance.intercept.MethodInterceptor
import org.aopalliance.intercept.MethodInvocation
import org.hibernate.reactive.stage.Stage
import org.springframework.aop.framework.ProxyFactory
import org.springframework.data.repository.core.RepositoryInformation
import org.springframework.data.repository.core.support.RepositoryProxyPostProcessor
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.util.function.Function

/**
 * @author Bao.Ngo
 */
class PersistenceExceptionHandlerPostProcessor(private val sessionFactory: Stage.SessionFactory?) :
    RepositoryProxyPostProcessor {
    override fun postProcess(factory: ProxyFactory, repositoryInformation: RepositoryInformation) {
        factory.addAdvice(PersistenceExceptionHandlerInterceptor(sessionFactory))
    }

    internal class PersistenceExceptionHandlerInterceptor(private val sessionFactory: Stage.SessionFactory?) :
        MethodInterceptor {
        @Throws(Throwable::class)
        override fun invoke(invocation: MethodInvocation): Any? {
            val proceed = invocation.proceed()
            if (proceed is Mono<*>) {
                return proceed.onErrorResume<NoResultException>(
                    NoResultException::class.java,
                    Function { e: NoResultException -> Mono.empty() })
            } else if (proceed is Flux<*>) {
                return proceed.onErrorResume<NoResultException>(
                    NoResultException::class.java,
                    Function { e: NoResultException -> Mono.empty() })
            }

            return proceed
        }
    }
}
