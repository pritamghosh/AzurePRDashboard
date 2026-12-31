import axios from 'axios';
import type { AddPullRequestCommentRequest, DashboardSummary, DashboardSummarySelection, IdentityInfo, PolicyEvaluation, PullRequest, PullRequestComment, PullRequestComments, PullRequestCommentThread, PullRequestPage, RepositoryGroupSummary, UiConfig, UserInfo, WorkItem } from '../types/PullRequest';

/**
 * Axios instance pointing to the Spring Boot backend.
 *
 * - In production: React is bundled into the JAR → same origin (no base URL needed).
 * - In development: Vite proxy forwards /api/* to http://localhost:8080.
 */
const api = axios.create({
  baseURL: '/',
  headers: {
    'Content-Type': 'application/json',
  },
});

/** Fetches active pull requests created by the authenticated user. */
export const fetchMyActivePullRequests = (): Promise<PullRequest[]> =>
  api.get<PullRequest[]>('/api/pullrequests/mine').then((res) => res.data);

/** Fetches completed pull requests created by the authenticated user. */
export const fetchMyCompletedPullRequests = (
  params?: { timeframe?: string; page?: number; pageSize?: number },
): Promise<PullRequestPage> =>
  api.get<PullRequestPage>('/api/pullrequests/mine/completed', { params }).then((res) => res.data);

/** Fetches all active pull requests where the user is listed as a reviewer. */
export const fetchReviewPullRequests = (): Promise<PullRequest[]> =>
  api.get<PullRequest[]>('/api/pullrequests/review').then((res) => res.data);

/**
 * Refreshes a single pull request by its ID.
 * Used by the per-row refresh button — only that PR is re-fetched.
 */
export const fetchPullRequestById = (id: number): Promise<PullRequest> =>
  api.get<PullRequest>(`/api/pullrequests/${id}`).then((res) => res.data);

/** Fetches comment threads and status counts for a pull request. */
export const fetchPullRequestComments = (id: number): Promise<PullRequestComments> =>
  api.get<PullRequestComments>(`/api/pullrequests/${id}/comments`).then((res) => res.data);

/** Adds a reply to an existing pull request comment thread. */
export const addPullRequestComment = (
  request: AddPullRequestCommentRequest,
): Promise<PullRequestCommentThread> =>
  api.post<PullRequestCommentThread>('/api/pullrequests/comments', request).then((res) => res.data);

/** Updates an existing pull request comment thread status. */
export const updatePullRequestThreadStatus = (
  pullRequestId: number,
  threadId: number,
  status: 'ACTIVE' | 'RESOLVED',
): Promise<void> =>
  api.patch<void>(
    `/api/pullrequests/${pullRequestId}/comments/${threadId}/status`,
    { status },
  ).then(() => undefined);

/** Deletes a comment or reply written by the authenticated user. */
export const deletePullRequestComment = (
  pullRequestId: number,
  threadId: number,
  commentId: number,
): Promise<PullRequestCommentThread> =>
  api.delete<PullRequestCommentThread>(
    `/api/pullrequests/${pullRequestId}/comments/${threadId}/${commentId}`,
  ).then((res) => res.data);

/** Updates a comment or reply and returns its updated thread. */
export const updatePullRequestComment = (
  pullRequestId: number,
  threadId: number,
  commentId: number,
  content: string,
): Promise<PullRequestCommentThread> =>
  api.patch<PullRequestCommentThread>(
    `/api/pullrequests/${pullRequestId}/comments/${threadId}/${commentId}`,
    { content },
  ).then((res) => res.data);

/** Likes a pull request comment as the authenticated user. */
export const likePullRequestComment = (
  pullRequestId: number,
  repositoryId: string,
  threadId: number,
  commentId: number,
): Promise<PullRequestComment> =>
  api.put<PullRequestComment>(
    `/api/pullrequests/${pullRequestId}/comments/${threadId}/${commentId}/like`,
    null,
    { params: { repositoryId } },
  ).then((res) => res.data);

/** Removes the authenticated user's like from a pull request comment. */
export const unlikePullRequestComment = (
  pullRequestId: number,
  repositoryId: string,
  threadId: number,
  commentId: number,
): Promise<PullRequestComment> =>
  api.delete<PullRequestComment>(
    `/api/pullrequests/${pullRequestId}/comments/${threadId}/${commentId}/like`,
    { params: { repositoryId } },
  ).then((res) => res.data);

/** Returns work items linked to a PR — fetched lazily when the merge-status popover opens. */
export const fetchWorkItems = (id: number): Promise<WorkItem[]> =>
  api.get<WorkItem[]>(`/api/pullrequests/${id}/workitems`).then((res) => res.data);

/** Returns branch policy evaluation results — fetched lazily when the merge-status popover opens. */
export const fetchPolicyEvaluations = (id: number): Promise<PolicyEvaluation[]> =>
  api.get<PolicyEvaluation[]>(`/api/pullrequests/${id}/policy-evaluations`).then((res) => res.data);

/** Fetches the current authenticated user's id and display name. */
export const fetchCurrentUser = (): Promise<UserInfo> =>
  api.get<UserInfo>('/api/user').then((res) => res.data);

/** Fetches an identity by its Azure DevOps ID; returns null when Azure DevOps has no match. */
export const fetchIdentityById = async (id: string): Promise<IdentityInfo | null> => {
  try {
    const response = await api.get<IdentityInfo>(`/api/identities/${encodeURIComponent(id)}`);
    return response.data;
  } catch (error) {
    if (axios.isAxiosError(error) && error.response?.status === 404) {
      return null;
    }
    throw error;
  }
};

/** Searches Azure DevOps by display-name prefix; a blank query returns up to 20 users. */
export const searchIdentities = (query: string): Promise<IdentityInfo[]> =>
  api.get<IdentityInfo[]>('/api/identities/search', { params: { query } }).then((res) => res.data);

/** Fetches the UI feature configuration from Spring. */
export const fetchUiConfig = (): Promise<UiConfig> =>
  api.get<UiConfig>('/api/ui-config').then((res) => res.data);

/** Fetches selected summary counts + last refresh time. */
export const fetchDashboardSummary = (selection: DashboardSummarySelection): Promise<DashboardSummary> =>
  api.get<DashboardSummary>('/api/dashboard/summary', { params: selection }).then((res) => res.data);

/**
 * Fetches PR counts grouped by repository prefix rules from backend config.
 * Each group includes per-repository breakdowns (assigned + review counts).
 * Repositories matching no configured prefix appear in the "Other" catch-all.
 */
export const fetchRepositoryGroupSummary = (): Promise<RepositoryGroupSummary> =>
  api.get<RepositoryGroupSummary>('/api/dashboard/repository-groups').then((res) => res.data);
