package fr.uga.miage.data.jpa.reactive.repository.support

import org.springframework.data.jpa.repository.support.CrudMethodMetadata
import reactor.core.publisher.Mono
import reactor.util.context.Context

/**
 * @author Bao.Ngo
 */
object CrudMethodMetadataContextHolder {
    private val KEY: Any = CrudMethodMetadataContextHolder::class.java

    fun currentCrudMethodMetadata(): Mono<CrudMethodMetadata> {
        return Mono.deferContextual { c ->
            if (c.hasKey(KEY)) {
                c.get<Mono<CrudMethodMetadata>>(KEY)
            } else {
                Mono.error(IllegalStateException("CrudMethodMetadata may not be correctly setup"))
            }
        }
    }

    fun set(metadata: Mono<CrudMethodMetadata>): Context = Context.of(KEY, metadata)
}
