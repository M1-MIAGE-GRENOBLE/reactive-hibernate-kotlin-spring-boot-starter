package fr.uga.miage.data.jpa.reactive.mapping.event

import org.reactivestreams.Publisher
import org.springframework.beans.factory.ObjectFactory
import org.springframework.core.Ordered
import org.springframework.data.auditing.ReactiveIsNewAwareAuditingHandler
import org.springframework.util.Assert

/**
 * @author nicomr70
 */
class ReactiveAuditingEntityCallback(
    auditingHandlerFactory: ObjectFactory<ReactiveIsNewAwareAuditingHandler>?
) : BeforeSaveCallback<Any>, Ordered {
    private val auditingHandlerFactory: ObjectFactory<ReactiveIsNewAwareAuditingHandler>

    init {
        Assert.notNull(auditingHandlerFactory, "IsNewAwareAuditingHandler must not be null")
        this.auditingHandlerFactory = auditingHandlerFactory!!
    }

    override fun onBeforeConvert(entity: Any): Publisher<Any> = auditingHandlerFactory.getObject().markAudited(entity)
    override fun getOrder(): Int  = 100
}
