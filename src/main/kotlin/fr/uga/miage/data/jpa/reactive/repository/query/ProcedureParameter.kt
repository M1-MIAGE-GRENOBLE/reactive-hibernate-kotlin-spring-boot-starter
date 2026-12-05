package fr.uga.miage.data.jpa.reactive.repository.query

import jakarta.persistence.ParameterMode
import org.springframework.lang.Nullable
import java.util.Objects

class ProcedureParameter internal constructor(
    @param:Nullable val name: String?,
    val mode: ParameterMode?,
    val type: Class<*>?
) {
    override fun equals(o: Any?): Boolean {
        if (this === o) {
            return true
        }

        if (o !is ProcedureParameter) {
            return false
        }

        val that = o
        return name == that.name && mode == that.mode && type == that.type
    }

    override fun hashCode(): Int {
        return Objects.hash(name, mode, type)
    }

    override fun toString(): String {
        return ("ProcedureParameter{"
                + "name='"
                + name
                + '\''
                + ", mode="
                + mode
                + ", type="
                + type
                + '}')
    }
}
