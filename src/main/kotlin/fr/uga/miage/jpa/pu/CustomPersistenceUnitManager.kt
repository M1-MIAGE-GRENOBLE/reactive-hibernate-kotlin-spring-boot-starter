package fr.uga.miage.jpa.pu

import jakarta.persistence.spi.PersistenceUnitInfo
import org.springframework.orm.jpa.persistenceunit.DefaultPersistenceUnitManager
import org.springframework.orm.jpa.persistenceunit.MutablePersistenceUnitInfo
import java.util.Properties

/**
 * @author nicomr70
 */
class CustomPersistenceUnitManager(private val vendorProperties: Map<String, Any?>) :
    DefaultPersistenceUnitManager() {

    override fun obtainDefaultPersistenceUnitInfo(): PersistenceUnitInfo {
        val persistenceUnitInfo = super.obtainDefaultPersistenceUnitInfo()
        if (persistenceUnitInfo is MutablePersistenceUnitInfo) {
            val properties = Properties()
            properties.putAll(vendorProperties)
            persistenceUnitInfo.setProperties(properties)
        }
        return persistenceUnitInfo
    }
}
