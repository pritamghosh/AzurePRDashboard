/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.config;

import java.time.Period;
import java.util.ArrayList;
import java.util.List;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Binds configuration properties prefixed with "azure.devops".
 *
 *<p>Safe values live in application.yml (committed to source control).
 * The real PAT, organization, project and repository-groups are set in
 * application-local.yml which is listed in .gitignore and NEVER committed.
 */
@Data
@ConfigurationProperties(prefix = "azure.devops")
public class AzureDevOpsProperties {

    /**
     * Personal Access Token – must NEVER be logged or committed.
     */
    private String pat;

    /**
     * Azure DevOps organisation name (e.g. my-company).
     */
    private String organization;

    /**
     * Azure DevOps project name (e.g. my-project).
     */
    private String project;

    /**
     * Azure DevOps REST API version to use for general endpoints.
     */
    private String apiVersion = "7.1";

    /**
     * API version for preview-only endpoints (e.g. policy/evaluations).
     * These endpoints require the {@code -preview} suffix even on newer API versions.
     */
    private String policyVersion = "7.1-preview.1";

    /**
     * When {@code true}, every outgoing WebClient request (URL + headers) and
     * every incoming response (status + headers) is logged at DEBUG level.
     * Enable in application-local.yml during development; keep false in production.
     *
     * <pre>azure.devops.debug-logging: true</pre>
     */
    private boolean debugLogging = false;

    private PullRequestProperties pr = new PullRequestProperties();

    /**
     * Optional repository grouping configuration.
     * Repositories are matched by prefix to a named group.
     * Unmatched repositories appear in an "Other" catch-all group.
     *
     *<p>Example (application-local.yml):
     * azure.devops.repository-groups:
     * - name: "Borders Platform"
     * prefixes: ["borders-", "brd-"]
     */
    private List<RepositoryGroupConfig> repositoryGroups = new ArrayList<>();

    /**
     * Pull request settings grouped under {@code azure.devops.pr}.
     */
    @Data
    public static class PullRequestProperties {
        private MyPullRequestProperties my = new MyPullRequestProperties();
    }

    /**
     * Settings for pull requests created by the authenticated user.
     */
    @Data
    public static class MyPullRequestProperties {
        private CompletedPullRequestProperties completed;
    }

    /**
     * Configuration for the completed pull request lookback period.
     *
     * @param defaultTimeframe default lookback period when a request does not specify one
     */
    public record CompletedPullRequestProperties(
            @DefaultValue("P6M") Period defaultTimeframe) {
    }
}
