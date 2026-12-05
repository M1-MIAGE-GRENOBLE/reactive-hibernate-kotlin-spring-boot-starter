package fr.uga.miage.data.jpa.reactive.repository.query

import org.springframework.data.core.NullableWrapperConverters
import org.springframework.data.expression.ValueExpression
import org.springframework.data.jpa.provider.PersistenceProvider
import org.springframework.data.repository.query.parser.Part
import org.springframework.util.Assert
import org.springframework.util.ObjectUtils
import org.springframework.util.StringUtils
import java.lang.IllegalStateException
import java.lang.reflect.Array
import java.util.ArrayList
import java.util.Optional

open class ParameterBinding(val identifier: BindingIdentifier, val origin: ParameterOrigin) {

    val name: String?
        get() = if (identifier.hasName()) identifier.name else null

    val requiredName: String
        get() = this.name
            ?: throw IllegalStateException(String.format("Required name for %s not available", this))

    val position: Int?
        get() = if (identifier.hasPosition()) identifier.position else null

    val requiredPosition: Int
        get() = this.position
            ?: throw IllegalStateException(String.format("Required position for %s not available", this))

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || javaClass != other.javaClass) return false

        val that = other as ParameterBinding

        if (!ObjectUtils.nullSafeEquals(identifier, that.identifier)) {
            return false
        }
        return ObjectUtils.nullSafeEquals(origin, that.origin)
    }

    override fun hashCode(): Int {
        var result = ObjectUtils.nullSafeHashCode(identifier)
        result = 31 * result + ObjectUtils.nullSafeHashCode(origin)
        return result
    }

    override fun toString(): String {
        return String.format("ParameterBinding [identifier: %s, origin: %s]", identifier, origin)
    }

    @Suppress("UNCHECKED_CAST")
    open fun prepare(valueToBind: Any?): Optional<Any> {
        if (valueToBind is Optional<*>) {
            return valueToBind as Optional<Any>
        }
        return Optional.ofNullable(valueToBind)
    }

    fun bindsTo(other: ParameterBinding): Boolean {
        if (identifier.hasName() && other.identifier.hasName()) {
            if (identifier.name == other.identifier.name) {
                return true
            }
        }

        if (identifier.hasPosition() && other.identifier.hasPosition()) {
            if (identifier.position == other.identifier.position) {
                return true
            }
        }

        return false
    }

    open fun isCompatibleWith(other: ParameterBinding): Boolean {
        return other.javaClass == javaClass && other.origin == this.origin
    }

    class InParameterBinding(identifier: BindingIdentifier, origin: ParameterOrigin) :
        ParameterBinding(identifier, origin) {
        override fun prepare(valueToBind: Any?): Optional<Any> {
            var value = valueToBind
            if (value != null && NullableWrapperConverters.supports(value.javaClass)) {
                value = NullableWrapperConverters.unwrap(value)
            }

            if (value == null || !ObjectUtils.isArray(value)) {
                return Optional.ofNullable(value)
            }

            val length = Array.getLength(value)
            val result: MutableList<Any?> = ArrayList(length)

            for (i in 0..<length) {
                result.add(Array.get(value, i))
            }

            return Optional.of(result)
        }
    }

    class LikeParameterBinding(
        identifier: BindingIdentifier,
        origin: ParameterOrigin,
        val type: Part.Type
    ) : ParameterBinding(identifier, origin) {

        init {
            Assert.isTrue(
                SUPPORTED_TYPES.contains(type),
                String.format(
                    "Type must be one of %s",
                    StringUtils.collectionToCommaDelimitedString(SUPPORTED_TYPES)
                )
            )
        }

        override fun prepare(valueToBind: Any?): Optional<Any> {
            var value = valueToBind
            if (value != null && NullableWrapperConverters.supports(value.javaClass)) {
                value = NullableWrapperConverters.unwrap(value)
            }

            val unwrapped = PersistenceProvider.unwrapTypedParameterValue(value)
                ?: return Optional.empty()

            return when (type) {
                Part.Type.STARTING_WITH -> Optional.of(String.format("%s%%", unwrapped))
                Part.Type.ENDING_WITH -> Optional.of(String.format("%%%s", unwrapped))
                Part.Type.CONTAINING -> Optional.of(String.format("%%%s%%", unwrapped))
                else -> Optional.of(unwrapped)
            }
        }

        override fun equals(other: Any?): Boolean {
            if (other !is LikeParameterBinding) {
                return false
            }
            return super.equals(other) && this.type == other.type
        }

        override fun hashCode(): Int {
            var result = super.hashCode()
            result += ObjectUtils.nullSafeHashCode(this.type)
            return result
        }

        override fun toString(): String {
            return String.format(
                "LikeBinding [identifier: %s, origin: %s, type: %s]",
                this.identifier, this.origin, this.type
            )
        }

        override fun isCompatibleWith(other: ParameterBinding): Boolean {
            if (super.isCompatibleWith(other) && other is LikeParameterBinding) {
                return this.type == other.type
            }
            return false
        }

        companion object {
            private val SUPPORTED_TYPES: List<Part.Type> = listOf(
                Part.Type.CONTAINING, Part.Type.STARTING_WITH, Part.Type.ENDING_WITH, Part.Type.LIKE
            )

            fun getLikeTypeFrom(expression: String): Part.Type {
                Assert.hasText(expression, "Expression must not be null or empty")

                if (expression.matches("%.*%".toRegex())) {
                    return Part.Type.CONTAINING
                }

                if (expression.startsWith("%")) {
                    return Part.Type.ENDING_WITH
                }

                if (expression.endsWith("%")) {
                    return Part.Type.STARTING_WITH
                }

                return Part.Type.LIKE
            }
        }
    }

    interface BindingIdentifier {
        fun hasName(): Boolean = false

        fun hasPosition(): Boolean = false

        val name: String
            get() = throw IllegalStateException("No name associated")

        val position: Int
            get() = throw IllegalStateException("No position associated")

        companion object {
            fun of(name: String): BindingIdentifier {
                Assert.hasText(name, "Name must not be empty")
                return Named(name)
            }

            fun of(position: Int): BindingIdentifier {
                Assert.isTrue(position > 0, "Index position must be greater zero")
                return Indexed(position)
            }

            fun of(name: String, position: Int): BindingIdentifier {
                Assert.hasText(name, "Name must not be empty")
                return NamedAndIndexed(name, position)
            }
        }
    }

    private data class Named(override val name: String) : BindingIdentifier {
        override fun hasName(): Boolean = true

        override fun toString(): String = this.name
    }

    private data class Indexed(override val position: Int) : BindingIdentifier {
        override fun hasPosition(): Boolean = true

        override fun toString(): String = "[" + this.position + "]"
    }

    private data class NamedAndIndexed(override val name: String, override val position: Int) : BindingIdentifier {
        override fun hasName(): Boolean = true

        override fun hasPosition(): Boolean = true

        override fun toString(): String = "[" + this.name + ", " + this.position + "]"
    }

    interface ParameterOrigin {
        val isMethodArgument: Boolean

        val isExpression: Boolean

        companion object {
            fun ofExpression(expression: ValueExpression): Expression = Expression(expression)

            fun ofParameter(name: String?, position: Int?): MethodInvocationArgument {
                val identifier: BindingIdentifier = if (!name.isNullOrEmpty() && position != null) {
                    BindingIdentifier.of(name, position)
                } else if (!name.isNullOrEmpty()) {
                    BindingIdentifier.of(name)
                } else {
                    BindingIdentifier.of(position!!)
                }

                return ofParameter(identifier)
            }

            fun ofParameter(position: Int): MethodInvocationArgument =
                ofParameter(BindingIdentifier.of(position))

            fun ofParameter(identifier: BindingIdentifier): MethodInvocationArgument =
                MethodInvocationArgument(identifier)
        }
    }

    data class Expression(val expression: ValueExpression) : ParameterOrigin {
        override val isMethodArgument: Boolean get() = false

        override val isExpression: Boolean get() = true
    }

    data class MethodInvocationArgument(val identifier: BindingIdentifier) : ParameterOrigin {
        override val isMethodArgument: Boolean get() = true

        override val isExpression: Boolean get() = false
    }
}
