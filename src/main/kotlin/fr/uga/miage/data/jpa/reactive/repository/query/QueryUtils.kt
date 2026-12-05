package fr.uga.miage.data.jpa.reactive.repository.query

import jakarta.persistence.EntityManager
import jakarta.persistence.criteria.CriteriaBuilder
import org.springframework.data.core.PropertyPath
import java.util.HashMap
import java.util.HashSet
import jakarta.persistence.metamodel.Attribute.PersistentAttributeType
import jakarta.persistence.metamodel.ManagedType
import jakarta.persistence.metamodel.SingularAttribute
import jakarta.persistence.metamodel.PluralAttribute
import org.springframework.data.jpa.domain.JpaSort
import org.springframework.dao.InvalidDataAccessApiUsageException
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToOne
import jakarta.persistence.Query
import jakarta.persistence.criteria.From
import jakarta.persistence.criteria.Join
import jakarta.persistence.criteria.JoinType
import jakarta.persistence.criteria.Order
import jakarta.persistence.metamodel.Attribute
import jakarta.persistence.metamodel.Bindable
import org.springframework.core.annotation.AnnotationUtils
import org.springframework.data.domain.Sort
import org.springframework.lang.Nullable
import org.springframework.util.Assert
import org.springframework.util.StringUtils
import java.lang.StringBuilder
import java.lang.reflect.AnnotatedElement
import java.util.ArrayList
import java.util.Collections
import java.util.Objects
import java.util.regex.Pattern
import jakarta.persistence.criteria.Expression

object QueryUtils {
    const val COUNT_QUERY_STRING: String = "select count(%s) from %s x"
    const val DELETE_ALL_QUERY_STRING: String = "delete from %s x"
    const val DELETE_ALL_QUERY_BY_ID_STRING: String = "delete from %s x where %s in :ids"

    // Used Regex/Unicode categories (see
    // https://www.unicode.org/reports/tr18/#General_Category_Property):
    // Z Separator
    // Cc Control
    // Cf Format
    // Punct Punctuation
    private const val IDENTIFIER = "[._$[\\P{Z}&&\\P{Cc}&&\\P{Cf}&&\\P{Punct}]]+"
    const val COLON_NO_DOUBLE_COLON: String = "(?<![:\\\\]):"
    val IDENTIFIER_GROUP: String = String.format("(%s)", IDENTIFIER)

    private const val COUNT_REPLACEMENT_TEMPLATE = "select count(%s) $5$6$7"
    private const val SIMPLE_COUNT_VALUE = "$2"
    private const val COMPLEX_COUNT_VALUE = "$3 $6"
    private const val COMPLEX_COUNT_LAST_VALUE = "$6"
    private const val ORDER_BY_PART = "(?iu)\\s+order\\s+by\\s+.*"

    private val ALIAS_MATCH: Pattern
    private val COUNT_MATCH: Pattern
    private val STARTS_WITH_PAREN: Pattern = Pattern.compile("^\\s*\\(")
    private val PARENS_TO_REMOVE: Pattern =
        Pattern.compile("(\\(.*\\bfrom\\b[^)]+\\))", Pattern.CASE_INSENSITIVE or Pattern.DOTALL or Pattern.MULTILINE)
    private val PROJECTION_CLAUSE: Pattern =
        Pattern.compile("select\\s+(?:distinct\\s+)?(.+)\\s+from", Pattern.CASE_INSENSITIVE)

    private val NO_DIGITS: Pattern = Pattern.compile("\\D+")

    private val JOIN = "join\\s+(fetch\\s+)?" + IDENTIFIER + "\\s+(as\\s+)?" + IDENTIFIER_GROUP
    private val JOIN_PATTERN: Pattern = Pattern.compile(JOIN, Pattern.CASE_INSENSITIVE)

    private const val EQUALS_CONDITION_STRING = "%s.%s = :%s"
    private val ORDER_BY: Pattern = Pattern.compile("(order\\s+by\\s+)", Pattern.CASE_INSENSITIVE)
    private val ORDER_BY_IN_WINDOW_OR_SUBSELECT: Pattern =
        Pattern.compile("\\([\\s\\S]*order\\s+by\\s[\\s\\S]*\\)", Pattern.CASE_INSENSITIVE)

    private val NAMED_PARAMETER: Pattern =
        Pattern.compile(COLON_NO_DOUBLE_COLON + IDENTIFIER + "|#" + IDENTIFIER, Pattern.CASE_INSENSITIVE)

    private val CONSTRUCTOR_EXPRESSION: Pattern

    private val ASSOCIATION_TYPES: MutableMap<PersistentAttributeType?, Class<out Annotation?>?>

    private const val QUERY_JOIN_ALIAS_GROUP_INDEX = 3
    private const val VARIABLE_NAME_GROUP_INDEX = 4
    private const val COMPLEX_COUNT_FIRST_INDEX = 3

    private val PUNCTATION_PATTERN: Pattern = Pattern.compile(".*((?![._])[\\p{Punct}|\\s])")
    private val FUNCTION_PATTERN: Pattern
    private val FIELD_ALIAS_PATTERN: Pattern

    private val UNSAFE_PROPERTY_REFERENCE = ("Sort expression '%s' must only contain property references or "
            + "aliases used in the select clause; If you really want to use something other than that for sorting, please use "
            + "JpaSort.unsafe(…)")

    init {
        var builder = StringBuilder()
        builder.append("(?<=\\bfrom)") // from as starting delimiter
        builder.append("(?:\\s)+") // at least one space separating
        builder.append(IDENTIFIER_GROUP) // Entity name, can be qualified (any
        builder.append("(?:\\sas)*") // exclude possible "as" keyword
        builder.append("(?:\\s)+") // at least one space separating
        builder.append("(?!(?:where|group\\s*by|order\\s*by))(\\w+)") // the actual alias

        ALIAS_MATCH = Pattern.compile(builder.toString(), Pattern.CASE_INSENSITIVE)

        builder = StringBuilder()
        builder.append("\\s*")
        builder.append("(select\\s+((distinct)?((?s).+?)?)\\s+)?(from\\s+")
        builder.append(IDENTIFIER)
        builder.append("(?:\\s+as)?\\s+)")
        builder.append(IDENTIFIER_GROUP)
        builder.append("(.*)")

        COUNT_MATCH = Pattern.compile(builder.toString(), Pattern.CASE_INSENSITIVE or Pattern.DOTALL)

        val persistentAttributeTypes: MutableMap<PersistentAttributeType?, Class<out Annotation?>?> =
            HashMap<PersistentAttributeType?, Class<out Annotation?>?>()
        persistentAttributeTypes.put(PersistentAttributeType.ONE_TO_ONE, OneToOne::class.java)
        persistentAttributeTypes.put(PersistentAttributeType.ONE_TO_MANY, null)
        persistentAttributeTypes.put(PersistentAttributeType.MANY_TO_ONE, ManyToOne::class.java)
        persistentAttributeTypes.put(PersistentAttributeType.MANY_TO_MANY, null)
        persistentAttributeTypes.put(PersistentAttributeType.ELEMENT_COLLECTION, null)

        ASSOCIATION_TYPES =
            Collections.unmodifiableMap<PersistentAttributeType?, Class<out Annotation?>?>(persistentAttributeTypes)

        builder = StringBuilder()
        builder.append("select")
        builder.append("\\s+") // at least one space separating
        builder.append(
            "(.*\\s+)?"
        ) // anything in between (e.g. distinct) at least one space separating
        builder.append("new")
        builder.append("\\s+") // at least one space separating
        builder.append(IDENTIFIER)
        builder.append("\\s*") // zero to unlimited space separating
        builder.append("\\(")
        builder.append(".*")
        builder.append("\\)")

        CONSTRUCTOR_EXPRESSION = Pattern.compile(builder.toString(), Pattern.CASE_INSENSITIVE + Pattern.DOTALL)

        builder = StringBuilder()
        // any function call including parameters within the brackets
        builder.append("\\w+\\s*\\([\\w\\.,\\s'=:;\\\\?]+\\)")
        // the potential alias
        builder.append("\\s+[as|AS]+\\s+(([\\w\\.]+))")

        FUNCTION_PATTERN = Pattern.compile(builder.toString())

        builder = StringBuilder()
        builder.append("\\s+") // at least one space
        builder.append("[^\\s\\(\\)]+") // No white char no bracket
        builder.append("\\s+[as|AS]+\\s+(([\\w\\.]+))") // the potential alias

        FIELD_ALIAS_PATTERN = Pattern.compile(builder.toString())
    }

    fun getExistsQueryString(
        entityName: String?, countQueryPlaceHolder: String?, idAttributes: Iterable<String?>
    ): String {
        val whereClause: String = idAttributes.joinToString(" AND ", " WHERE ", "") { idAttribute ->
            String.format(EQUALS_CONDITION_STRING, "x", idAttribute, idAttribute)
        }

        return String.format(COUNT_QUERY_STRING, countQueryPlaceHolder, entityName) + whereClause
    }

    fun getQueryString(template: String, entityName: String?): String {
        Assert.hasText(entityName, "Entity name must not be null or empty")

        return String.format(template, entityName)
    }

    @JvmOverloads
    fun applySorting(query: String?, sort: Sort, @Nullable alias: String? = detectAlias(query)): String {
        Assert.notNull(query, "Query must not be null")

        if (sort.isUnsorted()) {
            return query!!
        }

        val builder = StringBuilder(query)

        if (QueryUtils.hasOrderByClause(query!!)) {
            builder.append(", ")
        } else {
            builder.append(" order by ")
        }

        val joinAliases = QueryUtils.getOuterJoinAliases(query)
        val selectionAliases = QueryUtils.getFunctionAliases(query)
        selectionAliases.addAll(QueryUtils.getFieldAliases(query))

        for (order in sort) {
            builder.append(getOrderClause(joinAliases, selectionAliases, alias, order)).append(", ")
        }

        builder.delete(builder.length - 2, builder.length)

        return builder.toString()
    }

    private fun hasOrderByClause(query: String): Boolean {
        return (countOccurrences(ORDER_BY, query)
                > countOccurrences(ORDER_BY_IN_WINDOW_OR_SUBSELECT, query))
    }

    private fun countOccurrences(pattern: Pattern, string: String): Int {
        val matcher = pattern.matcher(string)

        var occurrences = 0
        while (matcher.find()) {
            occurrences++
        }
        return occurrences
    }

    private fun getOrderClause(
        joinAliases: MutableSet<String>,
        selectionAlias: MutableSet<String?>,
        @Nullable alias: String?,
        order: Sort.Order
    ): String {
        val property = order.getProperty()
        checkSortExpression(order)

        if (selectionAlias.contains(property)) {
            return String.format(
                "%s %s",  //
                if (order.isIgnoreCase()) String.format("lower(%s)", property) else property,  //
                toJpaDirection(order)
            )
        }

        var qualifyReference = !property.contains("(") // ( indicates a function
        for (joinAlias in joinAliases) {
            if (property.startsWith(joinAlias + ".")) {
                qualifyReference = false
                break
            }
        }

        val reference =
            if (qualifyReference && StringUtils.hasText(alias)) String.format("%s.%s", alias, property) else
                property
        val wrapped = if (order.isIgnoreCase()) String.format("lower(%s)", reference) else reference

        return String.format("%s %s", wrapped, toJpaDirection(order))
    }

    fun getOuterJoinAliases(query: String): MutableSet<String> {
        val result: MutableSet<String> = HashSet<String>()
        val matcher = JOIN_PATTERN.matcher(query)

        while (matcher.find()) {
            val alias = matcher.group(QUERY_JOIN_ALIAS_GROUP_INDEX)
            if (StringUtils.hasText(alias)) {
                result.add(alias!!)
            }
        }

        return result
    }

    private fun getFieldAliases(query: String): MutableSet<String?> {
        val result: MutableSet<String?> = HashSet<String?>()
        val matcher = FIELD_ALIAS_PATTERN.matcher(query)

        while (matcher.find()) {
            val alias = matcher.group(1)

            if (StringUtils.hasText(alias)) {
                result.add(alias)
            }
        }
        return result
    }

    fun getFunctionAliases(query: String): MutableSet<String?> {
        val result: MutableSet<String?> = HashSet<String?>()
        val matcher = FUNCTION_PATTERN.matcher(query)

        while (matcher.find()) {
            val alias = matcher.group(1)

            if (StringUtils.hasText(alias)) {
                result.add(alias)
            }
        }

        return result
    }

    private fun toJpaDirection(order: Sort.Order): String {
        return order.getDirection().name.lowercase()
    }

    @Nullable
    @Deprecated("")
    fun detectAlias(query: String?): String? {
        var alias: String? = null
        val matcher = ALIAS_MATCH.matcher(removeSubqueries(query))
        while (matcher.find()) {
            alias = matcher.group(2)
        }
        return alias
    }

    fun removeSubqueries(query: String?): String? {
        if (!StringUtils.hasText(query)) {
            return query
        }

        val opens: MutableList<Int> = ArrayList<Int>()
        val closes: MutableList<Int?> = ArrayList<Int?>()
        val closeMatches: MutableList<Boolean?> = ArrayList<Boolean?>()

        for (i in 0..<query!!.length) {
            val c = query.get(i)
            if (c == '(') {
                opens.add(i)
            } else if (c == ')') {
                closes.add(i)
                closeMatches.add(java.lang.Boolean.FALSE)
            }
        }

        val sb = StringBuilder(query)
        val startsWithParen = STARTS_WITH_PAREN.matcher(query).find()
        for (i in opens.size - 1 downTo (if (startsWithParen) 1 else 0)) {
            val open = opens.get(i)
            val close = findClose(open, closes, closeMatches) + 1

            if (close > open) {
                val subquery = sb.substring(open, close)
                val matcher = PARENS_TO_REMOVE.matcher(subquery)
                if (matcher.find()) {
                    sb.replace(open, close, String(CharArray(close - open)).replace('\u0000', ' '))
                }
            }
        }

        return sb.toString()
    }

    private fun findClose(
        open: Int, closes: MutableList<Int?>, closeMatches: MutableList<Boolean?>
    ): Int {
        for (i in closes.indices) {
            val close: Int = closes.get(i)!!
            if (close > open && !closeMatches.get(i)!!) {
                closeMatches.set(i, java.lang.Boolean.TRUE)
                return close
            }
        }

        return -1
    }

    fun <T> applyAndBind(
        queryString: String?, entities: Iterable<T?>?, entityManager: EntityManager?
    ): Query? {
        Assert.notNull(queryString, "Querystring must not be null")
        Assert.notNull(entities, "Iterable of entities must not be null")
        Assert.notNull(entityManager, "EntityManager must not be null")

        var iterator: Iterator<T?> = entities!!.iterator()

        if (!iterator.hasNext()) {
            return entityManager!!.createQuery(queryString)
        }

        val alias = detectAlias(queryString)
        val builder = StringBuilder(queryString)
        builder.append(" where")

        var i = 0
        while (iterator.hasNext()) {
            iterator.next()

            builder.append(String.format(" %s = ?%d", alias, ++i))

            if (iterator.hasNext()) {
                builder.append(" or")
            }
        }

        val query = entityManager!!.createQuery(builder.toString())
        iterator = entities.iterator()
        i = 0

        while (iterator.hasNext()) {
            query.setParameter(++i, iterator.next())
        }

        return query
    }

    @Deprecated("")
    fun createCountQueryFor(originalQuery: String?): String {
        return createCountQueryFor(originalQuery, null)
    }

    @Deprecated("")
    fun createCountQueryFor(originalQuery: String?, @Nullable countProjection: String?): String {
        return createCountQueryFor(originalQuery, countProjection, false)
    }

    fun createCountQueryFor(
        originalQuery: String?, @Nullable countProjection: String?, nativeQuery: Boolean
    ): String {
        Assert.hasText(originalQuery, "OriginalQuery must not be null or empty")

        val matcher = COUNT_MATCH.matcher(originalQuery)
        val countQuery: String

        if (countProjection == null) {
            val variable = if (matcher.matches()) matcher.group(VARIABLE_NAME_GROUP_INDEX) else null
            val useVariable =
                StringUtils.hasText(variable) //
                        && !variable!!.startsWith("new") // select [new com.example.User...
                        && !variable.startsWith(" new") // select distinct[ new com.example.User...
                        && !variable.startsWith("count(") // select [count(...
                        && !variable.contains(",")

            val complexCountValue =
                if (matcher.matches() && StringUtils.hasText(matcher.group(COMPLEX_COUNT_FIRST_INDEX)))
                    COMPLEX_COUNT_VALUE
                else
                    COMPLEX_COUNT_LAST_VALUE

            var replacement = if (useVariable) SIMPLE_COUNT_VALUE else complexCountValue
            if (variable != null && (nativeQuery && (variable.contains(",") || "*" == variable))) {
                replacement = "1"
            } else {
                val alias = detectAlias(originalQuery)
                if (("*" == variable && alias != null)) {
                    replacement = alias
                }
            }

            countQuery = matcher.replaceFirst(String.format(COUNT_REPLACEMENT_TEMPLATE, replacement))
        } else {
            countQuery = matcher.replaceFirst(String.format(COUNT_REPLACEMENT_TEMPLATE, countProjection))
        }

        return countQuery.replaceFirst(ORDER_BY_PART.toRegex(), "")
    }

    fun hasNamedParameter(query: Query?): Boolean {
        Assert.notNull(query, "Query must not be null")
        for (parameter in query!!.getParameters()) {
            val name = parameter.getName()

            // Hibernate 3 specific hack as it returns the index as String for the name.
            if (name != null && NO_DIGITS.matcher(name).find()) {
                return true
            }
        }

        return false
    }

    @Deprecated("")
    fun hasNamedParameter(@Nullable query: String?): Boolean {
        return StringUtils.hasText(query) && NAMED_PARAMETER.matcher(query).find()
    }

    fun toOrders(sort: Sort, from: From<*, *>, cb: CriteriaBuilder): List<Order> {
        if (sort.isUnsorted()) {
            return emptyList()
        }

        return sort.map { order -> toJpaOrder(order, from, cb) }.toList()
    }

    fun hasConstructorExpression(query: String?): Boolean {
        Assert.hasText(query, "Query must not be null or empty")

        return CONSTRUCTOR_EXPRESSION.matcher(query).find()
    }

    fun getProjection(query: String?): String {
        Assert.hasText(query, "Query must not be null or empty")

        val matcher = PROJECTION_CLAUSE.matcher(query)
        val projection = if (matcher.find()) matcher.group(1) else ""
        return projection.trim { it <= ' ' }
    }

    fun toJpaOrder(
        order: Sort.Order, from: From<*, *>, cb: CriteriaBuilder
    ): Order {
        val property = PropertyPath.from(order.property, from.javaType)
        val expression: Expression<*> = toExpressionRecursively<Any>(from, property)

        if (order.isIgnoreCase() && String::class.java == expression.getJavaType()) {
            val upper = cb.lower(expression as Expression<String?>)
            return if (order.isAscending()) cb.asc(upper) else cb.desc(upper)
        } else {
            return if (order.isAscending()) cb.asc(expression) else cb.desc(expression)
        }
    }

    fun <T> toExpressionRecursively(from: From<*, *>, property: PropertyPath): Expression<T> {
        return toExpressionRecursively<T>(from, property, false)
    }

    fun <T> toExpressionRecursively(
        from: From<*, *>, property: PropertyPath, isForSelection: Boolean
    ): Expression<T> {
        return toExpressionRecursively<T>(from, property, isForSelection, false)
    }

    fun <T> toExpressionRecursively(
        from: From<*, *>,
        property: PropertyPath,
        isForSelection: Boolean,
        hasRequiredOuterJoin: Boolean
    ): Expression<T> {
        val segment = property.getSegment()
        val isLeafProperty = !property.hasNext()
        val requiresOuterJoin =
            requiresOuterJoin(from, property, isForSelection, hasRequiredOuterJoin)

        // if it does not require an outer join and is a leaf, simply get the segment
        if (!requiresOuterJoin && isLeafProperty) {
            return from.get<T>(segment)
        }

        // get or create the join
        val joinType = if (requiresOuterJoin) JoinType.LEFT else JoinType.INNER
        val join = getOrCreateJoin(from, segment, joinType)

        // if it's a leaf, return the join
        if (isLeafProperty) {
            return join as Expression<T>
        }

        val nextProperty: PropertyPath =
            Objects.requireNonNull<PropertyPath?>(property.next(), "An element of the property path is null")!!

        // recurse with the next property
        return toExpressionRecursively<T>(join, nextProperty, isForSelection, requiresOuterJoin)
    }

    private fun requiresOuterJoin(
        from: From<*, *>,
        property: PropertyPath,
        isForSelection: Boolean,
        hasRequiredOuterJoin: Boolean
    ): Boolean {
        val segment = property.getSegment()

        // already inner joined so outer join is useless
        if (isAlreadyInnerJoined(from, segment)) return false

        val propertyPathModel: Bindable<*>?
        val model: Bindable<*>? = from.getModel()

        // required for EclipseLink: we try to avoid using from.get as EclipseLink produces an inner
        // join
        // regardless of which join operation is specified next
        // see: https://bugs.eclipse.org/bugs/show_bug.cgi?id=413892
        // still occurs as of 2.7
        var managedType: ManagedType<*>? = null
        if (model is ManagedType<*>) {
            managedType = model as ManagedType<*>
        } else if (model is SingularAttribute<*, *>
            && model.getType() is ManagedType<*>
        ) {
            managedType = model.getType() as ManagedType<*>?
        }
        if (managedType != null) {
            propertyPathModel = managedType.getAttribute(segment) as Bindable<*>?
        } else {
            propertyPathModel = from.get<Any?>(segment).getModel()
        }

        // is the attribute of Collection type?
        val isPluralAttribute = model is PluralAttribute<*, *, *>
        val isLeafProperty = !property.hasNext()
        if (propertyPathModel == null && isPluralAttribute) {
            return true
        }

        if (propertyPathModel !is Attribute<*, *>) {
            return false
        }

        // not a persistent attribute type association (@OneToOne, @ManyToOne)
        if (!ASSOCIATION_TYPES.containsKey(propertyPathModel.getPersistentAttributeType())) {
            return false
        }

        val isCollection = propertyPathModel.isCollection()
        // if this path is an optional one to one attribute navigated from the not owning side we also
        // need an
        // explicit outer join to avoid https://hibernate.atlassian.net/browse/HHH-12712
        // and https://github.com/eclipse-ee4j/jpa-api/issues/170
        val isInverseOptionalOneToOne =
            PersistentAttributeType.ONE_TO_ONE == propertyPathModel.getPersistentAttributeType()
                    && StringUtils.hasText(getAnnotationProperty<String?>(propertyPathModel, "mappedBy", ""))

        if (isLeafProperty
            && !isForSelection && !isCollection && !isInverseOptionalOneToOne && !hasRequiredOuterJoin
        ) {
            return false
        }

        return hasRequiredOuterJoin || getAnnotationProperty<Boolean?>(propertyPathModel, "optional", true) == true
    }

    @Nullable
    private fun <T> getAnnotationProperty(
        attribute: Attribute<*, *>, propertyName: String, defaultValue: T?
    ): T? {
        val associationAnnotation =
            ASSOCIATION_TYPES.get(attribute.getPersistentAttributeType())

        if (associationAnnotation == null) {
            return defaultValue
        }

        val member = attribute.getJavaMember()

        if (member !is AnnotatedElement) {
            return defaultValue
        }

        val annotation: Annotation? = AnnotationUtils.getAnnotation(member, associationAnnotation)
        return if (annotation == null)
            defaultValue
        else
            AnnotationUtils.getValue(annotation, propertyName) as T?
    }

    private fun getOrCreateJoin(from: From<*, *>, attribute: String, joinType: JoinType): Join<*, *> {
        for (join in from.getJoins()) {
            if (join.getAttribute().getName() == attribute) {
                return join
            }
        }
        return from.join<Any?, Any?>(attribute, joinType)
    }

    private fun isAlreadyInnerJoined(from: From<*, *>, attribute: String): Boolean {
        for (fetch in from.getFetches()) {
            if (fetch.getAttribute().getName() == attribute //
                && fetch.getJoinType() == JoinType.INNER
            ) {
                return true
            }
        }

        for (join in from.getJoins()) {
            if (join.getAttribute().getName() == attribute //
                && join.getJoinType() == JoinType.INNER
            ) {
                return true
            }
        }

        return false
    }

    fun checkSortExpression(order: Sort.Order) {
        if (order is JpaSort.JpaOrder && order.isUnsafe()) {
            return
        }

        if (PUNCTATION_PATTERN.matcher(order.getProperty()).find()) {
            throw InvalidDataAccessApiUsageException(String.format(UNSAFE_PROPERTY_REFERENCE, order))
        }
    }
}
