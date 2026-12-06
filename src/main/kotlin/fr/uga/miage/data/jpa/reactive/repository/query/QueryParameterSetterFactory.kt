package fr.uga.miage.data.jpa.reactive.repository.query

import java.util.Optional
import org.springframework.data.expression.ValueEvaluationContextProvider
import org.springframework.data.repository.query.Parameters
import org.springframework.data.repository.query.ValueExpressionDelegate
import org.springframework.util.Assert

/**
 * @author nicomr70
 */
abstract class QueryParameterSetterFactory {

    abstract fun create(binding: ParameterBinding, declaredQuery: DeclaredQuery): QueryParameterSetter?

    private class ExpressionBasedQueryParameterSetterFactory(
        valueExpressionDelegate: ValueExpressionDelegate,
        parameters: Parameters<*, *>
    ) : QueryParameterSetterFactory() {
        private val evaluationContextProvider: ValueEvaluationContextProvider =
            valueExpressionDelegate.createValueContextProvider(parameters)

        override fun create(binding: ParameterBinding, declaredQuery: DeclaredQuery): QueryParameterSetter? {
            val origin = binding.origin
            if (origin !is ParameterBinding.Expression) {
                return null
            }

            return createSetter(SpELParameterValueEvaluator(evaluationContextProvider, origin.expression), binding, null)
        }
    }

    private class BasicQueryParameterSetterFactory(private val parameters: ReactiveJpaParameters) :
        QueryParameterSetterFactory() {

        override fun create(binding: ParameterBinding, declaredQuery: DeclaredQuery): QueryParameterSetter? {
            val origin = binding.origin
            if (origin !is ParameterBinding.MethodInvocationArgument) {
                return QueryParameterSetter.NOOP
            }

            val identifier = origin.identifier

            val parameter: ReactiveJpaParameters.JpaParameter? = if (declaredQuery.hasNamedParameter()) {
                findParameterForBinding(parameters, identifier.name)
            } else {
                findParameterForBinding(parameters, identifier.position - 1)
            }

            return if (parameter == null) {
                QueryParameterSetter.NOOP
            } else {
                createSetter(BasicParameterValueEvaluator(parameter), binding, parameter)
            }
        }
    }

    private class CriteriaQueryParameterSetterFactory(
        private val parameters: ReactiveJpaParameters,
        private val parameterMetadata: List<ParameterMetadataProvider.ParameterMetadata<*>>
    ) : QueryParameterSetterFactory() {

        override fun create(binding: ParameterBinding, declaredQuery: DeclaredQuery): QueryParameterSetter? {
            val parameterIndex = binding.requiredPosition - 1

            Assert.isTrue(parameterIndex < parameterMetadata.size) {
                String.format(
                    "At least %s parameter(s) provided but only %s parameter(s) present in query",
                    binding.requiredPosition,
                    parameterMetadata.size
                )
            }

            val metadata = parameterMetadata[parameterIndex]

            if (metadata.isNullParameter) {
                return QueryParameterSetter.NOOP
            }

            val parameter = parameters.getBindableParameter(parameterIndex)
            val temporalType = if (parameter.isTemporalParameter) parameter.requiredTemporalType else null

            return QueryParameterSetter.NamedOrIndexedQueryParameterSetter(
                object : ParameterValueEvaluator {
                    private val delegate = BasicParameterValueEvaluator(parameter)

                    // applique les jokers (`like`) / la conversion de collection propres au mot-clé de la requête dérivée
                    override fun evaluate(accessor: ReactiveJpaParametersParameterAccessor) =
                        delegate.evaluate(accessor).map { Optional.ofNullable(metadata.prepare(it.orElse(null))) }
                },
                binding,
                metadata.expression,
                temporalType
            )
        }
    }

    internal class ParameterImpl<T>(
        private val identifier: ParameterBinding.BindingIdentifier,
        private val parameterType: Class<T>
    ) : jakarta.persistence.Parameter<T> {

        override fun getName(): String? = if (identifier.hasName()) identifier.name else null

        override fun getPosition(): Int? = if (identifier.hasPosition()) identifier.position else null

        override fun getParameterType(): Class<T> = parameterType

        companion object {
            @Suppress("UNCHECKED_CAST")
            fun of(
                parameter: ReactiveJpaParameters.JpaParameter?,
                binding: ParameterBinding
            ): jakarta.persistence.Parameter<*> {
                val type: Class<Any> = (if (parameter == null) Any::class.java else parameter.type) as Class<Any>

                return ParameterImpl(binding.identifier, type)
            }
        }
    }

    companion object {
        fun basic(parameters: ReactiveJpaParameters): QueryParameterSetterFactory =
            BasicQueryParameterSetterFactory(parameters)

        fun forCriteriaQuery(
            parameters: ReactiveJpaParameters,
            metadata: List<ParameterMetadataProvider.ParameterMetadata<*>>
        ): QueryParameterSetterFactory = CriteriaQueryParameterSetterFactory(parameters, metadata)

        fun parsing(
            valueExpressionDelegate: ValueExpressionDelegate,
            parameters: Parameters<*, *>
        ): QueryParameterSetterFactory = ExpressionBasedQueryParameterSetterFactory(valueExpressionDelegate, parameters)

        private fun createSetter(
            valueEvaluator: ParameterValueEvaluator,
            binding: ParameterBinding,
            parameter: ReactiveJpaParameters.JpaParameter?
        ): QueryParameterSetter {
            val temporalType =
                if (parameter != null && parameter.isTemporalParameter) parameter.requiredTemporalType else null

            return QueryParameterSetter.NamedOrIndexedQueryParameterSetter(
                valueEvaluator,
                binding,
                ParameterImpl.of(parameter, binding),
                temporalType
            )
        }

        fun findParameterForBinding(
            parameters: Parameters<ReactiveJpaParameters, ReactiveJpaParameters.JpaParameter>,
            name: String
        ): ReactiveJpaParameters.JpaParameter? {
            val bindableParameters = parameters.bindableParameters

            for (bindableParameter in bindableParameters) {
                if (name == getRequiredName(bindableParameter)) {
                    return bindableParameter
                }
            }

            return null
        }

        private fun getRequiredName(p: ReactiveJpaParameters.JpaParameter): String {
            return p.name.orElseThrow { IllegalStateException(ParameterBinder.PARAMETER_NEEDS_TO_BE_NAMED) }
        }

        fun findParameterForBinding(
            parameters: Parameters<ReactiveJpaParameters, ReactiveJpaParameters.JpaParameter>,
            parameterIndex: Int
        ): ReactiveJpaParameters.JpaParameter {
            val bindableParameters = parameters.bindableParameters

            Assert.isTrue(parameterIndex < bindableParameters.numberOfParameters) {
                String.format(
                    "At least %s parameter(s) provided but only %s parameter(s) present in query",
                    parameterIndex + 1,
                    bindableParameters.numberOfParameters
                )
            }

            return bindableParameters.getParameter(parameterIndex)
        }
    }
}
