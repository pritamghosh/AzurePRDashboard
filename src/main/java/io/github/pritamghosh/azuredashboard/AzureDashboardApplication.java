/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Starts the Azure pull request dashboard and scans for configuration properties.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AzureDashboardApplication {

    /**
     * Launches the Spring Boot application.
     *
     * @param args command-line arguments passed to Spring Boot
     */
    static void main(String[] args) {
        SpringApplication.run(AzureDashboardApplication.class, args);
    }
}
