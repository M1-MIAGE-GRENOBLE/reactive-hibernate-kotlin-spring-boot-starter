package fr.uga.miage.customtest

import fr.uga.miage.test.AbstractIT.Companion.postgres
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import reactor.test.StepVerifier

@SpringBootTest(
    classes = [CustomJpaApp::class],
    properties = ["spring.jpa.hibernate.ddl-auto=create-drop"]
)
class CustomEnableJpaRepositoriesIT {
    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun props(r: DynamicPropertyRegistry) {
            r.add("spring.datasource.url") { postgres.jdbcUrl }
            r.add("spring.datasource.username") { postgres.username }
            r.add("spring.datasource.password") { postgres.password }
        }
    }

    @Autowired lateinit var blocking: BlockingItemRepository
    @Autowired lateinit var reactive: ReactiveItemRepository

    @Test
    fun `le contexte démarre avec un @EnableJpaRepositories personnalisé et les deux repositories fonctionnent`() {
        blocking.save(Item(label = "a"))
        StepVerifier.create(reactive.save(Item(label = "b"))).expectNextCount(1).verifyComplete()
        assertEquals(2, blocking.count())
        StepVerifier.create(reactive.count()).expectNext(2L).verifyComplete()
    }
}
