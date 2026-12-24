package org.example.balogserver.domain.statement.presentation

import org.apache.catalina.connector.Connector
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory
import org.springframework.boot.web.server.WebServerFactoryCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
@EnableConfigurationProperties(StatementImportProperties::class)
class StatementImportConfig {
    @Bean
    fun statementImportConnector(properties: StatementImportProperties) = WebServerFactoryCustomizer<TomcatServletWebServerFactory> { factory ->
        if (properties.port != 0) {
            factory.addAdditionalTomcatConnectors(Connector().apply { port = properties.port; setProperty("address", "127.0.0.1") })
        }
    }
}
