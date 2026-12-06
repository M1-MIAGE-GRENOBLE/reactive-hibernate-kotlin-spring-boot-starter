package fr.uga.miage.customtest

import fr.uga.miage.data.jpa.reactive.repository.ReactiveCrudRepository
import fr.uga.miage.data.jpa.reactive.repository.ReactiveJpaRepository
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.FilterType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.config.EnableJpaRepositories

@Entity
class Item(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null,
    var label: String = "",
)

interface BlockingItemRepository : JpaRepository<Item, Long>
interface ReactiveItemRepository : ReactiveJpaRepository<Item, Long>

/** L'application déclare SON PROPRE @EnableJpaRepositories (cas du README) et exclut les repositories réactifs. */
@SpringBootApplication
@EnableJpaRepositories(
    excludeFilters = [ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = [ReactiveCrudRepository::class])]
)
class CustomJpaApp
