## Ce module ajoute le support de Hibernate Reactive à Spring Data.
### Fonctionnalités
1. Méthodes CRUD et pagination/tri prêtes à l'emploi (comme spring-data-jpa)
2. Méthodes de requête personnalisées (findBy\*And\*OrderBy*, @Query("FROM Abc")), requêtes natives comprises
3. Support de `@Transactional` (**propagation, readOnly, rollbackFor, timeout, noRollbackFor, ...**)
4. Support de `@Modifying` et `@Param`
5. Support de `@Lock` et `@EntityGraph`
6. Support de `@NamedQuery` et `@NamedEntityGraph`
7. Support de SpEL
8. Support de la pagination
9. Support de l'Auditing
10. Auto-configuration Spring Boot (zéro configuration), qui cohabite avec les repositories Spring Data JPA bloquants
11. Évidemment, il est réellement non bloquant et compatible avec WebFlux

## Démarrage

### Prérequis
| | Version |
|---|---|
| Java | **25** |
| Spring Boot | **4.1.x** |
| Hibernate Reactive | **4.5.x (apporté par le starter)** |
| Base de données | PostgreSQL, MySQL/MariaDB, DB2, Oracle, SQL Server ou CockroachDB (toute base supportée par Hibernate Reactive ; **H2 ne l'est pas**) |

### 1. Ajouter les dépendances

Ajoutez le repository github `M1-MIAGE-GRENOBLE` pour avoir accès à cette dépendance.

```xml
<repositories>
    <repository>
        <id>github</id>
        <url>https://maven.pkg.github.com/M1-MIAGE-GRENOBLE/*</url>
        <snapshots>
            <enabled>true</enabled>
        </snapshots>
    </repository>
</repositories>
```


```xml
<dependency>
    <groupId>fr.uga.miage</groupId>
    <artifactId>reactive-hibernate-kotlin-spring-boot-starter</artifactId>
    <version>2.0.3</version>
</dependency>
```
Ajoutez le client Vert.x de votre base de données (par exemple PostgreSQL) :
```xml
<dependency>
    <groupId>io.vertx</groupId>
    <artifactId>vertx-pg-client</artifactId>
    <version>5.2.3</version>
</dependency>
```

> Le client Vert.x **doit avoir la même version mineure que le `vertx-sql-client` apporté par Hibernate Reactive**,
> sinon l'application plante au démarrage avec `NoClassDefFoundError: io/vertx/sqlclient/internal/PoolInternal`.
> Vérifiez avec `mvn dependency:tree -Dincludes=io.vertx` et, si besoin, forcez `vertx-sql-client` à la même version.

Autres pilotes : `vertx-mysql-client`, `vertx-db2-client`, `vertx-oracle-client`, `vertx-mssql-client`.

Ajoutez web flux à votre projet afin de démarrer `netty` au démarrage:
```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-webflux</artifactId>
</dependency>
```

* Ajouter une propriéte system au démarrage de spring
```kotlin
@SpringBootApplication
class SpringApplication


fun main(args: Array<String>) {
    System.setProperty("org.hibernate.reactive.common.InternalStateAssertions.ENFORCE", "false")
    runApplication<SpringApplication>(args = args)
}
```

### 2. Configurer la connexion

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/
    username: <${DB_USER}>
    password: <${DB_PASSWORD}>
  jpa:
    hibernate:
      ddl-auto: update
    properties:
      hibernate:
        format_sql: true
```

La connexion (base, hôte et port font partie de l'`url`) est lue dans les propriétés standard `spring.datasource.*`
et transmise à Hibernate Reactive sous la forme `jakarta.persistence.jdbc.url|user|password`.
Si vous définissez explicitement `spring.jpa.properties.jakarta.persistence.jdbc.*`, ces valeurs sont prioritaires.
Le préfixe `jdbc:` de l'url est accepté et ignoré par le client Vert.x.



### 3. Écrire une entité et un repository
C'est toute la configuration nécessaire : **le starter est auto-configuré**, il n'y a rien à importer ni à activer.

Les entités doivent avoir un constructeur sans argument et être ouvertes pour Hibernate : utilisez les plugins de
compilation Kotlin `jpa` (no-arg) et `allopen`, et des classes simples avec des propriétés `var` (pas de `data class`).
```kotlin
@Entity
class Person(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var name: String = "",
    var city: String = ""
)

interface PersonRepository : ReactiveJpaRepository<Person, Long> {
    fun findByCity(city: String): Flux<Person>
}
```
```kotlin
@Service
class PersonService(private val repository: PersonRepository) {

    @Transactional
    fun rename(id: Long, name: String): Mono<Person> =
        repository.findById(id).flatMap { repository.save(it.apply { this.name = name }) }
}
```
Les repositories sont détectés dans les packages de votre `@SpringBootApplication` (les entités aussi, sauf si vous utilisez `@EntityScan`).

### Ce que fait l'auto-configuration
| Auto-configuration | Rôle | Se désactive quand |
|---|---|---|
| `ReactiveHibernateJpaAutoConfiguration` | Enregistre `reactiveJpaVendorAdapter`, `reactiveEntityManagerFactoryBuilder`, `reactiveEntityManagerFactory`, `reactiveSessionFactory` (un `Stage.SessionFactory`), `reactiveTransactionManager` (utilisé par `@Transactional`) et `reactiveJpaEntityTemplate`. | S'exécute **après** `HibernateJpaAutoConfiguration` de Boot. Chaque bean est `@ConditionalOnMissingBean` par nom : déclarez un bean du même nom pour le remplacer. |
| `ReactiveJpaRepositoriesAutoConfiguration` | Détecte les interfaces `ReactiveCrudRepository` / `ReactiveJpaRepository`. | Vous déclarez vous-même `@EnableReactiveJpaRepositories`. |
| `BlockingJpaRepositoriesAutoConfiguration` | Remplace `DataJpaRepositoriesAutoConfiguration` de Boot pour que le scan bloquant **ignore les repositories réactifs** (sinon Boot échoue avec *« Reactive Repositories are not supported by JPA »*). | Il n'y a pas de bean `DataSource`, ou vous déclarez votre propre `@EnableJpaRepositories`, ou `spring.data.jpa.repositories.enabled=false`. |

## Utilisation

**1. Méthodes CRUD et pagination/tri** : voir [ReactiveCrudRepository](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/ReactiveCrudRepository.kt) et [ReactivePagingAndSortingRepository](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/ReactivePagingAndSortingRepository.kt)

**2. Méthodes de requête personnalisées (avec `Pageable`, `@Lock`, `@EntityGraph`, `@Param`, `@Transactional`, `@Modifying`) :**
```kotlin
interface PostRepository : ReactiveJpaRepository<Post, UUID> {

    @Lock(LockModeType.PESSIMISTIC_READ)
    @EntityGraph(attributePaths = ["content"])
    fun findByContentOrderByCreatedAtDesc(content: String): Flux<Post>

    @Query("SELECT p FROM Post p WHERE p.content = ?1")
    fun findByContentCustomPage(content: String, pageable: Pageable): Mono<Page<Post>>

    @Query(
        nativeQuery = true,
        value = "SELECT id, title, content, created_at, created_by, last_modified_at, last_modified_by " +
            "FROM posts WHERE id = ?1"
    )
    fun nativeQ(id: UUID): Mono<Post>

    @Query(
        nativeQuery = true,
        value = "SELECT id, title, content, created_at, created_by, last_modified_at, last_modified_by " +
            "FROM posts WHERE content = :content"
    )
    fun nativeQ2(@Param("content") content: String): Flux<Post>

    @Modifying
    @Query(nativeQuery = true, value = "DELETE from posts WHERE content = :content")
    @Transactional
    fun deleteNative2(@Param("content") content: String): Mono<*>

    @Modifying
    @Query("DELETE FROM Post p WHERE p.title = :title")
    fun deleteCustom(@Param("title") title: String): Mono<*>
}
```

**3. Support de `@NamedQuery`, `@NamedEntityGraph`, Auditing :**

Les entités doivent avoir un constructeur sans argument et être ouvertes pour Hibernate : utilisez les plugins de
compilation Kotlin `jpa` (no-arg) et `allopen`, et des classes simples avec des propriétés `var` (pas de `data class`).
```kotlin
@Entity
@NamedQueries(
    NamedQuery(name = "Post.testNamed", query = "SELECT p FROM Post p WHERE p.content = :content")
)
@NamedEntityGraphs(
    NamedEntityGraph(name = "Post.testNamed", attributeNodes = [NamedAttributeNode("title")])
)
class Post {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null

    var title: String? = null
    var content: String? = null

    // <Audit>
    @Column(name = "created_at")
    @CreatedDate
    var createdAt: LocalDateTime? = null

    @Column(name = "last_modified_at")
    @LastModifiedDate
    var lastModifiedAt: LocalDateTime? = null

    @Column(name = "created_by")
    @CreatedBy
    var createdBy: String? = null

    @Column(name = "last_modified_by")
    @LastModifiedBy
    var lastModifiedBy: String? = null
    // </Audit>
}
```
```kotlin
// Dans le repository
@Lock(LockModeType.READ)
@EntityGraph
fun testNamed(content: String, pageable: Pageable): Mono<Page<Post>>
```
```kotlin
// Configuration de la pagination et de l'Auditing
@Configuration
@EnableReactiveJpaAuditing(auditorAwareRef = "reactiveAuditorAware")
class Config {

    @Bean
    fun webFluxConfigurer(): WebFluxConfigurer = object : WebFluxConfigurer {
        override fun configureArgumentResolvers(configurer: ArgumentResolverConfigurer) {
            configurer.addCustomResolver(ReactivePageableHandlerMethodArgumentResolver())
        }
    }

    @Bean
    fun reactiveAuditorAware(): ReactiveAuditorAware<String> = ReactiveAuditorAware {
        ReactiveSecurityContextHolder.getContext()
            .map(SecurityContext::getAuthentication)
            .map { it.principal as UserDetails }
            .map(UserDetails::getUsername)
    }

    @Bean
    fun securityWebFilterChain(http: ServerHttpSecurity): SecurityWebFilterChain =
        http.csrf { it.disable() }
            .authorizeExchange { it.anyExchange().authenticated() }
            .httpBasic(Customizer.withDefaults())
            .build()

    @Bean
    fun userDetailsService(): ReactiveUserDetailsService {
        val admin = User.withUsername("admin").password("admin").authorities("admin").build()
        val anonymous = User.withUsername("anonymous").password("anonymous").authorities("anonymous").build()
        return MapReactiveUserDetailsService(admin, anonymous)
    }

    @Bean
    fun passwordEncoder(): PasswordEncoder = NoOpPasswordEncoder.getInstance()

    @Bean
    fun securityExtension(): ReactiveEvaluationContextExtension = object : ReactiveEvaluationContextExtension {
        override fun getExtensionId(): String = "webflux-security"

        override fun getExtension(): Mono<out EvaluationContextExtension> =
            ReactiveSecurityContextHolder.getContext()
                .map(SecurityContext::getAuthentication)
                .map { SecurityEvaluationContextExtension(it) }
    }
}
```
**4. SpEL :**
```kotlin
@Query(
    nativeQuery = true,
    value = "SELECT id, title, content, created_at, created_by, last_modified_at, last_modified_by FROM posts " +
        "WHERE created_by = :#{authentication.name} AND title = :title " +
        "AND last_modified_by = :#{authentication.name}"
)
fun testSpelNative2(@Param("title") title: String): Mono<Post>

@Query(
    "SELECT p from #{#entityName} p WHERE p.lastModifiedBy = :#{authentication.name} " +
        "AND p.title = ?1 AND p.createdBy = :#{authentication.name}"
)
@EntityGraph(attributePaths = ["createdBy"])
fun testSpel3(title: String): Mono<Post>
```

**5. Chargement d'une relation `lazy` (dans une transaction)**

Hibernate Reactive ne charge jamais une relation `lazy` implicitement, et hors transaction la session est fermée à la
fin de chaque appel de repository. Dans une méthode `@Transactional` la session est partagée : la relation peut donc être
initialisée explicitement avec `StageReactiveJpaEntityOperations.fetch` :

```kotlin
@Service
class OrderService(
    private val orderRepository: OrderRepository,
    private val operations: StageReactiveJpaEntityOperations
) {
    @Transactional
    fun itemsOf(id: Long): Mono<List<Item>> =
        orderRepository.findById(id)
            .flatMap { order -> operations.fetch(order) { it.items } } // charge order.items sur la session de la transaction
}
```

Hors transaction, `fetch` échoue avec une `IllegalStateException`. L'entité doit avoir été chargée dans la même
transaction. Autre solution : charger la relation dans la requête initiale avec `@EntityGraph` ou `join fetch`.


## Architecture
**1. Auto-configuration**
- Déclarée dans `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`.
[ReactiveHibernateJpaAutoConfiguration](src/main/kotlin/fr/uga/miage/jpa/reactive/ReactiveHibernateJpaAutoConfiguration.kt)
importe [ReactiveHibernateJpaConfiguration](src/main/kotlin/fr/uga/miage/jpa/reactive/ReactiveHibernateJpaConfiguration.kt),
qui enregistre les beans liés à Hibernate Reactive (PersistentUnit, EntityManagerFactory, SessionFactory, gestionnaire de transactions, etc).
- [ReactiveJpaRepositoriesAutoConfiguration](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/auto/ReactiveJpaRepositoriesAutoConfiguration.kt)
enregistre les Repositories (côté Spring Data) via
[ReactiveJpaRepositoryConfigExtension](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/config/ReactiveJpaRepositoryConfigExtension.kt),
comme le fait [@EnableReactiveJpaRepositories](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/config/EnableReactiveJpaRepositories.kt).
- [BlockingJpaRepositoriesAutoConfiguration](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/auto/BlockingJpaRepositoriesAutoConfiguration.kt)
maintient Spring Data JPA bloquant fonctionnel à côté des repositories réactifs.

**2. Fonctionnement interne des repositories**
- Ce projet repose à 40 % sur Spring Data Commons
- Spring utilise les proxies dynamiques et l'AOP pour créer les Repositories
- Toutes les méthodes personnalisées (findBy**Title**, `@Query`) sont enregistrées comme métadonnées
  (voir [ReactiveJpaQueryLookupStrategy](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/query/ReactiveJpaQueryLookupStrategy.kt))
- Une chaîne d'[Advices](./src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/support)
  gère les appels de méthodes (findBy**Slug**, save, @Query, etc)
    - Cas 1 : méthodes CRUD (findById, findAll, save, delete, etc) : l'intercepteur appelle
      [SimpleReactiveJpaRepository](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/support/SimpleReactiveJpaRepository.kt)
      ![crud](./images/crud.png)
    - Cas 2 : méthodes de requête (findByTagOrSlugOrderByDate, @Query, NamedQuery)

      L'intercepteur appelle RepositoryQuery

      ![img](./images/query.png)
    - Cas 3 : `@Lock`, `@EntityGraph` - voir [AbstractReactiveJpaQuery](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/query/AbstractReactiveJpaQuery.kt)
    - Cas 4 : SpEL - voir [SpELParameterValueEvaluator](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/query/SpELParameterValueEvaluator.kt)
    - Cas 5 : requête native - voir [NativeReactiveJpaQuery](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/query/NativeReactiveJpaQuery.kt)
    - Cas 6 : requête nommée - voir [NamedQuery](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/query/NamedQuery.kt)

**3. Transactions**
- Extension d'une classe abstraite fournie par Spring, qui offre les méthodes utiles pour ouvrir, reprendre,
suspendre, valider ou annuler une transaction.
- Spring enregistre un intercepteur pour gérer `@Transactional` en appelant notre [implémentation](src/main/kotlin/fr/uga/miage/jpa/reactive/connection/ReactiveHibernateTransactionManager.kt).

**4. Auditing**
- Un [EntityCallback](src/main/kotlin/fr/uga/miage/data/jpa/reactive/mapping/event/ReactiveAuditingEntityCallback.kt) personnalisé appelle les fonctions d'Auditing.

**5. Threads**
- Hibernate Reactive n'accepte que les appels depuis un thread Vert.x. [VertxScheduling](src/main/kotlin/fr/uga/miage/jpa/reactive/connection/VertxScheduling.kt)
bascule chaque appel de repository et chaque début de transaction dans un contexte Vert.x (il reste dans le contexte courant s'il y est déjà).

**6. Comment la bibliothèque partage-t-elle les objets communs (Session, CrudMetadata, etc) ?**

Contrairement à Spring Web qui utilise des `ThreadLocal` pour partager des objets communs, la bibliothèque
utilise les API `Context` fournies par `reactor`, car un `ThreadLocal` peut ne pas fonctionner dans une
application réactive.