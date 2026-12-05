package fr.uga.miage.jpa.reactive.connection

import org.hibernate.reactive.stage.impl.StageSessionImpl
import org.springframework.transaction.support.ResourceHolderSupport
import org.springframework.util.Assert

/**
 * @author nicomr70
 */
class ConnectionHolder @JvmOverloads constructor(
    private var currentConnection: StageSessionImpl?,
    var isTransactionActive: Boolean = false
) : ResourceHolderSupport() {
    private var savepointCounter = 0

    fun hasConnection(): Boolean {
        return (this.currentConnection != null)
    }

    var connection: StageSessionImpl
        get() {
            Assert.state(this.currentConnection != null, "Active ReactiveConnection is required")
            return this.currentConnection!!
        }
        set(connection) {
            this.currentConnection = connection
        }

    fun nextSavepoint(): String {
        this.savepointCounter++
        return SAVEPOINT_NAME_PREFIX + this.savepointCounter
    }

    override fun released() {
        super.released()
        if (!isOpen() && this.currentConnection != null) {
            this.currentConnection = null
        }
    }

    override fun clear() {
        super.clear()
        this.isTransactionActive = false
    }

    companion object {
        const val SAVEPOINT_NAME_PREFIX: String = "SAVEPOINT_"
    }
}
