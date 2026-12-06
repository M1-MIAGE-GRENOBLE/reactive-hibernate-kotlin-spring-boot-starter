package fr.uga.miage.test

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import reactor.test.StepVerifier

/** Entités annotées @CreatedDate / @LastModifiedDate / @CreatedBy / @LastModifiedBy avec @EnableReactiveJpaAuditing. */
class ReactiveAuditingIT : AbstractIT() {
    @Autowired lateinit var repo: ArticleRepository

    @BeforeEach
    fun clean() {
        CurrentUser.name.set("alice")
        repo.deleteAll().block()
    }

    @AfterEach
    fun reset() = CurrentUser.name.set("alice")

    @Test
    fun `à la création les 4 champs d'audit sont renseignés`() {
        val saved = repo.save(Article(title = "t")).block()!!
        assertNotNull(saved.createdAt)
        assertNotNull(saved.lastModifiedAt)
        assertEquals("alice", saved.createdBy)
        assertEquals("alice", saved.lastModifiedBy)
    }

    @Test
    fun `les valeurs d'audit sont bien écrites en base`() {
        val id = repo.save(Article(title = "t")).block()!!.id!!
        StepVerifier.create(repo.findById(id)).assertNext {
            assertNotNull(it.createdAt)
            assertNotNull(it.lastModifiedAt)
            assertEquals("alice", it.createdBy)
            assertEquals("alice", it.lastModifiedBy)
        }.verifyComplete()
    }

    @Test
    fun `à la création createdAt et lastModifiedAt sont identiques (modifyOnCreate)`() {
        val saved = repo.save(Article(title = "t")).block()!!
        assertEquals(saved.createdAt, saved.lastModifiedAt)
    }

    @Test
    fun `à la modification seuls les champs lastModified changent`() {
        val created = repo.save(Article(title = "v1")).block()!!
        Thread.sleep(20)
        CurrentUser.name.set("bob")

        val loaded = repo.findById(created.id!!).block()!!
        loaded.title = "v2"
        repo.save(loaded).block()

        StepVerifier.create(repo.findById(created.id!!)).assertNext {
            assertEquals("v2", it.title)
            assertEquals(created.createdAt, it.createdAt)
            assertEquals("alice", it.createdBy)
            assertEquals("bob", it.lastModifiedBy)
            assertTrue(it.lastModifiedAt!!.isAfter(created.lastModifiedAt)) { "lastModifiedAt doit avancer" }
        }.verifyComplete()
    }

    @Test
    fun `saveAll audite chaque entité`() {
        val saved = repo.saveAll(listOf(Article(title = "a"), Article(title = "b"), Article(title = "c")))
            .collectList().block()!!
        assertEquals(3, saved.size)
        saved.forEach {
            assertNotNull(it.createdAt)
            assertEquals("alice", it.createdBy)
            assertEquals("alice", it.lastModifiedBy)
        }
    }

    @Test
    fun `sans utilisateur authentifié les dates sont posées mais pas les auteurs`() {
        CurrentUser.name.set(null)
        val saved = repo.save(Article(title = "anon")).block()!!
        assertNotNull(saved.createdAt)
        assertNotNull(saved.lastModifiedAt)
        assertNull(saved.createdBy)
        assertNull(saved.lastModifiedBy)
    }

    @Test
    fun `un autre utilisateur à la création est bien pris en compte`() {
        CurrentUser.name.set("carol")
        val saved = repo.save(Article(title = "t")).block()!!
        assertEquals("carol", saved.createdBy)
    }
}
