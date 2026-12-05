package fr.uga.miage.data.jpa.reactive.repository.query

import java.util.stream.Collectors
import java.util.function.IntFunction
import org.springframework.util.Assert
import org.springframework.util.StringUtils
import java.util.stream.IntStream

class StoredProcedureAttributes internal constructor(
    procedureName: String?,
    outputProcedureParameters: MutableList<ProcedureParameter?>,
    namedStoredProcedure: Boolean
) {
    val isNamedStoredProcedure: Boolean
    val procedureName: String
    val outputProcedureParameters: MutableList<ProcedureParameter?>

    internal constructor(procedureName: String, parameter: ProcedureParameter) : this(
        procedureName,
        mutableListOf<ProcedureParameter?>(parameter),
        false
    )

    init {
        Assert.notNull(procedureName, "ProcedureName must not be null")
        Assert.notNull(outputProcedureParameters, "OutputProcedureParameters must not be null")
        Assert.isTrue(
            outputProcedureParameters.size != 1 || outputProcedureParameters.get(0) != null,
            "ProcedureParameters must not have size 1 with a null value"
        )

        this.procedureName = procedureName!!
        this.isNamedStoredProcedure = namedStoredProcedure

        if (namedStoredProcedure) {
            this.outputProcedureParameters = outputProcedureParameters
        } else {
            this.outputProcedureParameters = getParametersWithCompletedNames(outputProcedureParameters)
        }
    }

    private fun getParametersWithCompletedNames(
        procedureParameters: MutableList<ProcedureParameter?>
    ): MutableList<ProcedureParameter?> {
        return IntStream.range(0, procedureParameters.size) //
            .mapToObj<ProcedureParameter?>(IntFunction { i: Int ->
                getParameterWithCompletedName(
                    procedureParameters.get(
                        i
                    )!!, i
                )
            }) //
            .collect(Collectors.toList())
    }

    private fun getParameterWithCompletedName(parameter: ProcedureParameter, i: Int): ProcedureParameter {
        return ProcedureParameter(
            completeOutputParameterName(i, parameter.name),
            parameter.mode,
            parameter.type
        )
    }

    private fun completeOutputParameterName(i: Int, paramName: String?): String {
        return (if (org.springframework.util.StringUtils.hasText(paramName) //
        )
            paramName //
        else
            createSyntheticParameterName(i))!!
    }

    private fun createSyntheticParameterName(i: Int): String {
        return SYNTHETIC_OUTPUT_PARAMETER_NAME + (if (i == 0) "" else i)
    }

    fun hasReturnValue(): Boolean {
        if (this.outputProcedureParameters.isEmpty()) return false

        val outputType = this.outputProcedureParameters.get(0)!!.type
        return !(Void.TYPE == outputType || Void::class.java == outputType)
    }

    companion object {
        const val SYNTHETIC_OUTPUT_PARAMETER_NAME: String = "out"
    }
}
