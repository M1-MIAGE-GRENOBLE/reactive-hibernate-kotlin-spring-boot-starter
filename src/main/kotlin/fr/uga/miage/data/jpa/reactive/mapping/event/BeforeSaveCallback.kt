package fr.uga.miage.data.jpa.reactive.mapping.event

import org.reactivestreams.Publisher
import org.springframework.data.mapping.callback.EntityCallback

/**
 * @author nicomr70
 */
fun interface BeforeSaveCallback<T: Any> : EntityCallback<T> {
    fun onBeforeConvert(entity: T): Publisher<T>
}
