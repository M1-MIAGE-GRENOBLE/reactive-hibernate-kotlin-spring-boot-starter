package fr.uga.miage.data.jpa.reactive.repository.query

import org.hibernate.reactive.stage.Stage
import org.springframework.data.jpa.repository.query.JpaEntityGraph
import jakarta.persistence.EntityManager
import org.springframework.data.jpa.repository.support.MutableQueryHints
import jakarta.persistence.Subgraph
import jakarta.persistence.AttributeNode
import jakarta.persistence.EntityGraph
import org.springframework.data.jpa.repository.support.QueryHints
import org.springframework.lang.Nullable
import org.springframework.util.Assert
import org.springframework.util.ClassUtils
import org.springframework.util.ObjectUtils
import org.springframework.util.ReflectionUtils
import org.springframework.util.StringUtils
import java.lang.Exception
import java.lang.reflect.Method
import java.util.ArrayList
import java.util.Collections

/**
 * @author nicomr70
 */
object Jpa21Utils {
    @Nullable
    private val GET_ENTITY_GRAPH_METHOD: Method?
    private val JPA21_AVAILABLE = ClassUtils.isPresent(
        "jakarta.persistence.NamedEntityGraph",
        Jpa21Utils::class.java.getClassLoader()
    )

    init {
        if (JPA21_AVAILABLE) {
            GET_ENTITY_GRAPH_METHOD =
                ReflectionUtils.findMethod(EntityManager::class.java, "getEntityGraph", String::class.java)
        } else {
            GET_ENTITY_GRAPH_METHOD = null
        }
    }

    fun getFetchGraphHint(
        em: Stage.Session?, @Nullable entityGraph: JpaEntityGraph?, entityType: Class<*>?
    ): QueryHints {
        val result = MutableQueryHints()

        if (entityGraph == null) {
            return result
        }

        val graph = tryGetFetchGraph(em, entityGraph, entityType)
        if (graph == null) {
            return result
        }

        result.add(entityGraph.getType().getKey(), graph)
        return result
    }

    @Nullable
    private fun tryGetFetchGraph(
        session: Stage.Session?, jpaEntityGraph: JpaEntityGraph, entityType: Class<*>?
    ): EntityGraph<*>? {
        Assert.notNull(session, "EntityManager must not be null")
        Assert.notNull(jpaEntityGraph, "EntityGraph must not be null")
        Assert.notNull(entityType, "EntityType must not be null")

        Assert.isTrue(
            JPA21_AVAILABLE,
            "The EntityGraph-Feature requires at least a JPA 2.1 persistence provider"
        )
        Assert.isTrue(
            GET_ENTITY_GRAPH_METHOD != null,
            "It seems that you have the JPA 2.1 API but a JPA 2.0 implementation on the classpath"
        )

        try {
            // first check whether an entityGraph with that name is already registered.
            return session!!.getEntityGraph(entityType, jpaEntityGraph.getName())
        } catch (ex: Exception) {
            // try to create and dynamically register the entityGraph
            return fr.uga.miage.data.jpa.reactive.repository.query.Jpa21Utils.createDynamicEntityGraph(
                session!!,
                jpaEntityGraph,
                entityType!!
            )
        }
    }

    private fun createDynamicEntityGraph(
        em: Stage.Session, jpaEntityGraph: JpaEntityGraph, entityType: Class<*>
    ): EntityGraph<*>? {
        Assert.notNull(em, "EntityManager must not be null")
        Assert.notNull(jpaEntityGraph, "JpaEntityGraph must not be null")
        Assert.notNull(entityType, "Entity type must not be null")

        val entityGraph: EntityGraph<*> = em.createEntityGraph(entityType)
        configureFetchGraphFrom(jpaEntityGraph, entityGraph)

        return entityGraph
    }

    fun configureFetchGraphFrom(jpaEntityGraph: JpaEntityGraph, entityGraph: EntityGraph<*>) {
        // Sort to ensure that the intermediate entity subgraphs are created accordingly.
        val attributePaths: List<String> = jpaEntityGraph.attributePaths.sorted()

        for (path in attributePaths) {
            val pathComponents: Array<String> = StringUtils.delimitedListToStringArray(path, ".")
            createGraph(pathComponents, 0, entityGraph, null)
        }
    }

    private fun createGraph(
        pathComponents: Array<String>, offset: Int, root: EntityGraph<*>, @Nullable parent: Subgraph<*>?
    ) {
        val attributeName: String = pathComponents[offset]

        // we found our leaf property, now let's see if it already exists and add it if not
        if (pathComponents.size - 1 == offset) {
            if (parent == null && !exists(attributeName, root.getAttributeNodes())) {
                root.addAttributeNodes(attributeName)
            } else if (parent != null && !exists(attributeName, parent.getAttributeNodes())) {
                parent.addAttributeNodes(attributeName)
            }

            return
        }

        val node = findAttributeNode(attributeName, root, parent)
        if (node != null) {
            var subgraph = getSubgraph(node)
            if (subgraph == null) {
                subgraph =
                    if (parent != null) parent.addSubgraph<Any?>(attributeName) else root.addSubgraph<Any?>(
                        attributeName
                    )
            }

            createGraph(pathComponents, offset + 1, root, subgraph)
            return
        }

        if (parent == null) {
            createGraph(pathComponents, offset + 1, root, root.addSubgraph<Any?>(attributeName))
        } else {
            createGraph(pathComponents, offset + 1, root, parent.addSubgraph<Any?>(attributeName))
        }
    }

    private fun exists(attributeNodeName: String, nodes: MutableList<AttributeNode<*>>): Boolean {
        return findAttributeNode(attributeNodeName, nodes) != null
    }

    @Nullable
    private fun findAttributeNode(
        attributeNodeName: String, entityGraph: EntityGraph<*>, @Nullable parent: Subgraph<*>?
    ): AttributeNode<*>? {
        return findAttributeNode(
            attributeNodeName,
            if (parent != null) parent.getAttributeNodes() else entityGraph.getAttributeNodes()
        )
    }

    @Nullable
    private fun findAttributeNode(
        attributeNodeName: String, nodes: MutableList<AttributeNode<*>>
    ): AttributeNode<*>? {
        for (node in nodes) {
            if (ObjectUtils.nullSafeEquals(node.getAttributeName(), attributeNodeName)) {
                return node
            }
        }

        return null
    }

    @Nullable
    private fun getSubgraph(node: AttributeNode<*>): Subgraph<*>? {
        return if (node.getSubgraphs().isEmpty()) null else node.getSubgraphs().values.iterator().next()
    }
}
