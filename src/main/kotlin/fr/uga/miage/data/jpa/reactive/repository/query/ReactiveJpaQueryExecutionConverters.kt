package fr.uga.miage.data.jpa.reactive.repository.query

import reactor.core.publisher.Mono
import reactor.core.publisher.Flux
import org.springframework.data.core.NullableWrapperConverters
import java.util.HashMap
import java.util.HashSet
import org.springframework.data.repository.util.QueryExecutionConverters.ExecutionAdapter
import org.springframework.util.ConcurrentReferenceHashMap
import org.springframework.core.convert.support.GenericConversionService
import io.smallrye.mutiny.Uni
import org.springframework.core.convert.converter.GenericConverter
import org.springframework.core.convert.converter.GenericConverter.ConvertiblePair
import io.smallrye.mutiny.Multi
import org.springframework.data.repository.util.QueryExecutionConverters
import org.springframework.core.convert.TypeDescriptor
import org.springframework.data.core.TypeInformation
import org.springframework.lang.Nullable
import org.springframework.util.Assert
import org.springframework.util.ObjectUtils
import java.util.function.Function
import java.util.stream.Stream

/**
 * @author nicomr70
 */
object ReactiveJpaQueryExecutionConverters {
    private val WRAPPER_TYPES: MutableSet<WrapperType> = HashSet<WrapperType>()
    private val UN_WRAPPER_TYPES: MutableSet<WrapperType?> = HashSet<WrapperType?>()
    private val UNWRAPPERS: MutableSet<Function<Any?, Any?>?> = HashSet<Function<Any?, Any?>?>()
    private val ALLOWED_PAGEABLE_TYPES: MutableSet<Class<*>?> = HashSet<Class<*>?>()
    private val EXECUTION_ADAPTER: MutableMap<Class<*>?, ExecutionAdapter?> = HashMap<Class<*>?, ExecutionAdapter?>()
    private val supportsCache: MutableMap<Class<*>, Boolean> = ConcurrentReferenceHashMap<Class<*>, Boolean>()
    private val VOID_INFORMATION = TypeInformation.of<Void>(Void::class.java)

    val defaultConversionService: GenericConversionService = GenericConversionService()

    init {
        defaultConversionService.addConverter(ReactiveFlatteningConverter())
        WRAPPER_TYPES.add(WrapperType.Companion.singleValue(Mono::class.java))
        WRAPPER_TYPES.add(WrapperType.Companion.singleValue(Uni::class.java))

        //
        // WRAPPER_TYPES.add(QueryExecutionConverters.WrapperType.singleValue(CompletableFuture.class));
        UN_WRAPPER_TYPES.add(WrapperType.Companion.multiValue(Flux::class.java))
        UN_WRAPPER_TYPES.add(WrapperType.Companion.multiValue(Uni::class.java))

        //
        // UNWRAPPER_TYPES.add(QueryExecutionConverters.WrapperType.singleValue(CompletableFuture.class));

        //    ALLOWED_PAGEABLE_TYPES.add(Slice.class);
        //    ALLOWED_PAGEABLE_TYPES.add(Page.class);
        //    ALLOWED_PAGEABLE_TYPES.add(List.class);
        //    ALLOWED_PAGEABLE_TYPES.add(Window.class);

        //
        // WRAPPER_TYPES.add(QueryExecutionConverters.NullableWrapperToCompletableFutureConverter.getWrapperType());

        //    UNWRAPPERS.addAll(CustomCollections.getUnwrappers());

        //
        // CustomCollections.getCustomTypes().stream().map(QueryExecutionConverters.WrapperType::multiValue).forEach(WRAPPER_TYPES::add);

        //    ALLOWED_PAGEABLE_TYPES.addAll(CustomCollections.getPaginationReturnTypes());
    }

    fun supports(type: Class<*>?): Boolean {
        Assert.notNull(type, "Type must not be null")

        return supportsCache.computeIfAbsent(
            type!!
        ) { key: Class<*>? ->
            for (candidate in WRAPPER_TYPES) {
                if (candidate.getType().isAssignableFrom(key)) {
                    return@computeIfAbsent true
                }
            }
            NullableWrapperConverters.supports(type)
        }
    }

    fun isSingleValue(type: Class<*>): Boolean {
        //    if (NullableWrapperConverters.supports(type)) {
        //      return NullableWrapperConverters.isSingleValue(type);
        //    }

        for (candidate in WRAPPER_TYPES) {
            if (candidate.getType().isAssignableFrom(type)) {
                return candidate.isSingleValue
            }
        }

        return false
    }

    class WrapperType private constructor(private val type: Class<*>, val cardinality: Cardinality) {
        fun getType(): Class<*> {
            return this.type
        }

        override fun equals(@Nullable o: Any?): Boolean {
            if (this === o) {
                return true
            }

            if (o !is WrapperType) {
                return false
            }

            if (!ObjectUtils.nullSafeEquals(type, o.type)) {
                return false
            }

            return cardinality == o.cardinality
        }

        override fun hashCode(): Int {
            var result = ObjectUtils.nullSafeHashCode(type)
            result = 31 * result + ObjectUtils.nullSafeHashCode(cardinality)
            return result
        }

        override fun toString(): String {
            return ("QueryExecutionConverters.WrapperType(type="
                    + this.getType()
                    + ", cardinality="
                    + this.cardinality
                    + ")")
        }

        enum class Cardinality {
            NONE,
            SINGLE,
            MULTI
        }

        val isSingleValue: Boolean
            get() = cardinality == Cardinality.SINGLE

        companion object {
            fun singleValue(type: Class<*>): WrapperType {
                return WrapperType(type, Cardinality.SINGLE)
            }

            fun multiValue(type: Class<*>): WrapperType {
                return WrapperType(type, Cardinality.MULTI)
            }

            fun noValue(type: Class<*>): WrapperType {
                return WrapperType(type, Cardinality.NONE)
            }
        }
    }

    internal class ReactiveFlatteningConverter : GenericConverter {
        override fun getConvertibleTypes(): MutableSet<ConvertiblePair> {
            return mutableSetOf( /*new ConvertiblePair(Mono.class, Mono.class), */
                ConvertiblePair(
                    Flux::class.java, Flux::class.java
                ),  /*new ConvertiblePair(Uni.class, Uni.class), */
                ConvertiblePair(
                    Multi::class.java, Multi::class.java
                )
            )
        }

        override fun convert(source: Any?, sourceType: TypeDescriptor, targetType: TypeDescriptor): Any? {
            if (source is Flux<*>) {
                return source.flatMap<Any> { o: Any? ->
                    if (o is Iterable<*>) {
                        return@flatMap Flux.fromIterable(o as Iterable<Any>)
                    }
                    if (o is Stream<*>) {
                        return@flatMap Flux.fromStream(o)
                    }
                    Mono.just<Any>(o!!)
                }
            }

            if (source is Multi<*>) {
                return source.flatMap<Any?> { o: Any? ->
                    if (o is Iterable<*>) {
                        return@flatMap Multi.createFrom().iterable(o)
                    }
                    if (o is Stream<*>) {
                        return@flatMap Multi.createFrom().items(o)
                    }
                    Multi.createFrom().items<Any?>(o)
                }
            }

            return source
        }
    } //  static class UniFlatteningConverter extends ReactiveFlatteningConverter<Uni> {
    //
    //  }
}
