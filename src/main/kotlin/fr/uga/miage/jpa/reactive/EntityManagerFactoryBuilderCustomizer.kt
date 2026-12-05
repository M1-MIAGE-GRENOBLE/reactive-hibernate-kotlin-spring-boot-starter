package fr.uga.miage.jpa.reactive

/**
 * @author nicomr70
 */
fun interface EntityManagerFactoryBuilderCustomizer {
    fun customize(builder: EntityManagerFactoryBuilder)
}
