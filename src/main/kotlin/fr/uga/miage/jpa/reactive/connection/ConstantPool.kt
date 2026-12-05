package fr.uga.miage.jpa.reactive.connection

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap

abstract class ConstantPool<T : Any> {
    private val constants: ConcurrentMap<String, T> = ConcurrentHashMap()

    override fun toString(): String = "ConstantPool{constants=$constants}"

    abstract fun createConstant(name: String, sensitive: Boolean): T

    fun valueOf(name: String, sensitive: Boolean): T =
        constants.computeIfAbsent(name) { n -> createConstant(n, sensitive) }
}
