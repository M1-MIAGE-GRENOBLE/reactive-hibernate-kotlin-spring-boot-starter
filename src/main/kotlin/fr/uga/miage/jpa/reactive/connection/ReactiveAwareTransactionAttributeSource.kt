package fr.uga.miage.jpa.reactive.connection

import org.springframework.core.KotlinDetector
import org.springframework.core.ReactiveAdapterRegistry
import org.springframework.transaction.interceptor.RuleBasedTransactionAttribute
import org.springframework.transaction.interceptor.TransactionAttribute
import org.springframework.transaction.interceptor.TransactionAttributeSource
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * Choisit automatiquement le gestionnaire de transaction d'un `@Transactional` qui n'en précise pas :
 * - méthode réactive (`Mono`, `Flux`, tout type connu du [ReactiveAdapterRegistry], `suspend fun`) -> [reactiveManager]
 * - sinon -> [blockingManager]
 *
 * Un qualifier explicite (`@Transactional("monManager")`) reste prioritaire.
 *
 * Le choix ne peut pas se faire dans un `TransactionManager` "proxy" : Spring décide du mode (réactif ou non)
 * d'après le type du manager, une fois celui-ci résolu. On agit donc en amont, sur l'attribut transactionnel.
 *
 * @author nicomr70
 */
class ReactiveAwareTransactionAttributeSource(
    private val delegate: TransactionAttributeSource,
    private val blockingManager: String = DEFAULT_BLOCKING_MANAGER,
    private val reactiveManager: String = DEFAULT_REACTIVE_MANAGER
) : TransactionAttributeSource {

    private data class Key(val method: Method, val targetClass: Class<*>?)

    // ConcurrentHashMap n'accepte pas null : on stocke un Optional-like via un marqueur
    private val cache = ConcurrentHashMap<Key, Any>()

    override fun isCandidateClass(targetClass: Class<*>): Boolean = delegate.isCandidateClass(targetClass)

    override fun hasTransactionAttribute(method: Method, targetClass: Class<*>?): Boolean =
        delegate.hasTransactionAttribute(method, targetClass)

    override fun getTransactionAttribute(method: Method, targetClass: Class<*>?): TransactionAttribute? {
        val resolved = cache.computeIfAbsent(Key(method, targetClass)) {
            resolve(method, targetClass) ?: NONE
        }
        return resolved as? TransactionAttribute
    }

    private fun resolve(method: Method, targetClass: Class<*>?): TransactionAttribute? {
        val attribute = delegate.getTransactionAttribute(method, targetClass) ?: return null
        if (!attribute.qualifier.isNullOrEmpty()) return attribute
        // On ne sait copier (propagation, timeout, règles de rollback...) que les attributs standards de Spring.
        if (attribute !is RuleBasedTransactionAttribute) return attribute

        return RuleBasedTransactionAttribute(attribute).apply {
            qualifier = if (isReactive(method)) reactiveManager else blockingManager
        }
    }

    private fun isReactive(method: Method): Boolean =
        KotlinDetector.isSuspendingFunction(method) ||
            ReactiveAdapterRegistry.getSharedInstance().getAdapter(method.returnType) != null

    companion object {
        const val DEFAULT_BLOCKING_MANAGER = "transactionManager"
        const val DEFAULT_REACTIVE_MANAGER = "reactiveTransactionManager"
        private val NONE = Any()
    }
}
