package fr.uga.miage.jpa.reactive

import org.springframework.core.task.AsyncTaskExecutor
import org.springframework.orm.jpa.JpaVendorAdapter
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes
import org.springframework.orm.jpa.persistenceunit.PersistenceUnitManager
import org.springframework.orm.jpa.persistenceunit.PersistenceUnitPostProcessor
import org.springframework.util.ClassUtils
import org.springframework.util.StringUtils
import java.net.URL

/**
 * @author nicomr70
 */
class EntityManagerFactoryBuilder @JvmOverloads constructor(
    private val jpaVendorAdapter: JpaVendorAdapter?,
    jpaProperties: Map<String, Any>,
    private val persistenceUnitManager: PersistenceUnitManager?,
    persistenceUnitRootLocation: URL? = null
) {
    private val jpaProperties: MutableMap<String, Any> = LinkedHashMap(jpaProperties)

    private val persistenceUnitRootLocation: URL? = persistenceUnitRootLocation

    private var bootstrapExecutor: AsyncTaskExecutor? = null

    private var persistenceUnitPostProcessors: Array<out PersistenceUnitPostProcessor>? = null

    fun builder(): Builder = Builder()

    fun setBootstrapExecutor(bootstrapExecutor: AsyncTaskExecutor?) {
        this.bootstrapExecutor = bootstrapExecutor
    }

    fun setPersistenceUnitPostProcessors(
        vararg persistenceUnitPostProcessors: PersistenceUnitPostProcessor
    ) {
        this.persistenceUnitPostProcessors = persistenceUnitPostProcessors
    }

    inner class Builder {
        private var managedTypes: PersistenceManagedTypes? = null

        private var packagesToScan: Array<out String>? = null

        private var persistenceUnit: String? = null

        private val properties: MutableMap<String, Any> = HashMap()

        private var mappingResources: Array<out String>? = null

        fun managedTypes(managedTypes: PersistenceManagedTypes?): Builder {
            this.managedTypes = managedTypes
            return this
        }

        fun packages(vararg packagesToScan: String): Builder {
            this.packagesToScan = packagesToScan
            return this
        }

        fun packages(vararg basePackageClasses: Class<*>): Builder {
            val packages: MutableSet<String> = HashSet()
            for (type in basePackageClasses) {
                packages.add(ClassUtils.getPackageName(type))
            }
            this.packagesToScan = StringUtils.toStringArray(packages)
            return this
        }

        fun persistenceUnit(persistenceUnit: String?): Builder {
            this.persistenceUnit = persistenceUnit
            return this
        }

        fun properties(properties: Map<String, Any>): Builder {
            this.properties.putAll(properties)
            return this
        }

        fun mappingResources(vararg mappingResources: String): Builder {
            this.mappingResources = mappingResources
            return this
        }

        //    public Builder jta(boolean jta) {
        //      this.jta = jta;
        //      return this;
        //    }
        fun build(): LocalContainerEntityManagerFactoryBean {
            val entityManagerFactoryBean =
                LocalContainerEntityManagerFactoryBean()
            if (persistenceUnitManager != null) {
                entityManagerFactoryBean.setPersistenceUnitManager(persistenceUnitManager)
            }
            if (this.persistenceUnit != null) {
                entityManagerFactoryBean.setPersistenceUnitName(this.persistenceUnit)
            }
            entityManagerFactoryBean.setJpaVendorAdapter(jpaVendorAdapter)

            //      if (this.jta) {
            //        entityManagerFactoryBean.setJtaDataSource(this.dataSource);
            //      }
            //      else {
            //        entityManagerFactoryBean.setDataSource(this.dataSource);
            //      }
            if (this.managedTypes != null) {
                entityManagerFactoryBean.setManagedTypes(this.managedTypes!!)
            } else {
                this.packagesToScan?.let { entityManagerFactoryBean.setPackagesToScan(*it) }
            }
            entityManagerFactoryBean.jpaPropertyMap.putAll(jpaProperties)
            entityManagerFactoryBean.jpaPropertyMap.putAll(this.properties)
            this.mappingResources?.takeIf { it.isNotEmpty() }?.let {
                entityManagerFactoryBean.setMappingResources(*it)
            }
            val rootLocation = persistenceUnitRootLocation
            if (rootLocation != null) {
                entityManagerFactoryBean.setPersistenceUnitRootLocation(rootLocation.toString())
            }
            if (bootstrapExecutor != null) {
                entityManagerFactoryBean.setBootstrapExecutor(bootstrapExecutor)
            }
            persistenceUnitPostProcessors?.let {
                entityManagerFactoryBean.setPersistenceUnitPostProcessors(*it)
            }
            return entityManagerFactoryBean
        }
    }
}
