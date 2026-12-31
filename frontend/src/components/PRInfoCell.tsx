import React, { useEffect, useState } from 'react';
import {
  Badge,
  Box,
  Chip,
  CircularProgress,
  IconButton,
  Tooltip,
} from '@mui/material';

import PlayCircleIcon from '@mui/icons-material/PlayCircle';
import LinkIcon from '@mui/icons-material/Link';
import RefreshIcon from '@mui/icons-material/Refresh';
import PeopleAltIcon from '@mui/icons-material/PeopleAlt';
import CommentIcon from '@mui/icons-material/Comment';
import InfoOutlinedIcon from '@mui/icons-material/InfoOutlined';
import type {
  PolicyEvaluation,
  PullRequest,
  PullRequestComment,
  PullRequestComments,
  PullRequestCommentThread,
  WorkItem,
} from '../types/PullRequest';
import { fetchPolicyEvaluations, fetchPullRequestComments, fetchWorkItems } from '../api/pullRequestApi';
import PRMergeStatusBadge from './PRMergeStatusBadge';
import PullRequestCommentsDrawer, { type CommentStatusFilter } from './PullRequestCommentsDrawer';

interface PRInfoCellProps {
  pr: PullRequest;
  onRefresh?: () => void;
  refreshing?: boolean;
  /** When true, shows the refresh button inside this cell (for tables without a separate refresh column). */
  showRefreshButton?: boolean;
  detailsIcon?: 'reviewers' | 'info';
}

const getReviewerChipColor = (
  requiredCount: number,
  approvedCount: number,
  hasRejectedReviewer: boolean,
): 'default' | 'success' | 'error' | 'warning' => {
  if (requiredCount === 0) return 'default';
  if (approvedCount === requiredCount) return 'success';
  if (hasRejectedReviewer) return 'error';
  return 'warning';
};

const getCommentChipColor = (
  activeThreads: number,
  totalComments: number,
): 'success' | 'warning' | 'error' => {
  if (activeThreads === 0) return 'success';
  if (totalComments > 0 && activeThreads / totalComments <= 0.3) return 'warning';
  return 'error';
};

const patchCommentLike = (
  comments: PullRequestComment[],
  updatedComment: PullRequestComment,
): PullRequestComment[] =>
  comments.map((comment) => {
    if (comment.id === updatedComment.id) {
      return {
        ...comment,
        likedByCurrentUser: updatedComment.likedByCurrentUser,
        likeCount: updatedComment.likeCount,
      };
    }
    return { ...comment, replies: patchCommentLike(comment.replies, updatedComment) };
  });

const hasVisibleComment = (comments: PullRequestComment[]): boolean =>
  comments.some((comment) => !comment.deleted || hasVisibleComment(comment.replies));

const threadParentTimestamp = (thread: PullRequestCommentThread): number => {
  const parentComment = thread.comments.find((comment) =>
    comment.parentCommentId === null || comment.parentCommentId === 0);
  if (!parentComment?.publishedDate) return Number.NEGATIVE_INFINITY;
  const timestamp = Date.parse(parentComment.publishedDate);
  return Number.isNaN(timestamp) ? Number.NEGATIVE_INFINITY : timestamp;
};

const isResolvedThread = (thread: PullRequestCommentThread | undefined): boolean =>
  ['resolved', 'fixed', 'closed'].includes(thread?.status?.toLowerCase() ?? '');

const patchCommentThread = (
  previous: PullRequestComments,
  updatedThread: PullRequestCommentThread,
): PullRequestComments => {
  const existingThread = previous.threads.find((thread) => thread.id === updatedThread.id);
  const includeUpdatedThread = hasVisibleComment(updatedThread.comments);
  const nextThreads = previous.threads.filter((thread) => thread.id !== updatedThread.id);
  if (includeUpdatedThread) {
    nextThreads.push(updatedThread);
  }
  nextThreads.sort((left, right) => {
    const leftTimestamp = threadParentTimestamp(left);
    const rightTimestamp = threadParentTimestamp(right);
    if (leftTimestamp === rightTimestamp) return 0;
    if (leftTimestamp === Number.NEGATIVE_INFINITY) return 1;
    if (rightTimestamp === Number.NEGATIVE_INFINITY) return -1;
    return rightTimestamp - leftTimestamp;
  });

  const threadCountDelta = Number(includeUpdatedThread) - Number(Boolean(existingThread));
  const activeThreadDelta = Number(includeUpdatedThread && updatedThread.status?.toLowerCase() === 'active')
    - Number(existingThread?.status?.toLowerCase() === 'active');
  const resolvedThreadDelta = Number(includeUpdatedThread && isResolvedThread(updatedThread))
    - Number(isResolvedThread(existingThread));

  return {
    ...previous,
    totalComments: previous.totalComments + threadCountDelta,
    activeThreads: previous.activeThreads + activeThreadDelta,
    resolvedThreads: previous.resolvedThreads + resolvedThreadDelta,
    threads: nextThreads,
  };
};

/**
 * Unified "Info" cell used in every PR table.
 *
 * On mount it eagerly fetches:
 *   1. Policy evaluations — passed to PRMergeStatusBadge so the status icon
 *      updates immediately without waiting for the user to click.
 *   2. Linked work items — count shown inline; full list available in the popover.
 *   3. Comment threads — counts shown inline and full conversations in the drawer.
 *
 * Visual layout (compact, all in one cell):
 *   [StatusIcon] [AC-icon?] [WorkItemCount?]   [RefreshButton?]
 */
const PRInfoCell: React.FC<PRInfoCellProps> = ({
  pr, onRefresh, refreshing = false, showRefreshButton = false, detailsIcon = 'reviewers',
}) => {
  const [workItems,        setWorkItems]        = useState<WorkItem[] | null>(null);
  const [workItemsLoading, setWorkItemsLoading] = useState(false);
  const [policies,         setPolicies]         = useState<PolicyEvaluation[] | null>(null);
  const [comments,         setComments]         = useState<PullRequestComments | null>(null);
  const [commentsLoading,  setCommentsLoading]  = useState(false);
  const [commentsError,    setCommentsError]    = useState(false);
  const [commentStatusFilter, setCommentStatusFilter] = useState<CommentStatusFilter>('active');

  // Controlled popover anchor — shared by status badge, AC icon, and link icon
  const [popoverAnchor, setPopoverAnchor] = useState<HTMLElement | null>(null);
  const [commentsRefreshKey, setCommentsRefreshKey] = useState(0);
  const [linkedDataRefreshKey, setLinkedDataRefreshKey] = useState(0);
  const [commentsDrawerOpen, setCommentsDrawerOpen] = useState(false);

  // ── Eager fetch on mount ────────────────────────────────────────────────
  useEffect(() => {
    let alive = true;

    setWorkItems(null);
    setPolicies(null);
    setWorkItemsLoading(true);
    fetchWorkItems(pr.id)
      .then((items) => { if (alive) setWorkItems(items); })
      .catch(() => { if (alive) setWorkItems([]); })
      .finally(() => { if (alive) setWorkItemsLoading(false); });

    fetchPolicyEvaluations(pr.id)
      .then((evals) => { if (alive) setPolicies(evals); })
      .catch(() => { if (alive) setPolicies([]); });

    return () => { alive = false; };
  }, [pr.id, linkedDataRefreshKey]);

  useEffect(() => {
    let alive = true;
    setComments(null);
    setCommentsError(false);
    setCommentsLoading(true);
    fetchPullRequestComments(pr.id)
      .then((result) => { if (alive) setComments(result); })
      .catch(() => { if (alive) setCommentsError(true); })
      .finally(() => { if (alive) setCommentsLoading(false); });

    return () => { alive = false; };
  }, [pr.id, commentsRefreshKey]);

  const workItemCount = workItems?.length ?? 0;
  const autoComplete  = pr.mergeInfo.autoCompleteSetBy;
  const isCompleted = pr.status.toLowerCase() === 'completed';
  const required = (pr.mergeInfo.reviewers ?? []).filter((reviewer) => reviewer.required);
  const approvedRequired = required.filter(
    (reviewer) => reviewer.vote === 'Approved' || reviewer.vote === 'ApprovedWithSuggestions',
  ).length;
  const reviewerChipColor = getReviewerChipColor(
    required.length,
    approvedRequired,
    required.some((reviewer) => reviewer.vote === 'Rejected'),
  );

  const handleOpenPopover = (e: React.MouseEvent<HTMLElement>) => {
    e.stopPropagation();
    setPopoverAnchor(e.currentTarget);
  };
  const handleClosePopover = () => setPopoverAnchor(null);
  const handleCommentStatusClick = (statusFilter: CommentStatusFilter = 'active') => {
    setPopoverAnchor(null);
    setCommentStatusFilter(statusFilter);
    setCommentsDrawerOpen(true);
  };
  const handleCommentsChipClick = (e: React.MouseEvent<HTMLElement>) => {
    e.stopPropagation();
    handleCommentStatusClick();
  };
  const handleRefresh = () => {
    setCommentsRefreshKey((key) => key + 1);
    setLinkedDataRefreshKey((key) => key + 1);
    onRefresh?.();
  };

  return (
    <Box display="flex" alignItems="center" gap={0.5} flexWrap="nowrap">
      <Tooltip title="PR details" placement="top">
        <IconButton
          size="small"
          onClick={handleOpenPopover}
          aria-label="View PR details"
          sx={{ p: 0.25, flexShrink: 0, color: '#1976d2' }}
        >
          <InfoOutlinedIcon sx={{ fontSize: 18 }} />
        </IconButton>
      </Tooltip>

      {/* ── Main status badge (controlled anchor) ── */}
      <PRMergeStatusBadge
        mergeInfo={pr.mergeInfo}
        prId={pr.id}
        targetBranch={pr.targetBranch}
        showStatusIcon={!isCompleted}
        isCompleted={isCompleted}
        preloadedPolicies={policies}
        preloadedWorkItems={workItems}
        preloadedComments={comments}
        commentsLoading={commentsLoading}
        commentsError={commentsError}
        onCommentStatusClick={handleCommentStatusClick}
        onRefresh={handleRefresh}
        refreshing={refreshing}
        controlledAnchor={popoverAnchor}
        onBadgeClick={handleOpenPopover}
        onBadgeClose={handleClosePopover}
      />

      {/* ── Auto-complete indicator — click opens same popover ── */}
      {!isCompleted && autoComplete && (
        <Tooltip title={`Auto-complete enabled by ${autoComplete}`} placement="top">
          <Box component="span" onClick={handleOpenPopover} sx={{ display: 'flex', cursor: 'pointer', flexShrink: 0 }}>
            <PlayCircleIcon sx={{ fontSize: 16, color: '#7b1fa2' }} />
          </Box>
        </Tooltip>
      )}

      {/* ── Work-item count — click opens same popover ── */}
      {workItemsLoading && (
        <CircularProgress size={12} sx={{ flexShrink: 0 }} />
      )}
      {!workItemsLoading && workItemCount > 0 && (
        <Tooltip title={`${workItemCount} linked work item${workItemCount === 1 ? '' : 's'} — click for details`} placement="top">
          <Badge
            badgeContent={workItemCount}
            color="default"
            onClick={handleOpenPopover}
            sx={{
              flexShrink: 0,
              cursor: 'pointer',
              '& .MuiBadge-badge': {
                fontSize: '0.55rem',
                minWidth: 14,
                height: 14,
                right: -2,
                top: -2,
                bgcolor: 'primary.main',
                color: 'white',
              },
            }}
          >
            <LinkIcon sx={{ fontSize: 16, color: 'primary.main' }} />
          </Badge>
        </Tooltip>
      )}
      {!workItemsLoading && workItemCount === 0 && (
        <Tooltip title="No linked work items — click for details" placement="top">
          <Box component="span" onClick={handleOpenPopover} sx={{ display: 'flex', cursor: 'pointer', flexShrink: 0, opacity: 0.4 }}>
            <LinkIcon sx={{ fontSize: 16, color: 'text.disabled' }} />
          </Box>
        </Tooltip>
      )}

      {detailsIcon !== 'info' && required.length > 0 ? (
        <Tooltip title={`Required reviewers: ${approvedRequired}/${required.length} approved`} placement="top">
          <Chip
            icon={<PeopleAltIcon sx={{ fontSize: '14px !important' }} />}
            label={`${approvedRequired}/${required.length}`}
            size="small"
            color={reviewerChipColor}
            variant={approvedRequired === required.length ? 'filled' : 'outlined'}
            onClick={handleOpenPopover}
            sx={{
              height: 18,
              fontSize: '0.6rem',
              fontWeight: 700,
              cursor: 'pointer',
              flexShrink: 0,
              ml: 0.5,
              '& .MuiChip-label': { px: 0.5 },
              '& .MuiChip-icon': { ml: 0.25 },
            }}
          />
        </Tooltip>
      ) : null}

      {comments && comments.totalComments > 0 && (
        <Tooltip
          title={`${comments.activeThreads} active / ${comments.totalComments} total comments — click to view`}
          placement="top"
        >
          <Chip
            icon={<CommentIcon sx={{ fontSize: '14px !important' }} />}
            label={`${comments.activeThreads}/${comments.totalComments}`}
            size="small"
            color={getCommentChipColor(comments.activeThreads, comments.totalComments)}
            variant={
              comments.activeThreads === 0
                || comments.activeThreads / comments.totalComments > 0.3
                ? 'filled'
                : 'outlined'
            }
            onClick={handleCommentsChipClick}
            sx={{
              height: 18,
              fontSize: '0.6rem',
              fontWeight: 700,
              cursor: 'pointer',
              flexShrink: 0,
              ml: 0.5,
              '& .MuiChip-label': { px: 0.5 },
              '& .MuiChip-icon': { ml: 0.25 },
            }}
          />
        </Tooltip>
      )}

      {/* ── Optional inline refresh button ── */}
      {showRefreshButton && onRefresh && (
        <Tooltip title="Refresh this PR" placement="top">
          <span>
            <IconButton
              size="small"
              color="primary"
              onClick={(e) => { e.stopPropagation(); handleRefresh(); }}
              disabled={refreshing}
              sx={{ p: 0.25, ml: 0.5, flexShrink: 0 }}
            >
              {refreshing
                ? <CircularProgress size={12} />
                : <RefreshIcon sx={{ fontSize: 16 }} />}
            </IconButton>
          </span>
        </Tooltip>
      )}

      <PullRequestCommentsDrawer
        open={commentsDrawerOpen}
        initialStatusFilter={commentStatusFilter}
        onClose={() => setCommentsDrawerOpen(false)}
        pullRequest={pr}
        comments={comments}
        loading={commentsLoading}
        error={commentsError}
        onCommentSubmitted={() => setCommentsRefreshKey((key) => key + 1)}
        onCommentThreadUpdated={(updatedThread) => {
          setComments((previous) => previous && patchCommentThread(previous, updatedThread));
        }}
        onCommentLikeUpdated={(threadId, updatedComment) => {
          setComments((previous) => previous && ({
            ...previous,
            threads: previous.threads.map((thread) => thread.id === threadId
              ? { ...thread, comments: patchCommentLike(thread.comments, updatedComment) }
              : thread),
          }));
        }}
        onRefreshComments={() => setCommentsRefreshKey((key) => key + 1)}
      />
    </Box>
  );
};

export default PRInfoCell;
