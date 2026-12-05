package fr.uga.miage.data.jpa.reactive.repository.query

import fr.uga.miage.data.jpa.reactive.repository.query.QueryUtils.toExpressionRecursively
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.Expression
import jakarta.persistence.criteria.Path
import jakarta.persistence.criteria.Predicate
import jakarta.persistence.criteria.Root
import org.springframework.data.core.PropertyPath
import org.springframework.data.jpa.repository.query.EscapeCharacter
import org.springframework.data.repository.query.parser.Part
import org.springframework.data.repository.query.parser.Part.IgnoreCaseType
import org.springframework.util.Assert

@Suppress("UNCHECKED_CAST")
class PredicateBuilder(
    private val provider: ParameterMetadataProvider,
    private val builder: CriteriaBuilder,
    private val part: Part,
    private val root: Root<*>,
    private val escape: EscapeCharacter
) {

    fun build(): Predicate {
        val property: PropertyPath = part.property
        val type = part.type

        return when (type) {
            Part.Type.BETWEEN -> {
                val first = provider.next<Comparable<Any>>(part)
                val second = provider.next<Comparable<Any>>(part)
                builder.between(getComparablePath(root, part), first.expression, second.expression)
            }

            Part.Type.AFTER, Part.Type.GREATER_THAN ->
                builder.greaterThan(getComparablePath(root, part), nextComparable())

            Part.Type.GREATER_THAN_EQUAL ->
                builder.greaterThanOrEqualTo(getComparablePath(root, part), nextComparable())

            Part.Type.BEFORE, Part.Type.LESS_THAN ->
                builder.lessThan(getComparablePath(root, part), nextComparable())

            Part.Type.LESS_THAN_EQUAL ->
                builder.lessThanOrEqualTo(getComparablePath(root, part), nextComparable())

            Part.Type.IS_NULL -> getTypedPath<Any>(root, part).isNull()

            Part.Type.IS_NOT_NULL -> getTypedPath<Any>(root, part).isNotNull()

            Part.Type.NOT_IN -> upperIfIgnoreCase(getTypedPath<Any>(root, part))
                .`in`(nextCollection())
                .not()

            Part.Type.IN -> upperIfIgnoreCase(getTypedPath<Any>(root, part)).`in`(nextCollection())

            Part.Type.STARTING_WITH, Part.Type.ENDING_WITH, Part.Type.CONTAINING, Part.Type.NOT_CONTAINING -> {
                if (property.leafProperty.isCollection) {
                    val propertyExpression = traversePath<Collection<Any>>(root, property)
                    val parameterExpression = provider.next<Any>(part).expression

                    // Can't just call .not() in case of negation as EclipseLink chokes on that.
                    if (type == Part.Type.NOT_CONTAINING) {
                        builder.isNotMember(parameterExpression, propertyExpression)
                    } else {
                        builder.isMember(parameterExpression, propertyExpression)
                    }
                } else {
                    like(type)
                }
            }

            Part.Type.LIKE, Part.Type.NOT_LIKE -> like(type)

            Part.Type.TRUE -> builder.isTrue(getTypedPath<Boolean>(root, part))

            Part.Type.FALSE -> builder.isFalse(getTypedPath<Boolean>(root, part))

            Part.Type.SIMPLE_PROPERTY -> {
                val expression = provider.next<Any>(part)
                val path = getTypedPath<Any>(root, part)
                if (expression.isNullParameter) {
                    path.isNull()
                } else {
                    builder.equal(upperIfIgnoreCase(path), upperIfIgnoreCase(expression.expression))
                }
            }

            Part.Type.NEGATING_SIMPLE_PROPERTY -> builder.notEqual(
                upperIfIgnoreCase(getTypedPath<Any>(root, part)),
                upperIfIgnoreCase(provider.next<Any>(part).expression)
            )

            Part.Type.IS_EMPTY, Part.Type.IS_NOT_EMPTY -> {
                require(property.leafProperty.isCollection) {
                    "IsEmpty / IsNotEmpty can only be used on collection properties"
                }

                val collectionPath = traversePath<Collection<Any>>(root, property)
                if (type == Part.Type.IS_NOT_EMPTY) builder.isNotEmpty(collectionPath) else builder.isEmpty(collectionPath)
            }

            else -> throw IllegalArgumentException("Unsupported keyword $type")
        }
    }

    private fun like(type: Part.Type): Predicate {
        val stringPath = getTypedPath<String>(root, part)
        val propertyExpression = upperIfIgnoreCase(stringPath)
        val parameterExpression =
            upperIfIgnoreCase(provider.next(part, String::class.java).expression as Expression<String>)
        val like = builder.like(propertyExpression, parameterExpression, escape.escapeCharacter)
        return if (type == Part.Type.NOT_LIKE || type == Part.Type.NOT_CONTAINING) like.not() else like
    }

    private fun nextComparable(): Expression<Comparable<Any>> =
        provider.next(part, Comparable::class.java).expression as Expression<Comparable<Any>>

    private fun nextCollection(): Expression<Collection<*>> =
        provider.next(part, Collection::class.java).expression as Expression<Collection<*>>

    private fun upperIfIgnoreCase(expression: Expression<out Any>): Expression<Any> {
        return when (part.shouldIgnoreCase()) {
            IgnoreCaseType.ALWAYS -> {
                Assert.state(canUpperCase(expression)) {
                    "Unable to ignore case of ${expression.javaType.name} types, the property '${part.property.segment}' must reference a String"
                }
                builder.upper(expression as Expression<String>) as Expression<Any>
            }

            IgnoreCaseType.WHEN_POSSIBLE ->
                if (canUpperCase(expression)) builder.upper(expression as Expression<String>) as Expression<Any>
                else expression as Expression<Any>

            else -> expression as Expression<Any>
        }
    }

    @JvmName("upperIfIgnoreCaseString")
    private fun upperIfIgnoreCase(expression: Expression<String>): Expression<String> =
        upperIfIgnoreCase(expression as Expression<out Any>) as Expression<String>

    private fun canUpperCase(expression: Expression<*>): Boolean = String::class.java == expression.javaType

    private fun getComparablePath(root: Root<*>, part: Part): Expression<Comparable<Any>> =
        getTypedPath(root, part)

    private fun <T> getTypedPath(root: Root<*>, part: Part): Expression<T> =
        toExpressionRecursively<T>(root, part.property)

    private fun <T> traversePath(root: Path<*>, path: PropertyPath): Expression<T> {
        val result: Path<Any> = root.get(path.segment)
        return (if (path.hasNext()) traversePath<Any>(result, path.next()!!) else result) as Expression<T>
    }
}
