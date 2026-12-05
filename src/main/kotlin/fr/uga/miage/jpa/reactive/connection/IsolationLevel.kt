package fr.uga.miage.jpa.reactive.connection

class IsolationLevel private constructor(private val sql: String) : TransactionDefinition {

    override fun <T> getAttribute(option: Option<T>): T? {
        if (option == TransactionDefinition.ISOLATION_LEVEL) {
            return option.cast(this)
        }
        return null
    }

    fun asSql(): String = sql

    override fun toString(): String = "IsolationLevel{sql='$sql'}"

    companion object {
        private val CONSTANTS: ConstantPool<IsolationLevel> = object : ConstantPool<IsolationLevel>() {
            override fun createConstant(name: String, sensitive: Boolean): IsolationLevel = IsolationLevel(name)
        }

        val READ_COMMITTED: IsolationLevel = valueOf("READ COMMITTED")

        val READ_UNCOMMITTED: IsolationLevel = valueOf("READ UNCOMMITTED")

        val REPEATABLE_READ: IsolationLevel = valueOf("REPEATABLE READ")

        val SERIALIZABLE: IsolationLevel = valueOf("SERIALIZABLE")

        fun valueOf(sql: String): IsolationLevel = CONSTANTS.valueOf(sql, false)
    }
}
