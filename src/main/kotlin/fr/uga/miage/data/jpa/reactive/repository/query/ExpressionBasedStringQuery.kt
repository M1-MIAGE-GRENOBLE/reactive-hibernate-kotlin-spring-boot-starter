package fr.uga.miage.data.jpa.reactive.repository.query

import org.springframework.expression.spel.standard.SpelExpressionParser
import org.springframework.data.jpa.repository.query.JpaEntityMetadata
import org.springframework.expression.spel.support.StandardEvaluationContext
import org.springframework.expression.ParserContext
import org.springframework.util.Assert
import java.util.regex.Pattern

/**
 * @author nicomr70
 */
class ExpressionBasedStringQuery(
    query: String,
    metadata: JpaEntityMetadata<*>?,
    parser: SpelExpressionParser?,
    nativeQuery: Boolean
) : StringQuery(
    renderQueryIfExpressionOrReturnQuery(query, metadata, parser),
    nativeQuery && !containsExpression(query)
) {
    companion object {
        private const val EXPRESSION_PARAMETER = "\$1#{"
        private const val QUOTED_EXPRESSION_PARAMETER = "\$1__HASH__{"

        private val EXPRESSION_PARAMETER_QUOTING: Pattern = Pattern.compile("([:?])#\\{")
        private val EXPRESSION_PARAMETER_UNQUOTING: Pattern = Pattern.compile("([:?])__HASH__\\{")

        private const val ENTITY_NAME = "entityName"
        private val ENTITY_NAME_VARIABLE = "#" + ENTITY_NAME
        private val ENTITY_NAME_VARIABLE_EXPRESSION = "#{" + ENTITY_NAME_VARIABLE

        fun from(
            query: DeclaredQuery,
            metadata: JpaEntityMetadata<*>,
            parser: SpelExpressionParser,
            nativeQuery: Boolean
        ): ExpressionBasedStringQuery {
            return ExpressionBasedStringQuery(query.queryString, metadata, parser, nativeQuery)
        }

        private fun renderQueryIfExpressionOrReturnQuery(
            query: String, metadata: JpaEntityMetadata<*>?, parser: SpelExpressionParser?
        ): String {
            var query = query
            Assert.notNull(query, "query must not be null")
            Assert.notNull(metadata, "metadata must not be null")
            Assert.notNull(parser, "parser must not be null")

            if (!containsExpression(query)) {
                return query
            }

            val evalContext = StandardEvaluationContext()
            evalContext.setVariable(ENTITY_NAME, metadata!!.entityName)

            query = potentiallyQuoteExpressionsParameter(query)

            val expr = parser!!.parseExpression(query, ParserContext.TEMPLATE_EXPRESSION)

            val result = expr.getValue(evalContext, String::class.java) ?: return query

            return potentiallyUnquoteParameterExpressions(result)
        }

        private fun potentiallyUnquoteParameterExpressions(result: String): String {
            return EXPRESSION_PARAMETER_UNQUOTING.matcher(result).replaceAll(EXPRESSION_PARAMETER)
        }

        private fun potentiallyQuoteExpressionsParameter(query: String): String {
            return EXPRESSION_PARAMETER_QUOTING.matcher(query).replaceAll(QUOTED_EXPRESSION_PARAMETER)
        }

        private fun containsExpression(query: String): Boolean {
            return query.contains(ENTITY_NAME_VARIABLE_EXPRESSION)
        }
    }
}
