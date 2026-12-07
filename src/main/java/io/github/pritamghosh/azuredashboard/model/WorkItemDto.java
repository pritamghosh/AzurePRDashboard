/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

/**
 * Data Transfer Object for a single work item linked to a pull request.
 *
 *<p>Sent to the React frontend as part of the
 * {@code GET /api/pullrequests/{id}/workitems} response.
 *
 * @param id           Azure DevOps work item numeric ID.
 * @param title        Work item title (System.Title field).
 * @param workItemType Work item type (System.WorkItemType field).
 *                     Examples: Bug, Task, User Story, Feature, Epic, Test Case.
 * @param state        Current state (System.State field).
 *                     Examples: Active, Resolved, Closed, New.
 * @param url          Browser-ready URL — opens the work item in Azure DevOps.
 */
public record WorkItemDto(int id, String title, String workItemType, String state, String url) {

}

