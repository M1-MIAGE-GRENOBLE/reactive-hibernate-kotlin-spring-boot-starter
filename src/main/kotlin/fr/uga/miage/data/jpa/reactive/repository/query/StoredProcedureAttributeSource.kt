package fr.uga.miage.data.jpa.reactive.repository.query

import java.util.stream.Collectors
import org.springframework.data.jpa.repository.query.JpaEntityMetadata
import jakarta.persistence.ParameterMode
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.data.jpa.repository.query.Procedure
import jakarta.persistence.NamedStoredProcedureQuery
import jakarta.persistence.StoredProcedureParameter
import jakarta.persistence.NamedStoredProcedureQueries
import org.springframework.lang.Nullable
import org.springframework.util.Assert
import org.springframework.util.ObjectUtils
import org.springframework.util.StringUtils
import java.lang.reflect.Method
import java.util.ArrayList
import java.util.Arrays

enum class StoredProcedureAttributeSource {
    INSTANCE;

    fun createFrom(method: Method?, entityMetadata: JpaEntityMetadata<*>?): StoredProcedureAttributes {
        Assert.notNull(method, "Method must not be null")
        Assert.notNull(entityMetadata, "EntityMetadata must not be null")

        val procedure = AnnotatedElementUtils.findMergedAnnotation<Procedure>(method!!, Procedure::class.java)
        Assert.notNull(procedure, "Method must have an @Procedure annotation")

        val namedStoredProc =
            tryFindAnnotatedNamedStoredProcedureQuery(method, entityMetadata!!, procedure!!)

        if (namedStoredProc != null) {
            return newProcedureAttributesFrom(method, namedStoredProc, procedure)
        }

        val procedureName = deriveProcedureNameFrom(method, procedure)
        require(!ObjectUtils.isEmpty(procedureName)) { "Could not determine name of procedure for @Procedure annotated method: " + method }

        return StoredProcedureAttributes(
            procedureName, createOutputProcedureParameterFrom(method, procedure)
        )
    }

    private fun deriveProcedureNameFrom(method: Method, procedure: Procedure): String {
        if (StringUtils.hasText(procedure.value)) {
            return procedure.value
        }

        val procedureName = procedure.procedureName
        return if (StringUtils.hasText(procedureName)) procedureName else method.getName()
    }

    private fun newProcedureAttributesFrom(
        method: Method, namedStoredProc: NamedStoredProcedureQuery, procedure: Procedure
    ): StoredProcedureAttributes {
        val outputParameters: MutableList<ProcedureParameter?>

        if (!procedure.outputParameterName.isEmpty()) {
            // we give the output parameter definition from the @Procedure annotation precedence

            outputParameters = mutableListOf<ProcedureParameter?>(createOutputProcedureParameterFrom(method, procedure))
        } else {
            // try to discover the output parameter

            outputParameters =
                extractOutputParametersFrom(namedStoredProc).stream() //
                    .map<ProcedureParameter?> { namedParameter: StoredProcedureParameter? ->
                        ProcedureParameter(
                            namedParameter!!.name, namedParameter.mode, namedParameter.type.java
                        )
                    }  //
                    .collect(Collectors.toList())
        }

        return StoredProcedureAttributes(namedStoredProc.name, outputParameters, true)
    }

    private fun createOutputProcedureParameterFrom(
        method: Method, procedure: Procedure
    ): ProcedureParameter {
        return ProcedureParameter(
            procedure.outputParameterName,
            if (procedure.refCursor) ParameterMode.REF_CURSOR else ParameterMode.OUT,
            method.getReturnType()
        )
    }

    private fun extractOutputParametersFrom(
        namedStoredProc: NamedStoredProcedureQuery
    ): MutableList<StoredProcedureParameter?> {
        val outputParameters: MutableList<StoredProcedureParameter?> = ArrayList<StoredProcedureParameter?>()

        for (param in namedStoredProc.parameters) {
            when (param.mode) {
                ParameterMode.OUT, ParameterMode.INOUT, ParameterMode.REF_CURSOR -> outputParameters.add(param)
                ParameterMode.IN -> continue
                else -> continue
            }
        }

        return outputParameters
    }

    @Nullable
    private fun tryFindAnnotatedNamedStoredProcedureQuery(
        method: Method, entityMetadata: JpaEntityMetadata<*>, procedure: Procedure
    ): NamedStoredProcedureQuery? {
        Assert.notNull(method, "Method must not be null")
        Assert.notNull(entityMetadata, "EntityMetadata must not be null")
        Assert.notNull(procedure, "Procedure must not be null")

        val entityType: Class<*> = entityMetadata.getJavaType()

        val queries = collectNamedStoredProcedureQueriesFrom(entityType)

        if (queries.isEmpty()) {
            return null
        }

        val namedProcedureName = derivedNamedProcedureNameFrom(method, entityMetadata, procedure)

        for (query in queries) {
            if (query.name == namedProcedureName) {
                return query
            }
        }

        return null
    }

    private fun derivedNamedProcedureNameFrom(
        method: Method, entityMetadata: JpaEntityMetadata<*>, procedure: Procedure
    ): String {
        return if (StringUtils.hasText(procedure.name) //
        )
            procedure.name //
        else
            entityMetadata.getEntityName() + "." + method.getName()
    }

    private fun collectNamedStoredProcedureQueriesFrom(
        entityType: Class<*>
    ): MutableList<NamedStoredProcedureQuery> {
        val queries: MutableList<NamedStoredProcedureQuery> = ArrayList<NamedStoredProcedureQuery>()

        val namedQueriesAnnotation =
            AnnotatedElementUtils.findMergedAnnotation<NamedStoredProcedureQueries>(
                entityType,
                NamedStoredProcedureQueries::class.java
            )
        if (namedQueriesAnnotation != null) {
            queries.addAll(namedQueriesAnnotation.value.toList())
        }

        val namedQueryAnnotation =
            AnnotatedElementUtils.findMergedAnnotation<NamedStoredProcedureQuery>(
                entityType,
                NamedStoredProcedureQuery::class.java
            )
        if (namedQueryAnnotation != null) {
            queries.add(namedQueryAnnotation)
        }

        return queries
    }
}
