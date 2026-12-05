package fr.uga.miage.data.jpa.reactive.repository.query

import org.springframework.data.repository.query.ValueExpressionDelegate

object ParameterBinderFactory {

    fun createBinder(parameters: ReactiveJpaParameters): ParameterBinder {
        val setterFactory = QueryParameterSetterFactory.basic(parameters)
        val bindings = getBindings(parameters)

        return ParameterBinder(parameters, createSetters(bindings, setterFactory))
    }

    fun createCriteriaBinder(
        parameters: ReactiveJpaParameters,
        metadata: List<ParameterMetadataProvider.ParameterMetadata<*>>
    ): ParameterBinder {
        val setterFactory = QueryParameterSetterFactory.forCriteriaQuery(parameters, metadata)
        val bindings = getBindings(parameters)

        return ParameterBinder(parameters, createSetters(bindings, setterFactory))
    }

    fun createQueryAwareBinder(
        parameters: ReactiveJpaParameters,
        query: DeclaredQuery,
        valueExpressionDelegate: ValueExpressionDelegate
    ): ParameterBinder {
        val bindings = query.parameterBindings
        val expressionSetterFactory = QueryParameterSetterFactory.parsing(valueExpressionDelegate, parameters)
        val basicSetterFactory = QueryParameterSetterFactory.basic(parameters)

        return ParameterBinder(
            parameters,
            createSetters(bindings, query, expressionSetterFactory, basicSetterFactory),
            !query.usesPaging()
        )
    }

    private fun getBindings(parameters: ReactiveJpaParameters): List<ParameterBinding> {
        val result = ArrayList<ParameterBinding>()
        var bindableParameterIndex = 0

        for (parameter in parameters) {
            if (parameter.isBindable) {
                val index = ++bindableParameterIndex
                val bindingIdentifier = parameter.name
                    .map { ParameterBinding.BindingIdentifier.of(it, index) }
                    .orElseGet { ParameterBinding.BindingIdentifier.of(index) }

                result.add(
                    ParameterBinding(bindingIdentifier, ParameterBinding.ParameterOrigin.ofParameter(bindingIdentifier))
                )
            }
        }

        return result
    }

    private fun createSetters(
        parameterBindings: List<ParameterBinding>,
        vararg factories: QueryParameterSetterFactory
    ): Iterable<QueryParameterSetter> {
        return createSetters(parameterBindings, EmptyDeclaredQuery.EMPTY_QUERY, *factories)
    }

    private fun createSetters(
        parameterBindings: List<ParameterBinding>,
        declaredQuery: DeclaredQuery,
        vararg strategies: QueryParameterSetterFactory
    ): Iterable<QueryParameterSetter> {
        return parameterBindings.map { createQueryParameterSetter(it, strategies, declaredQuery) }
    }

    private fun createQueryParameterSetter(
        binding: ParameterBinding,
        strategies: Array<out QueryParameterSetterFactory>,
        declaredQuery: DeclaredQuery
    ): QueryParameterSetter {
        for (strategy in strategies) {
            val setter = strategy.create(binding, declaredQuery)

            if (setter != null) {
                return setter
            }
        }

        return QueryParameterSetter.NOOP
    }
}
