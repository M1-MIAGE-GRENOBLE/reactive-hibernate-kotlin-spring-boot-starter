package fr.uga.miage.data.jpa.reactive.repository.query

import org.springframework.data.repository.query.ValueExpressionDelegate
import org.springframework.data.repository.query.ValueExpressionQueryRewriter.ParsedQuery
import java.util.function.BiFunction
import org.springframework.data.repository.query.ValueExpressionQueryRewriter
import org.springframework.data.repository.query.parser.Part
import org.springframework.util.Assert
import org.springframework.util.StringUtils
import java.lang.IllegalArgumentException
import java.lang.StringBuilder
import java.util.ArrayList
import java.util.regex.Matcher
import java.util.regex.Pattern
import kotlin.math.max

open class StringQuery(query: String, isNative: Boolean) : DeclaredQuery {
    protected val query: String
    protected val bindings: MutableList<ParameterBinding>

    final override val alias: String?
    private val constructorExpression: Boolean
    protected val containsPageableInSpel: Boolean
    private val usesJdbcStyleParameters: Boolean
    protected val isNative: Boolean
    protected val queryEnhancer: QueryEnhancer

    init {
        Assert.hasText(query, "Query must not be null or empty")

        this.isNative = isNative
        this.bindings = ArrayList()
        this.containsPageableInSpel = query.contains("#pageable")

        val queryMeta = Metadata()
        this.query = ParameterBindingParser.INSTANCE
            .parseParameterBindingsOfQueryIntoBindingsAndReturnCleanedQuery(query, this.bindings, queryMeta)

        this.usesJdbcStyleParameters = queryMeta.usesJdbcStyleParameters

        this.queryEnhancer = QueryEnhancerFactory.forQuery(this)
        this.alias = this.queryEnhancer.detectAlias()
        this.constructorExpression = this.queryEnhancer.hasConstructorExpression()
    }

    fun hasParameterBindings(): Boolean = bindings.isNotEmpty()

    val projection: String
        get() = this.queryEnhancer.projection

    override val parameterBindings: List<ParameterBinding>
        get() = bindings

    override fun deriveCountQuery(countQuery: String?, countQueryProjection: String?): DeclaredQuery {
        return DeclaredQuery.of(
            countQuery ?: this.queryEnhancer.createCountQueryFor(countQueryProjection),
            this.isNative
        )
    }

    override val queryString: String
        get() = query

    override fun hasConstructorExpression(): Boolean = constructorExpression

    override val isDefaultProjection: Boolean
        get() = this.projection.equals(alias, ignoreCase = true)

    override fun hasNamedParameter(): Boolean = bindings.any { it.identifier.hasName() }

    override fun usesPaging(): Boolean = containsPageableInSpel

    override val isNativeQuery: Boolean
        get() = isNative

    override fun usesJdbcStyleParameters(): Boolean = usesJdbcStyleParameters

    enum class ParameterBindingParser {
        INSTANCE;

        fun parseParameterBindingsOfQueryIntoBindingsAndReturnCleanedQuery(
            query: String, bindings: MutableList<ParameterBinding>, queryMeta: Metadata
        ): String {
            var greatestParameterIndex: Int = tryFindGreatestParameterIndexIn(query)
            var parametersShouldBeAccessedByIndex = greatestParameterIndex != -1

            // Prefer indexed access over named parameters if only SpEL Expression parameters are present.
            if (!parametersShouldBeAccessedByIndex && query.contains("?#{")) {
                parametersShouldBeAccessedByIndex = true
                greatestParameterIndex = 0
            }

            val spelExtractor: ParsedQuery =
                createSpelExtractor(query, parametersShouldBeAccessedByIndex, greatestParameterIndex)

            var resultingQuery = spelExtractor.queryString
            val matcher: Matcher = PARAMETER_BINDING_PATTERN.matcher(resultingQuery)

            var expressionParameterIndex = if (parametersShouldBeAccessedByIndex) greatestParameterIndex else 0
            val syntheticParameterIndex = expressionParameterIndex + spelExtractor.size()

            val parameterBindings = ParameterBindings(
                bindings,
                { checkAndRegister(it, bindings) },
                syntheticParameterIndex
            )
            var currentIndex = 0

            var usesJpaStyleParameters = false

            while (matcher.find()) {
                if (spelExtractor.isQuoted(matcher.start())) {
                    continue
                }

                val parameterIndexString: String? = matcher.group(INDEXED_PARAMETER_GROUP)
                val parameterName: String? =
                    if (parameterIndexString != null) null else matcher.group(NAMED_PARAMETER_GROUP)
                var parameterIndex: Int? = getParameterIndex(parameterIndexString)

                val match = matcher.group(0)
                if (JDBC_STYLE_PARAM.matcher(match).find()) {
                    queryMeta.usesJdbcStyleParameters = true
                }

                if (NUMBERED_STYLE_PARAM.matcher(match).find() || NAMED_STYLE_PARAM.matcher(match).find()) {
                    usesJpaStyleParameters = true
                }

                require(!(usesJpaStyleParameters && queryMeta.usesJdbcStyleParameters)) {
                    "Mixing of ? parameters and other forms like ?1 is not supported"
                }

                val typeSource: String? = matcher.group(COMPARISION_TYPE_GROUP)
                Assert.isTrue(
                    parameterIndexString != null || parameterName != null
                ) { String.format("We need either a name or an index; Offending query string: %s", query) }
                val expression = spelExtractor.getParameter((parameterName ?: parameterIndexString)!!)

                expressionParameterIndex++
                if ("" == parameterIndexString) {
                    parameterIndex = expressionParameterIndex
                }

                val queryParameter: ParameterBinding.BindingIdentifier = if (parameterIndex != null) {
                    ParameterBinding.BindingIdentifier.of(parameterIndex)
                } else {
                    ParameterBinding.BindingIdentifier.of(parameterName!!)
                }
                val origin: ParameterBinding.ParameterOrigin = if (expression == null) {
                    ParameterBinding.ParameterOrigin.ofParameter(parameterName, parameterIndex)
                } else {
                    ParameterBinding.ParameterOrigin.ofExpression(expression)
                }

                val bindingFactory: (ParameterBinding.BindingIdentifier) -> ParameterBinding =
                    when (ParameterBindingType.of(typeSource)) {
                        ParameterBindingType.LIKE -> {
                            val likeType: Part.Type =
                                ParameterBinding.LikeParameterBinding.getLikeTypeFrom(matcher.group(2));
                            { identifier -> ParameterBinding.LikeParameterBinding(identifier, origin, likeType) }
                        }

                        ParameterBindingType.IN -> { identifier -> ParameterBinding.InParameterBinding(identifier, origin) }

                        ParameterBindingType.AS_IS -> { identifier -> ParameterBinding(identifier, origin) }
                    }

                val targetBinding: ParameterBinding.BindingIdentifier = if (origin.isExpression) {
                    parameterBindings.register(bindingFactory(queryParameter))
                    queryParameter
                } else {
                    parameterBindings.register(queryParameter, origin, bindingFactory)
                }

                val replacement: String = if (targetBinding.hasName()) {
                    ":" + targetBinding.name
                } else if (!usesJpaStyleParameters && queryMeta.usesJdbcStyleParameters) {
                    "?"
                } else {
                    "?" + targetBinding.position
                }
                val substring = matcher.group(2)

                val index = resultingQuery.indexOf(substring, currentIndex)
                val result: String
                if (index < 0) {
                    result = resultingQuery
                } else {
                    currentIndex = index + replacement.length
                    result = (resultingQuery.substring(0, index)
                            + replacement
                            + resultingQuery.substring(index + substring.length))
                }

                resultingQuery = result
            }

            return resultingQuery
        }

        private enum class ParameterBindingType(val keyword: String?) {
            // Trailing whitespace is intentional to reflect that the keywords must be used with at least
            // one whitespace character, while = does not.
            LIKE("like "),
            IN("in "),
            AS_IS(null);

            companion object {
                fun of(typeSource: String?): ParameterBindingType {
                    if (!StringUtils.hasText(typeSource)) {
                        return AS_IS
                    }

                    for (type in entries) {
                        if (type.name.equals(typeSource!!.trim { it <= ' ' }, ignoreCase = true)) {
                            return type
                        }
                    }

                    throw IllegalArgumentException(
                        String.format("Unsupported parameter binding type %s", typeSource)
                    )
                }
            }
        }

        companion object {
            private const val EXPRESSION_PARAMETER_PREFIX = "__\$synthetic\$__"
            const val POSITIONAL_OR_INDEXED_PARAMETER: String = "\\?(\\d*+(?![#\\w]))"

            private val PARAMETER_BINDING_BY_INDEX: Pattern = Pattern.compile(POSITIONAL_OR_INDEXED_PARAMETER)
            private val PARAMETER_BINDING_PATTERN: Pattern
            private val JDBC_STYLE_PARAM: Pattern = Pattern.compile("(?!\\\\)\\?(?!\\d)") // no \ and [no digit]
            private val NUMBERED_STYLE_PARAM: Pattern = Pattern.compile("(?!\\\\)\\?\\d") // no \ and [digit]
            private val NAMED_STYLE_PARAM: Pattern = Pattern.compile("(?!\\\\):\\w+") // no \ and :[text]

            private const val MESSAGE =
                "Already found parameter binding with same index / parameter name but differing binding type; " +
                        "Already have: %s, found %s; If you bind a parameter multiple times make sure they use the same binding"
            private const val INDEXED_PARAMETER_GROUP = 4
            private const val NAMED_PARAMETER_GROUP = 6
            private const val COMPARISION_TYPE_GROUP = 1

            init {
                val keywords: MutableList<String> = ArrayList()

                for (type in ParameterBindingType.entries) {
                    type.keyword?.let { keywords.add(it) }
                }

                val builder = StringBuilder()
                builder.append("(")
                builder.append(StringUtils.collectionToDelimitedString(keywords, "|")) // keywords
                builder.append(")?")
                builder.append("(?: )?") // some whitespace
                builder.append("\\(?") // optional braces around parameters
                builder.append("(")
                builder.append("%?($POSITIONAL_OR_INDEXED_PARAMETER)%?") // position parameter and parameter index
                builder.append("|") // or

                // named parameter and the parameter name
                builder.append("%?(" + QueryUtils.COLON_NO_DOUBLE_COLON + QueryUtils.IDENTIFIER_GROUP + ")%?")

                builder.append(")")
                builder.append("\\)?") // optional braces around parameters

                PARAMETER_BINDING_PATTERN = Pattern.compile(builder.toString(), Pattern.CASE_INSENSITIVE)
            }

            private fun createSpelExtractor(
                queryWithSpel: String,
                parametersShouldBeAccessedByIndex: Boolean,
                greatestParameterIndex: Int
            ): ParsedQuery {
                // If parameters need to be bound by index, we bind the synthetic expression parameters starting
                // from position of the greatest discovered index parameter in order to not mix-up with the
                // actual parameter indices.
                val expressionParameterIndex = if (parametersShouldBeAccessedByIndex) greatestParameterIndex else 0

                val indexToParameterName: BiFunction<Int, String, String> =
                    if (parametersShouldBeAccessedByIndex)
                        BiFunction { index, _ -> (index + expressionParameterIndex + 1).toString() }
                    else
                        BiFunction { index, _ -> EXPRESSION_PARAMETER_PREFIX + (index + 1) }

                val fixedPrefix = if (parametersShouldBeAccessedByIndex) "?" else ":"

                val parameterNameToReplacement: BiFunction<String, String, String> =
                    BiFunction { _, name -> fixedPrefix + name }

                return ValueExpressionQueryRewriter.of(
                    ValueExpressionDelegate.create(), indexToParameterName, parameterNameToReplacement
                ).parse(queryWithSpel)
            }

            private fun getParameterIndex(parameterIndexString: String?): Int? {
                if (parameterIndexString.isNullOrEmpty()) {
                    return null
                }
                return parameterIndexString.toInt()
            }

            private fun tryFindGreatestParameterIndexIn(query: String): Int {
                val parameterIndexMatcher: Matcher = PARAMETER_BINDING_BY_INDEX.matcher(query)

                var greatestParameterIndex = -1
                while (parameterIndexMatcher.find()) {
                    val parameterIndexString = parameterIndexMatcher.group(1)
                    val parameterIndex: Int? = getParameterIndex(parameterIndexString)
                    if (parameterIndex != null) {
                        greatestParameterIndex = max(greatestParameterIndex, parameterIndex)
                    }
                }

                return greatestParameterIndex
            }

            private fun checkAndRegister(binding: ParameterBinding, bindings: MutableList<ParameterBinding>) {
                bindings
                    .filter { it.bindsTo(binding) }
                    .forEach { Assert.isTrue(it == binding, String.format(MESSAGE, it, binding)) }

                if (!bindings.contains(binding)) {
                    bindings.add(binding)
                }
            }
        }
    }

    class Metadata {
        var usesJdbcStyleParameters = false
    }

    class ParameterBindings(
        bindings: List<ParameterBinding>,
        private val registration: (ParameterBinding) -> Unit,
        private var syntheticParameterIndex: Int
    ) {
        private val methodArgumentToLikeBindings: MutableMap<ParameterBinding.BindingIdentifier, MutableList<ParameterBinding>> =
            LinkedHashMap()

        init {
            for (binding in bindings) {
                this.methodArgumentToLikeBindings[binding.identifier] = arrayListOf(binding)
            }
        }

        fun isBound(identifier: ParameterBinding.BindingIdentifier): Boolean = getBindings(identifier).isNotEmpty()

        fun register(
            identifier: ParameterBinding.BindingIdentifier,
            origin: ParameterBinding.ParameterOrigin,
            bindingFactory: (ParameterBinding.BindingIdentifier) -> ParameterBinding
        ): ParameterBinding.BindingIdentifier {
            Assert.isInstanceOf(ParameterBinding.MethodInvocationArgument::class.java, origin)

            val methodArgument = (origin as ParameterBinding.MethodInvocationArgument).identifier
            val bindingsForOrigin = getBindings(methodArgument)

            if (!isBound(identifier)) {
                val binding = bindingFactory(identifier)
                registration(binding)
                bindingsForOrigin.add(binding)
                return binding.identifier
            }

            val binding = bindingFactory(identifier)

            for (existing in bindingsForOrigin) {
                if (existing.isCompatibleWith(binding)) {
                    return existing.identifier
                }
            }

            val syntheticIdentifier: ParameterBinding.BindingIdentifier
            if (identifier.hasName() && methodArgument.hasName()) {
                var index = 0
                var newName = methodArgument.name
                while (existsBoundParameter(newName)) {
                    index++
                    newName = methodArgument.name + "_" + index
                }
                syntheticIdentifier = ParameterBinding.BindingIdentifier.of(newName)
            } else {
                syntheticIdentifier = ParameterBinding.BindingIdentifier.of(++syntheticParameterIndex)
            }

            val newBinding = bindingFactory(syntheticIdentifier)
            registration(newBinding)
            bindingsForOrigin.add(newBinding)
            return newBinding.identifier
        }

        private fun existsBoundParameter(key: String): Boolean {
            return methodArgumentToLikeBindings.values.flatten().any { key == it.name }
        }

        private fun getBindings(identifier: ParameterBinding.BindingIdentifier): MutableList<ParameterBinding> {
            return methodArgumentToLikeBindings.computeIfAbsent(identifier) { ArrayList() }
        }

        fun register(parameterBinding: ParameterBinding) {
            registration(parameterBinding)
        }
    }
}
