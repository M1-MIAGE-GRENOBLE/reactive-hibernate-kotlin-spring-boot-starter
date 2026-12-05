package fr.uga.miage.data.jpa.reactive.repository.query

import org.hibernate.reactive.stage.Stage

interface ReactiveJpaQueryExtractor {
    fun extractQueryString(query: Stage.AbstractQuery): String?

    fun canExtractQuery(): Boolean
}
