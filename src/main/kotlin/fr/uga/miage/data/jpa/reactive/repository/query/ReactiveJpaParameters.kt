package fr.uga.miage.data.jpa.reactive.repository.query

import jakarta.persistence.TemporalType
import org.springframework.core.MethodParameter
import org.springframework.data.core.TypeInformation
import org.springframework.data.jpa.repository.Temporal
import org.springframework.data.repository.query.Parameter
import org.springframework.data.repository.query.Parameters
import org.springframework.data.repository.query.ParametersSource
import java.util.Date

class ReactiveJpaParameters : Parameters<ReactiveJpaParameters, ReactiveJpaParameters.JpaParameter> {

    constructor(parametersSource: ParametersSource) : super(
        parametersSource,
        { methodParameter: MethodParameter ->
            JpaParameter(methodParameter, parametersSource.domainTypeInformation)
        }
    )

    private constructor(parameters: List<JpaParameter>) : super(parameters)

    override fun createFrom(parameters: List<JpaParameter>): ReactiveJpaParameters {
        return ReactiveJpaParameters(parameters)
    }

    fun hasLimitingParameters(): Boolean {
        return hasLimitParameter() || hasPageableParameter()
    }

    class JpaParameter(parameter: MethodParameter, domainType: TypeInformation<*>) : Parameter(parameter, domainType) {
        private val annotation: Temporal? = parameter.getParameterAnnotation(Temporal::class.java)

        private var temporalType: TemporalType? = null

        init {
            require(!(!isDateParameter() && hasTemporalParamAnnotation())) {
                Temporal::class.java.simpleName + " annotation is only allowed on Date parameter"
            }
        }

        override fun isBindable(): Boolean = super.isBindable() || this.isTemporalParameter

        val isTemporalParameter: Boolean
            get() = isDateParameter() && hasTemporalParamAnnotation()

        fun getTemporalType(): TemporalType? {
            if (temporalType == null) {
                this.temporalType = annotation?.value
            }
            return this.temporalType
        }

        val requiredTemporalType: TemporalType
            get() = getTemporalType()
                ?: throw IllegalStateException(String.format("Required temporal type not found for %s", type))

        private fun hasTemporalParamAnnotation(): Boolean = annotation != null

        private fun isDateParameter(): Boolean = type == Date::class.java
    }
}
