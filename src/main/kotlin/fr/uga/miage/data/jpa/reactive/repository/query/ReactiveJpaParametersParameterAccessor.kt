package fr.uga.miage.data.jpa.reactive.repository.query

import org.hibernate.reactive.stage.Stage
import org.springframework.data.core.ReactiveWrappers
import org.springframework.data.repository.query.Parameter
import org.springframework.data.repository.query.Parameters
import org.springframework.data.repository.query.ParametersParameterAccessor
import org.springframework.data.repository.util.ReactiveWrapperConverters
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/**
 * @author nicomr70
 */
class ReactiveJpaParametersParameterAccessor(
    private val method: ReactiveJpaQueryMethod?,
    parameters: Parameters<*, *>,
    values: Array<Any?>,
    val sessionFactory: Stage.SessionFactory?
) : ParametersParameterAccessor(parameters, values) {

    fun <T : Any> getValue(parameter: Parameter): T? = super.getValue<T>(parameter.index)

    public override fun getValues(): Array<Any?> = super.getValues()

    @Suppress("UNCHECKED_CAST")
    fun resolveParameters(): Mono<ReactiveJpaParametersParameterAccessor> {
        val raw = getValues()

        if (raw.none { it != null && ReactiveWrappers.supports(it.javaClass) }) {
            return Mono.just(this)
        }

        val resolved = arrayOfNulls<Any>(raw.size)
        val holder: MutableMap<Int, Optional<Any>> = ConcurrentHashMap()
        val publishers = ArrayList<Mono<*>>()

        for (i in raw.indices) {
            resolved[i] = raw[i]
            val value = resolved[i]
            if (value == null || !ReactiveWrappers.supports(value.javaClass)) {
                continue
            }

            if (ReactiveWrappers.isSingleValueType(value.javaClass)) {
                publishers.add(
                    (ReactiveWrapperConverters.toWrapper(value, Mono::class.java) as Mono<Any>)
                        .map { Optional.of(it) }
                        .defaultIfEmpty(Optional.empty())
                        .doOnNext { holder[i] = it }
                )
            } else {
                publishers.add(
                    (ReactiveWrapperConverters.toWrapper(value, Flux::class.java) as Flux<Any>)
                        .collectList()
                        .doOnNext { holder[i] = Optional.of(it) }
                )
            }
        }

        return Mono.`when`(publishers)
            .thenReturn(resolved)
            .map { vals ->
                holder.forEach { (index, v) -> vals[index] = v.orElse(null) }
                ReactiveJpaParametersParameterAccessor(method, getParameters(), vals, sessionFactory)
            }
    }

    val bindableParameters: Parameters<*, *>
        get() = getParameters().bindableParameters
}
