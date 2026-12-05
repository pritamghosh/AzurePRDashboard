package io.github.pritamghosh.azuredashboard.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "dashboard.ui")
public class DashboardUiProperties {

    private boolean repositoryGroupsEnabled = true;
    private boolean completedPullRequestsEnabled = true;
}
