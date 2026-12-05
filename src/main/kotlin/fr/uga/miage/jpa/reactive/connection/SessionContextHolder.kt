package fr.uga.miage.jpa.reactive.connection

import org.hibernate.reactive.stage.Stage
import reactor.core.publisher.Mono
import reactor.util.context.Context

/**
 * @author nicomr70
 */
object SessionContextHolder {
    private val KEY: Any = SessionContextHolder::class.java

    @JvmStatic
    fun currentSession(): Mono<Stage.Session> {
        return Mono.deferContextual { c ->
            if (c.hasKey(KEY)) {
                c.get<Mono<Stage.Session>>(KEY)
            } else {
                Mono.error(IllegalStateException("Session may not be correctly setup"))
            }
        }
    }

    fun set(session: Mono<Stage.Session>): Context = Context.of(KEY, session)
}
