package fr.uga.miage.data.jpa.reactive.repository.query

import org.springframework.data.jpa.repository.QueryRewriter
import org.springframework.data.jpa.repository.QueryRewriter.IdentityQueryRewriter
import org.springframework.beans.BeanUtils

fun interface ReactiveQueryRewriterProvider {
    fun getQueryRewriter(method: ReactiveJpaQueryMethod): QueryRewriter

    companion object {
        fun simple(): ReactiveQueryRewriterProvider {
            return ReactiveQueryRewriterProvider { method ->
                val queryRewriter = method.queryRewriter
                if (queryRewriter == IdentityQueryRewriter::class.java) {
                    IdentityQueryRewriter.INSTANCE
                } else {
                    BeanUtils.instantiateClass(queryRewriter)
                }
            }
        }
    }
}
