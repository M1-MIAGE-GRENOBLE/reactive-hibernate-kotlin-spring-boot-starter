package fr.uga.miage.data.jpa.reactive.repository.support

import jakarta.persistence.LockModeType
import jakarta.persistence.QueryHint
import org.aopalliance.intercept.MethodInterceptor
import org.aopalliance.intercept.MethodInvocation
import org.springframework.aop.framework.ProxyFactory
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.core.annotation.AnnotationUtils
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Meta
import org.springframework.data.jpa.repository.support.CrudMethodMetadata
import org.springframework.data.jpa.repository.support.MutableQueryHints
import org.springframework.data.jpa.repository.support.QueryHints
import org.springframework.data.repository.core.RepositoryInformation
import org.springframework.data.repository.core.support.RepositoryProxyPostProcessor
import org.springframework.lang.Nullable
import org.springframework.util.Assert
import org.springframework.util.ReflectionUtils
import org.springframework.util.ReflectionUtils.MethodCallback
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap
import java.util.function.Predicate
import java.util.function.Supplier

/**
 * @author Bao.Ngo
 */
class CrudMethodMetadataPostProcessor : RepositoryProxyPostProcessor {
    override fun postProcess(factory: ProxyFactory, repositoryInformation: RepositoryInformation) {
        factory.addAdvice(
            CrudMethodMetadataPopulatingMethodInterceptor(
                repositoryInformation
            )
        )
    }

    internal class CrudMethodMetadataPopulatingMethodInterceptor(repositoryInformation: RepositoryInformation) :
        MethodInterceptor {
        private val implementations: MutableSet<Method?> = HashSet<Method?>()

        init {
            ReflectionUtils.doWithMethods(
                repositoryInformation.getRepositoryInterface(),
                MethodCallback { e: Method? -> implementations.add(e) },
                ReflectionUtils.MethodFilter { method: Method? -> !repositoryInformation.isQueryMethod(method!!) })
        }

        @Throws(Throwable::class)
        override fun invoke(invocation: MethodInvocation): Any? {
            val method = invocation.getMethod()
            val proceeded = invocation.proceed()

            if (!implementations.contains(method)) {
                return proceeded
            }

            var methodMetadata: Mono<CrudMethodMetadata>? = METADATA_CACHE.get(method)

            if (methodMetadata == null) {
                val supplier: Supplier<CrudMethodMetadata?> = Supplier { DefaultCrudMethodMetadata(method) }
                methodMetadata = Mono.fromSupplier<CrudMethodMetadata>(supplier).cache()
                METADATA_CACHE.putIfAbsent(method, methodMetadata)
            }

            if (proceeded is Mono<*>) {
                return proceeded.contextWrite(CrudMethodMetadataContextHolder.set(methodMetadata))
            }

            if (proceeded is Flux<*>) {
                return proceeded.contextWrite(CrudMethodMetadataContextHolder.set(methodMetadata))
            }

            return proceeded
        }

        companion object {
            private val METADATA_CACHE: ConcurrentMap<Method?, Mono<CrudMethodMetadata>?> =
                ConcurrentHashMap<Method?, Mono<CrudMethodMetadata>?>()
        }
    }

    private class DefaultCrudMethodMetadata(method: Method) : CrudMethodMetadata {
        @Nullable
        private val lockModeType: LockModeType?
        private val queryHints: QueryHints
        private val queryHintsForCount: QueryHints

        @Nullable
        private val comment: String?

        @Nullable
        private val entityGraph: EntityGraph?
        private val method: Method

        init {
            Assert.notNull(method, "Method must not be null")

            this.lockModeType = findLockModeType(method)
            this.queryHints =
                findQueryHints(method, Predicate { it: org.springframework.data.jpa.repository.QueryHints? -> true })
            this.queryHintsForCount = findQueryHints(
                method,
                Predicate { obj: org.springframework.data.jpa.repository.QueryHints? -> obj!!.forCounting })
            this.comment = findComment(method)
            this.entityGraph = findEntityGraph(method)
            this.method = method
        }

        @Nullable
        override fun getLockModeType(): LockModeType? {
            return lockModeType
        }

        override fun getQueryHints(): QueryHints {
            return queryHints
        }

        override fun getQueryHintsForCount(): QueryHints {
            return queryHintsForCount
        }

        override fun getComment(): String? {
            return comment
        }

        @Nullable
        override fun getEntityGraph(): EntityGraph? {
            return entityGraph
        }

        override fun getMethod(): Method {
            return method
        }

        companion object {
            @Nullable
            private fun findEntityGraph(method: Method): EntityGraph? {
                return AnnotatedElementUtils.findMergedAnnotation<EntityGraph>(method, EntityGraph::class.java)
            }

            @Nullable
            private fun findLockModeType(method: Method): LockModeType? {
                val annotation = AnnotatedElementUtils.findMergedAnnotation<Lock>(method, Lock::class.java)
                return if (annotation == null) null else AnnotationUtils.getValue(annotation) as LockModeType?
            }

            private fun findQueryHints(
                method: Method, annotationFilter: Predicate<org.springframework.data.jpa.repository.QueryHints?>
            ): QueryHints {
                val queryHints = MutableQueryHints()
                val queryHintsAnnotation =
                    AnnotatedElementUtils.findMergedAnnotation<org.springframework.data.jpa.repository.QueryHints>(
                        method,
                        org.springframework.data.jpa.repository.QueryHints::class.java
                    )
                if (queryHintsAnnotation != null && annotationFilter.test(queryHintsAnnotation)) {
                    for (hint in queryHintsAnnotation.value) {
                        queryHints.add(hint.name, hint.value)
                    }
                }

                val queryHintAnnotation = AnnotationUtils.findAnnotation<QueryHint>(method, QueryHint::class.java)
                if (queryHintAnnotation != null) {
                    queryHints.add(queryHintAnnotation.name, queryHintAnnotation.value)
                }

                return queryHints
            }

            @Nullable
            private fun findComment(method: Method): String? {
                val annotation = AnnotatedElementUtils.findMergedAnnotation<Meta>(method, Meta::class.java)
                return if (annotation == null) null else AnnotationUtils.getValue(annotation, "comment") as String?
            }
        }
    }
}
