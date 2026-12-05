package fr.uga.miage.jpa.support

import fr.uga.miage.jpa.reactive.ReactiveHibernateJpaConfiguration.EntityManagerFactoryBeanCreationException
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer
import org.springframework.boot.diagnostics.FailureAnalysis
import org.springframework.context.EnvironmentAware
import org.springframework.core.env.Environment
import org.springframework.util.ObjectUtils
import org.springframework.util.StringUtils

/**
 * @author nicomr70
 */
class EntityManagerFactoryBeanCreationExceptionFailureAnalyzer

    : AbstractFailureAnalyzer<EntityManagerFactoryBeanCreationException>(), EnvironmentAware {
    private var environment: Environment? = null

    override fun analyze(
        rootFailure: Throwable,
        cause: EntityManagerFactoryBeanCreationException
    ): FailureAnalysis? {
        val description = getDescription(cause)
        val action = getAction(cause)
        return FailureAnalysis(description, action, cause)
    }

    private fun getDescription(
        cause: EntityManagerFactoryBeanCreationException
    ): String {
        val description = StringBuilder()
        description.append("Failed to configure a EntityManagerFactoryBean: ")
        if (!StringUtils.hasText(cause.jpaProps["jakarta.persistence.jdbc.url"])) {
            description.append("'url' attribute is not specified.")
        }
        //    description.append(String.format("no embedded database could be configured.%n"));
        description.append("\nReason: ${cause.message}\n")
        return description.toString()
    }

    @Suppress("UNUSED_PARAMETER")
    private fun getAction(
        cause: EntityManagerFactoryBeanCreationException
    ): String {
        val action = StringBuilder()
        action.append(String.format("Consider the following:%n"))

        action.append(
            String.format(
                "\tReview the configuration of %s.\n",
                "spring.jpa.properties.jakarta.persistence.jdbc.url"
            )
        )
        action
            .append(
                "\tIf you have database settings to be loaded from a particular "
                        + "profile you may need to activate it"
            )
            .append(this.activeProfiles)
        return action.toString()
    }

    private val activeProfiles: String
        get() {
            val message = StringBuilder()
            val profiles: Array<String> = this.environment!!.activeProfiles
            if (ObjectUtils.isEmpty(profiles)) {
                message.append(" (no profiles are currently active).")
            } else {
                message.append(" (the profiles ")
                message.append(StringUtils.arrayToCommaDelimitedString(profiles))
                message.append(" are currently active).")
            }
            return message.toString()
        }

    override fun setEnvironment(environment: Environment) {
        this.environment = environment
    }
}
