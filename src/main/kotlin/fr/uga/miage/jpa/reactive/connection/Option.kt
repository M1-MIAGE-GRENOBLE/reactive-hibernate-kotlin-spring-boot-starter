package fr.uga.miage.jpa.reactive.connection

import java.util.Objects

class Option<T> private constructor(private val name: String, private val sensitive: Boolean) {

    @Suppress("UNCHECKED_CAST")
    fun cast(obj: Any?): T? = obj as T?

    fun name(): String = name

    fun sensitive(): Boolean = sensitive

    override fun toString(): String = "Option{name='$name', sensitive=$sensitive}"

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || javaClass != other.javaClass) return false
        val option = other as Option<*>
        return sensitive == option.sensitive && name == option.name
    }

    override fun hashCode(): Int = Objects.hash(name, sensitive)

    companion object {
        private val CONSTANTS: ConstantPool<Option<*>> = object : ConstantPool<Option<*>>() {
            override fun createConstant(name: String, sensitive: Boolean): Option<*> = Option<Any?>(name, sensitive)
        }

        @Suppress("UNCHECKED_CAST")
        fun <T> sensitiveValueOf(name: String): Option<T> = CONSTANTS.valueOf(name, true) as Option<T>

        @Suppress("UNCHECKED_CAST")
        fun <T> valueOf(name: String): Option<T> = CONSTANTS.valueOf(name, false) as Option<T>
    }
}
