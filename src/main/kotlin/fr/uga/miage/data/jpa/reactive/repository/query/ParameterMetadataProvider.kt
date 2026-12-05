package fr.uga.miage.data.jpa.reactive.repository.query

import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.ParameterExpression
import org.springframework.data.jpa.repository.query.EscapeCharacter
import org.springframework.data.repository.query.Parameter
import org.springframework.data.repository.query.Parameters
import org.springframework.data.repository.query.ParametersParameterAccessor
import org.springframework.data.repository.query.parser.Part
import org.springframework.util.Assert
import org.springframework.util.ClassUtils
import org.springframework.util.ObjectUtils

class ParameterMetadataProvider private constructor(
    private val builder: CriteriaBuilder,
    private val bindableParameterValues: Iterator<Any?>?,
    parameters: Parameters<*, *>,
    val escape: EscapeCharacter
) {
    private val parameters: Iterator<Parameter> = parameters.bindableParameters.iterator()
    val expressions: MutableList<ParameterMetadata<*>> = ArrayList()

    constructor(builder: CriteriaBuilder, accessor: ParametersParameterAccessor, escape: EscapeCharacter) : this(
        builder,
        accessor.iterator(),
        accessor.parameters,
        escape
    )

    constructor(builder: CriteriaBuilder, parameters: Parameters<*, *>, escape: EscapeCharacter) : this(
        builder,
        null,
        parameters,
        escape
    )

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> next(part: Part): ParameterMetadata<T> {
        Assert.isTrue(parameters.hasNext()) { String.format("No parameter available for part %s", part) }

        val parameter = parameters.next()
        return next(part, parameter.type as Class<T>, parameter)
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> next(part: Part, type: Class<T>): ParameterMetadata<out T> {
        val parameter = parameters.next()
        val typeToUse: Class<*> = if (ClassUtils.isAssignable(type, parameter.type)) parameter.type else type
        return next(part, typeToUse as Class<T>, parameter)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> next(part: Part, type: Class<T>, parameter: Parameter): ParameterMetadata<T> {
        // We treat Expression types as Object values since the real value to be bound as a parameter is
        // determined at query time.
        val reifiedType: Class<T> = if (Expression::class.java == type) Any::class.java as Class<T> else type

        val expression: ParameterExpression<T> = if (parameter.isExplicitlyNamed) {
            val name = parameter.name.orElseThrow { IllegalArgumentException("o_O Parameter needs to be named") }
            builder.parameter(reifiedType, name)
        } else {
            builder.parameter(reifiedType)
        }

        val value: Any? = if (bindableParameterValues == null) PLACEHOLDER else bindableParameterValues.next()

        val metadata = ParameterMetadata(expression, part, value, escape)
        expressions.add(metadata)

        return metadata
    }

    class ParameterMetadata<T>(
        val expression: ParameterExpression<T>,
        part: Part,
        value: Any?,
        private val escape: EscapeCharacter
    ) {
        private val type: Part.Type =
            if (value == null && Part.Type.SIMPLE_PROPERTY == part.type) Part.Type.IS_NULL else part.type
        private val ignoreCase: Boolean = Part.IgnoreCaseType.ALWAYS == part.shouldIgnoreCase()
        private val noWildcards: Boolean = part.property.leafProperty.isCollection

        val isNullParameter: Boolean
            get() = Part.Type.IS_NULL == type

        fun prepare(value: Any?): Any? {
            if (value == null || expression.javaType == null) {
                return value
            }

            if (String::class.java == expression.javaType && !noWildcards) {
                return when (type) {
                    Part.Type.STARTING_WITH -> String.format("%s%%", escape.escape(value.toString()))
                    Part.Type.ENDING_WITH -> String.format("%%%s", escape.escape(value.toString()))
                    Part.Type.CONTAINING, Part.Type.NOT_CONTAINING ->
                        String.format("%%%s%%", escape.escape(value.toString()))
                    else -> value
                }
            }

            return if (Collection::class.java.isAssignableFrom(expression.javaType)) {
                upperIfIgnoreCase(ignoreCase, toCollection(value))
            } else {
                value
            }
        }

        companion object {
            private fun toCollection(value: Any?): Collection<*>? {
                if (value == null) {
                    return null
                }

                if (value is Collection<*>) {
                    return value.ifEmpty { null }
                }

                if (ObjectUtils.isArray(value)) {
                    val collection = ObjectUtils.toObjectArray(value).toList()
                    return collection.ifEmpty { null }
                }

                return setOf(value)
            }

            @Suppress("UNCHECKED_CAST")
            private fun upperIfIgnoreCase(ignoreCase: Boolean, collection: Collection<*>?): Collection<*>? {
                if (!ignoreCase || collection.isNullOrEmpty()) {
                    return collection
                }

                return (collection as Collection<String?>).map { it?.uppercase() }
            }
        }
    }

    companion object {
        val PLACEHOLDER = Any()
    }
}
