package fr.uga.miage.data.jpa.reactive.config

import org.springframework.context.annotation.Import
import java.lang.annotation.Inherited

/**
 * @author nicomr70
 */
@Inherited
@MustBeDocumented
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@Import(ReactiveJpaAuditingRegistrar::class)
annotation class EnableReactiveJpaAuditing(
    val auditorAwareRef: String = "",
    val setDates: Boolean = true,
    val modifyOnCreate: Boolean = true,
    val dateTimeProviderRef: String = ""
)
