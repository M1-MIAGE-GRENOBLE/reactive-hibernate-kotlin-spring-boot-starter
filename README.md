## This module's aim is to bring Reactive Hibernate support to Spring Data.
### Some features
1. Useful Crud and Paging/Sorting methods (just like spring-data-jpa)
2. Custom query methods (findBy\*And\*OrderBy*, @Query("FROM Abc")), native queries are also supported
3. Support `@Transactional` (**propagation, readOnly, rollbackFor, timeout, noRollbackFor, ...**)
4. Support `@Modifying`, `@Param`
5. Support `@Lock`, `@EntityGraph`
6. Support `@NamedQuery`, `@NamedEntityGraph`
7. Support SpEL
8. Support Pagination
9. Support Auditing
10. Explicit, opt-in configuration (no auto-configuration)
11. Of course, it is truly non-blocking and compatible with Webflux

### Some remaining things
1. Isolation level ([#875](https://github.com/hibernate/hibernate-reactive/issues/875) and [#432](https://github.com/eclipse-vertx/vertx-sql-client/issues/432)), savepoint
2. Stored procedure ([#1446](https://github.com/eclipse-vertx/vertx-sql-client/issues/1446) and [#637](https://github.com/hibernate/hibernate-reactive/issues/637))
3. Code optimization

## Getting started
**1. Dependency and config:**
```xml
<dependency>
    <groupId>fr.uga.miage</groupId>
    <artifactId>reactive-hibernate-kotlin-spring-boot-starter</artifactId>
    <version>2.0.0</version>
</dependency>
```
Add a suitable driver (for example, MySQL):
```xml
<dependency>
    <groupId>io.vertx</groupId>
    <artifactId>vertx-mysql-client</artifactId>
    <version>${your.version}</version>
</dependency>
```
Then add these (example) configs:
```properties
spring.datasource.url=jdbc:mysql://localhost:3306/blogdb
spring.datasource.username=mysql
spring.datasource.password=mysql

spring.jpa.properties.hibernate.connection.pool_size=10

spring.jpa.properties.hibernate.enhancer.enableDirtyTracking=false
spring.jpa.properties.hibernate.enhancer.enableLazyInitialization=false
spring.jpa.properties.hibernate.enhancer.enableAssociationManagement=false
```
The connection (database, host and port are part of the `url`) is read from the standard `spring.datasource.*`
properties and forwarded to Hibernate Reactive as `jakarta.persistence.jdbc.url|user|password`.
If you set `spring.jpa.properties.jakarta.persistence.jdbc.*` explicitly, those values take precedence.
No `DataSource` bean is created: only these three properties are used.

**1bis. Enable the starter explicitly (no auto-configuration):**

The starter does **not** register anything by itself. Nothing is created until you create a configuration class,
import the Hibernate Reactive setup and annotate it with `@EnableReactiveJpaRepositories`:

```kotlin
import fr.uga.miage.data.jpa.reactive.core.StageReactiveJpaEntityOperations
import fr.uga.miage.data.jpa.reactive.core.StageReactiveJpaEntityTemplate
import fr.uga.miage.data.jpa.reactive.repository.config.EnableReactiveJpaRepositories
import fr.uga.miage.jpa.reactive.ReactiveHibernateJpaConfiguration
import org.hibernate.reactive.stage.Stage
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.jpa.autoconfigure.JpaProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(JpaProperties::class)   // binds the spring.jpa.* properties
@Import(ReactiveHibernateJpaConfiguration::class)       // session factory + reactive transaction manager
@EnableReactiveJpaRepositories(basePackages = ["com.example.myapp.repository"])
class ReactiveJpaConfig {

    @Bean
    fun reactiveJpaEntityTemplate(sessionFactory: Stage.SessionFactory): StageReactiveJpaEntityOperations =
        StageReactiveJpaEntityTemplate(sessionFactory)
}
```

What each piece does:

| Piece | Role |
|---|---|
| `@EnableConfigurationProperties(JpaProperties::class)` | Makes `spring.jpa.*` available to the Hibernate configuration. |
| `@Import(ReactiveHibernateJpaConfiguration::class)` | Registers the beans `reactiveJpaVendorAdapter`, `reactiveEntityManagerFactoryBuilder`, `reactiveEntityManagerFactory`, `reactiveSessionFactory` (a `Stage.SessionFactory`) and `reactiveTransactionManager` (used by `@Transactional`). |
| `@EnableReactiveJpaRepositories` | Scans for repositories (`ReactiveJpaRepository`, `ReactiveCrudRepository`, ...) in the given packages. |
| `StageReactiveJpaEntityTemplate` bean | Used by repositories to persist and by `fetch` for lazy relations. |

`@EnableReactiveJpaRepositories` attributes (all optional): `basePackages` / `basePackageClasses` / `value`,
`includeFilters`, `excludeFilters`, `repositoryImplementationPostfix` (`Impl`), `namedQueriesLocation`,
`queryLookupStrategy`, `repositoryBaseClass`, `sessionFactoryRef` (`reactiveSessionFactory`),
`reactiveJpaEntityOperationsRef` (`reactiveJpaEntityTemplate`), `enableDefaultTransactions`, `bootstrapMode`,
`escapeCharacter`. If you rename the beans, update `sessionFactoryRef` / `reactiveJpaEntityOperationsRef` accordingly.

Notes:
- Without `basePackages`, the package of the annotated class is scanned. Entities are found through
  `@EntityScan` or, if absent, the package of your `@SpringBootApplication`.
- To override a bean (naming strategy, vendor adapter, ...), declare a bean with the same name before importing,
  or add `HibernatePropertiesCustomizer` / `PhysicalNamingStrategy` beans.
- Auditing is also opt-in: add `@EnableReactiveJpaAuditing` to a configuration class.
- Transactions: keep Spring's transaction support enabled (`@EnableTransactionManagement`, already on in Spring Boot).
- If you remove the configuration class, the starter is completely inactive.

**2. Useful Crud and Paging/Sorting methods**: see [ReactiveCrudRepository](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/ReactiveCrudRepository.kt) and [ReactivePagingAndSortingRepository](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/ReactivePagingAndSortingRepository.kt)

**3. Custom query methods (with `Pageable`, `@Lock`, `@EntityGraph`, `@Param`, `@Transactional`, `@Modifying`):**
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

**4. Support `@NamedQuery`, `@NamedEntityGraph`, Auditing:**

Entities need a no-arg constructor and must be open for Hibernate: use the Kotlin `jpa` (no-arg) and `allopen`
compiler plugins, and plain classes with `var` properties (not `data class`).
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

    // <Auditing>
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
    // </Auditing>
}
```
```kotlin
// In the repository
@Lock(LockModeType.READ)
@EntityGraph
fun testNamed(content: String, pageable: Pageable): Mono<Page<Post>>
```
```kotlin
// Config for Pagination, Auditing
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
**5. SpEL:**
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

**6. Lazy loading of a relation (inside a transaction)**

Hibernate Reactive never loads a lazy relation implicitly, and outside a transaction the session is closed at the end
of each repository call. Inside a `@Transactional` method the session is shared, so the relation can be initialized
explicitly with `StageReactiveJpaEntityOperations.fetch`:

```kotlin
@Service
class OrderService(
    private val orderRepository: OrderRepository,
    private val operations: StageReactiveJpaEntityOperations
) {
    @Transactional
    fun itemsOf(id: Long): Mono<List<Item>> =
        orderRepository.findById(id)
            .flatMap { order -> operations.fetch(order) { it.items } } // loads order.items on the transaction's session
}
```

Outside a transaction, `fetch` fails with an `IllegalStateException`. The entity must have been loaded in the same
transaction. Alternatively, load the relation in the initial query with `@EntityGraph` or `join fetch`.

**7. TO BE CONTINUED...**

## Architecture
**1. Explicit configuration**
- Nothing is auto-configured. [ReactiveHibernateJpaConfiguration](src/main/kotlin/fr/uga/miage/jpa/reactive/ReactiveHibernateJpaConfiguration.kt)
registers the Hibernate Reactive related beans (PersistentUnit, EntityManagerFactory, SessionFactory, transaction manager, etc)
and is imported by the user's configuration class.
- [@EnableReactiveJpaRepositories](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/config/EnableReactiveJpaRepositories.kt)
registers the Repositories (Spring Data related) through
[ReactiveJpaRepositoryConfigExtension](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/config/ReactiveJpaRepositoryConfigExtension.kt).

**2. Repository internal working**
- This project is 40% based on Spring Data Common
- Spring use Dynamic Proxy and AOP to create Repositories
- All custom methods (findBy**Title**, `@Query`) will be registered as metadata
  (see [ReactiveJpaQueryLookupStrategy](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/query/ReactiveJpaQueryLookupStrategy.kt))
- A chain of [Advices](./src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/support)
  was added to handle method invocations (findBy**Slug**, save, @Query, etc)
    -  Case 1: Crud methods (findById, findAll, save, delete, etc): The interceptor will invoke
       [SimpleReactiveJpaRepository](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/support/SimpleReactiveJpaRepository.kt)
        ![crud](./images/crud.png)
    - Case 2: Query methods (findByTagOrSlugOrderByDate, @Query, NamedQuery)

      The interceptor will invoke RepositoryQuery

      ![img](./images/query.png)
    - Case 3: `@Lock`, `@EntityGraph` - see [AbstractReactiveJpaQuery](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/query/AbstractReactiveJpaQuery.kt)
    - Case 4: SpEL - see [SpELParameterValueEvaluator](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/query/SpELParameterValueEvaluator.kt)
    - Case 5: Native query - see [NativeReactiveJpaQuery](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/query/NativeReactiveJpaQuery.kt)
    - Case 6: Named query - see [NamedQuery](src/main/kotlin/fr/uga/miage/data/jpa/reactive/repository/query/NamedQuery.kt)

**3. Transactional**
- Extending an abstract class provided by Spring. It provides useful methods like open a transaction,
resume a transaction, suspend, commit or rollback it.
- Spring registered an Interceptor to handle `@Transactional` by invoking our [implementation](src/main/kotlin/fr/uga/miage/jpa/reactive/connection/ReactiveHibernateTransactionManager.kt).

**4. Auditing**
- A custom [EntityCallback](src/main/kotlin/fr/uga/miage/data/jpa/reactive/mapping/event/ReactiveAuditingEntityCallback.kt) was created to invoke Auditing functions.

**5. How does the library share common objects (Session, CrudMetadata, etc)?**

Unlike Spring Web which is using `ThreadLocal` to share common objects, the library
use `Context` APIs which is provided by `reactor` as `ThreadLocal` may not work in
reactive app.

This is an example of how to use it (with Postgres): https://github.com/anaconda875/spring-hibernate-reactive-mutiny-example

If you guys find it useful for our business, feel free to use and report bugs to me
