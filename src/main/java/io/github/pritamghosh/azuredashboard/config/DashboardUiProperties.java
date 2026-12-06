/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Feature toggles that control optional dashboard UI sections.
 */
@Data
@ConfigurationProperties(prefix = "dashboard.ui")
public class DashboardUiProperties {

    private boolean repositoryGroupsEnabled = true;
    private boolean completedPullRequestsEnabled = true;
}
