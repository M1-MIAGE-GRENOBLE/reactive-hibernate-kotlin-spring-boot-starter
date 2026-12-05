package fr.uga.miage.data.jpa.reactive.repository.query

import jakarta.persistence.LockModeType
import jakarta.persistence.QueryHint
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.core.annotation.AnnotationUtils
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Meta
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.jpa.repository.QueryHints
import org.springframework.data.jpa.repository.QueryRewriter
import org.springframework.data.jpa.repository.query.DefaultJpaEntityMetadata
import org.springframework.data.jpa.repository.query.JpaEntityGraph
import org.springframework.data.jpa.repository.query.JpaEntityMetadata
import org.springframework.data.jpa.repository.query.Procedure
import org.springframework.data.projection.ProjectionFactory
import org.springframework.data.repository.core.RepositoryMetadata
import org.springframework.data.repository.query.Parameters
import org.springframework.data.repository.query.ParametersSource
import org.springframework.data.repository.query.QueryMethod
import org.springframework.data.repository.util.QueryExecutionConverters
import org.springframework.util.Assert
import org.springframework.util.ConcurrentReferenceHashMap
import org.springframework.util.StringUtils
import java.lang.reflect.Method
import java.util.Optional

class ReactiveJpaQueryMethod(
    private val method: Method,
    private val metadata: RepositoryMetadata,
    factory: ProjectionFactory,
    val queryExtractor: ReactiveJpaQueryExtractor
) : QueryMethod(method, metadata, factory) {

    val returnType: Class<*> = potentiallyUnwrapReturnTypeFor(metadata, method)

    private var storedProcedureAttributes: StoredProcedureAttributes? = null

    private val lockMode: LockModeType? by lazy {
        AnnotatedElementUtils.findMergedAnnotation(method, Lock::class.java)?.value
    }
    private val queryHints: QueryHints? by lazy {
        AnnotatedElementUtils.findMergedAnnotation(method, QueryHints::class.java)
    }
    private val modifying: Modifying? by lazy {
        AnnotatedElementUtils.findMergedAnnotation(method, Modifying::class.java)
    }
    private val jpaEntityGraph: JpaEntityGraph? by lazy {
        AnnotatedElementUtils.findMergedAnnotation(method, EntityGraph::class.java)
            ?.let { JpaEntityGraph(it, namedQueryName) }
    }
    private val nativeQuery: Boolean by lazy {
        getAnnotationValue("nativeQuery", Boolean::class.javaObjectType) ?: false
    }
    private val collectionQuery: Boolean by lazy {
        (isCollectionQueryInternal || super.isCollectionQuery()) && !NATIVE_ARRAY_TYPES.contains(this.returnType)
    }
    private val procedureQuery: Boolean by lazy {
        AnnotationUtils.findAnnotation(method, Procedure::class.java) != null
    }
    private val entityMetadata: JpaEntityMetadata<*> by lazy {
        @Suppress("UNCHECKED_CAST")
        DefaultJpaEntityMetadata(domainClass as Class<Any>)
    }
    private val annotationCache: MutableMap<Class<out Annotation>, Optional<out Annotation>> =
        ConcurrentReferenceHashMap()

    init {
        Assert.isTrue(
            !(isModifyingQuery && parameters.hasSpecialParameter()),
            String.format("Modifying method must not contain %s", Parameters.TYPES)
        )
        assertParameterNamesInAnnotatedQuery()
    }

    private val isCollectionQueryInternal: Boolean
        get() {
            val returnTypeInformation = metadata.getReturnType(method)
            return !ReactiveJpaQueryExecutionConverters.isSingleValue(returnTypeInformation.type)
        }

    private fun assertParameterNamesInAnnotatedQuery() {
        val annotatedQuery = this.annotatedQuery

        if (!DeclaredQuery.of(annotatedQuery, this.nativeQuery).hasNamedParameter()) {
            return
        }

        for (parameter in parameters) {
            if (!parameter.isNamedParameter) {
                continue
            }

            if (!StringUtils.hasText(annotatedQuery)
                || !annotatedQuery!!.contains(String.format(":%s", parameter.name.get()))
                && !annotatedQuery.contains(String.format("#%s", parameter.name.get()))
            ) {
                throw IllegalStateException(
                    String.format(
                        "Using named parameters for method %s but parameter '%s' not found in annotated query '%s'",
                        method, parameter.name, annotatedQuery
                    )
                )
            }
        }
    }

    override fun getEntityInformation(): JpaEntityMetadata<*> = this.entityMetadata

    override fun isModifyingQuery(): Boolean = modifying != null

    @Suppress("UNCHECKED_CAST")
    private fun <A : Annotation> doFindAnnotation(annotationType: Class<A>): Optional<A> {
        return this.annotationCache.computeIfAbsent(annotationType) {
            Optional.ofNullable(AnnotatedElementUtils.findMergedAnnotation(method, it))
        } as Optional<A>
    }

    val hints: List<QueryHint>
        get() = this.queryHints?.value?.toList() ?: emptyList()

    fun getLockModeType(): LockModeType? = lockMode

    val entityGraph: JpaEntityGraph?
        get() = jpaEntityGraph

    fun applyHintsToCountQuery(): Boolean = this.queryHints?.forCounting ?: false

    fun hasQueryMetaAttributes(): Boolean = this.metaAnnotation != null

    val metaAnnotation: Meta?
        get() = doFindAnnotation(Meta::class.java).orElse(null)

    val queryMetaAttributes: org.springframework.data.jpa.repository.query.Meta
        get() {
            val meta = this.metaAnnotation ?: return org.springframework.data.jpa.repository.query.Meta()

            val metaAttributes = org.springframework.data.jpa.repository.query.Meta()

            if (StringUtils.hasText(meta.comment)) {
                metaAttributes.setComment(meta.comment)
            }

            return metaAttributes
        }

    val annotatedQuery: String?
        get() {
            val query = getAnnotationValue("value", String::class.java)
            return if (StringUtils.hasText(query)) query else null
        }

    fun hasAnnotatedQueryName(): Boolean = StringUtils.hasText(getAnnotationValue("name", String::class.java))

    val requiredAnnotatedQuery: String
        get() = this.annotatedQuery
            ?: throw IllegalStateException(String.format("No annotated query found for query method %s", name))

    val countQuery: String?
        get() {
            val countQuery = getAnnotationValue("countQuery", String::class.java)
            return if (StringUtils.hasText(countQuery)) countQuery else null
        }

    val countQueryProjection: String?
        get() {
            val countProjection = getAnnotationValue("countProjection", String::class.java)
            return if (StringUtils.hasText(countProjection)) countProjection else null
        }

    fun isNativeQuery(): Boolean = this.nativeQuery

    override fun getNamedQueryName(): String {
        val annotatedName = getAnnotationValue("name", String::class.java)
        return if (StringUtils.hasText(annotatedName)) annotatedName!! else super.getNamedQueryName()
    }

    val namedCountQueryName: String
        get() {
            val annotatedName = getAnnotationValue("countName", String::class.java)
            return if (StringUtils.hasText(annotatedName)) annotatedName!! else "$namedQueryName.count"
        }

    val flushAutomatically: Boolean
        get() = getMergedOrDefaultAnnotationValue(
            "flushAutomatically", Modifying::class.java, Boolean::class.javaObjectType
        ) ?: false

    val clearAutomatically: Boolean
        get() = getMergedOrDefaultAnnotationValue(
            "clearAutomatically", Modifying::class.java, Boolean::class.javaObjectType
        ) ?: false

    private fun <T : Any> getAnnotationValue(attribute: String, type: Class<T>): T? =
        getMergedOrDefaultAnnotationValue(attribute, Query::class.java, type)

    private fun <T : Any> getMergedOrDefaultAnnotationValue(
        attribute: String,
        annotationType: Class<out Annotation>,
        targetType: Class<T>
    ): T? {
        val annotation = AnnotatedElementUtils.findMergedAnnotation(method, annotationType)
        val value =
            if (annotation == null) AnnotationUtils.getDefaultValue(annotationType, attribute)
            else AnnotationUtils.getValue(annotation, attribute)
        return targetType.cast(value)
    }

    override fun createParameters(parametersSource: ParametersSource): ReactiveJpaParameters =
        ReactiveJpaParameters(parametersSource)

    override fun getParameters(): ReactiveJpaParameters = super.getParameters() as ReactiveJpaParameters

    override fun isCollectionQuery(): Boolean = this.collectionQuery

    fun isProcedureQuery(): Boolean = this.procedureQuery

    val procedureAttributes: StoredProcedureAttributes
        get() {
            var attributes = storedProcedureAttributes
            if (attributes == null) {
                attributes = STORED_PROCEDURE_ATTRIBUTE_SOURCE.createFrom(method, entityInformation)
                this.storedProcedureAttributes = attributes
            }
            return attributes
        }

    @Suppress("UNCHECKED_CAST")
    val queryRewriter: Class<out QueryRewriter>
        get() = getMergedOrDefaultAnnotationValue(
            "queryRewriter", Query::class.java, Class::class.java
        ) as Class<out QueryRewriter>

    companion object {
        private val NATIVE_ARRAY_TYPES: Set<Class<*>> = setOf(
            ByteArray::class.java,
            Array<Byte>::class.java,
            CharArray::class.java,
            Array<Char>::class.java
        )
        private val STORED_PROCEDURE_ATTRIBUTE_SOURCE = StoredProcedureAttributeSource.INSTANCE

        private fun potentiallyUnwrapReturnTypeFor(metadata: RepositoryMetadata, method: Method): Class<*> {
            var returnType = metadata.getReturnType(method)

            while (QueryExecutionConverters.supports(returnType.type)
                || QueryExecutionConverters.supportsUnwrapping(returnType.type)
            ) {
                returnType = returnType.requiredComponentType
            }

            return returnType.type
        }
    }
}
