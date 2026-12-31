/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

/**
 * A single branch policy evaluation result for a pull request.
 *
 *<p>status values from Azure DevOps policy/evaluations API:
 * approved | rejected | running | queued | notApplicable | broken
 *
 * @param policyName Human-readable policy name (e.g. "Minimum number of reviewers").
 * @param status     Evaluation status.
 *                   approved | rejected | running | queued | notApplicable | broken
 * @param blocking   When true, a non-approved status blocks the PR from being merged.
 */
public record PolicyEvaluationDto(String policyName, String status, boolean blocking) {

}

