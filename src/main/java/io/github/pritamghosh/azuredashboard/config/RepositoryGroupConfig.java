/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.config;

import java.util.ArrayList;
import java.util.List;

import lombok.Data;

/**
 * Configuration for a single repository group.
 *
 *<p>Example (application-local.yml):
 *
 *<p>azure:
 * devops:
 * repository-groups:
 * - name: "Borders Platform"
 * prefixes:
 * - "borders-"
 * - "brd-"
 * - name: "Infrastructure"
 * prefixes:
 * - "infra-"
 * - "platform-"
 *
 *<p>Any repository whose name starts with one of the configured prefixes
 * (case-insensitive) is placed into this group.
 * Repositories that match no group are placed into an "Other" catch-all group.
 */
@Data
public class RepositoryGroupConfig {

    /**
     * Display name shown in the dashboard widget (e.g. "Borders Platform").
     */
    private String name;

    /**
     * List of repository name prefixes that belong to this group.
     * Matching is case-insensitive and uses String.startsWith().
     * The first matching group wins — order matters if prefixes overlap.
     */
    private List<String> prefixes = new ArrayList<>();
}
