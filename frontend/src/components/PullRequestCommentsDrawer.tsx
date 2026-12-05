import React, { useMemo, useState } from 'react';
import {
  Avatar,
  Alert,
  Box,
  Button,
  ButtonBase,
  Chip,
  Collapse,
  CircularProgress,
  Divider,
  Drawer,
  FormControl,
  IconButton,
  InputLabel,
  Link,
  MenuItem,
  Paper,
  Select,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import CloseIcon from '@mui/icons-material/Close';
import ExpandMoreIcon from '@mui/icons-material/ExpandMore';
import ForumOutlinedIcon from '@mui/icons-material/ForumOutlined';
import RefreshIcon from '@mui/icons-material/Refresh';
import SendIcon from '@mui/icons-material/Send';
import { addPullRequestComment } from '../api/pullRequestApi';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import type { PullRequest, PullRequestComment, PullRequestComments } from '../types/PullRequest';

type StatusFilter = 'all' | 'active' | 'resolved';
const STATUS_FILTERS: StatusFilter[] = ['all', 'active', 'resolved'];

interface PullRequestCommentsDrawerProps {
  open: boolean;
  onClose: () => void;
  pullRequest: Pick<PullRequest, 'id' | 'title' | 'repositoryName' | 'targetBranch' | 'url'>;
  comments: PullRequestComments | null;
  loading: boolean;
  error: boolean;
  onCommentSubmitted: () => void;
  onRefreshComments: () => void;
}

interface CommentComposerProps {
  label: string;
  submitLabel: string;
  value: string;
  onChange: (value: string) => void;
  onSubmit: () => void;
  submitting: boolean;
  error: string;
}

const CommentComposer: React.FC<CommentComposerProps> = ({
  label, submitLabel, value, onChange, onSubmit, submitting, error,
}) => {
  const [previewEnabled, setPreviewEnabled] = useState(false);

  return (
    <Box>
      <TextField
        fullWidth
        multiline
        minRows={2}
        maxRows={8}
        size="small"
        label={label}
        placeholder="Write Markdown…"
        value={value}
        disabled={submitting}
        onChange={(event) => onChange(event.target.value)}
      />
      {previewEnabled && (
        <Paper
          variant="outlined"
          sx={{
            minHeight: 76,
            mt: 1,
            p: 1.5,
            bgcolor: '#fff',
            borderColor: 'grey.300',
          }}
        >
          <Typography variant="caption" color="text.secondary" fontWeight={700}>
            Markdown preview
          </Typography>
          {value.trim()
            ? <MarkdownContent content={value} />
            : <Typography variant="body2" color="text.secondary" mt={0.5}>Nothing to preview yet.</Typography>}
        </Paper>
      )}
      {error && <Alert severity="error" sx={{ mt: 1 }}>{error}</Alert>}
      <Box display="flex" alignItems="center" justifyContent="flex-end" gap={1} mt={1}>
        <Stack direction="row" alignItems="center" spacing={0.75}>
          <Typography variant="caption" fontWeight={700} color="text.secondary">
            Preview
          </Typography>
          <ButtonBase
            role="switch"
            aria-checked={previewEnabled}
            aria-label="Toggle Markdown preview"
            onClick={() => setPreviewEnabled((enabled) => !enabled)}
            sx={{
              position: 'relative',
              width: 76,
              height: 30,
              flexShrink: 0,
              border: '1px solid',
              borderColor: previewEnabled ? '#00796b' : '#cbd5e1',
              borderRadius: 999,
              bgcolor: previewEnabled ? '#00796b' : '#e9eef5',
              color: previewEnabled ? '#fff' : '#526174',
              transition: 'background-color 160ms ease, border-color 160ms ease',
              '&:focus-visible': {
                outline: '3px solid',
                outlineColor: 'primary.main',
                outlineOffset: 2,
              },
              '&:hover': {
                bgcolor: previewEnabled ? '#00695c' : '#dfe6ef',
              },
            }}
          >
            <Typography
              component="span"
              variant="caption"
              fontWeight={800}
              sx={{
                position: 'absolute',
                left: previewEnabled ? 8 : 'auto',
                right: previewEnabled ? 'auto' : 7,
                fontSize: 9,
                letterSpacing: 0.25,
                lineHeight: 1,
              }}
            >
              {previewEnabled ? 'ON' : 'OFF'}
            </Typography>
            <Box
              sx={{
                position: 'absolute',
                top: 3,
                left: previewEnabled ? 'calc(100% - 25px)' : 3,
                width: 22,
                height: 22,
                borderRadius: '50%',
                bgcolor: '#fff',
                boxShadow: '0 1px 3px rgba(15,23,42,0.22)',
                transition: 'left 160ms ease',
              }}
            />
          </ButtonBase>
        </Stack>
        <Button
          size="small"
          variant="contained"
          endIcon={submitting ? <CircularProgress size={14} color="inherit" /> : <SendIcon />}
          disabled={!value.trim() || submitting}
          onClick={onSubmit}
        >
          {submitLabel}
        </Button>
      </Box>
    </Box>
  );
};

const isStatusFilter = (value: string): value is StatusFilter =>
  STATUS_FILTERS.some((filter) => filter === value);

const normalizeStatus = (status: string | null): string | null => {
  const normalized = status?.toLowerCase() ?? null;
  return normalized === 'fixed' || normalized === 'closed' ? 'resolved' : normalized;
};

const filterCommentTree = (
  comment: PullRequestComment,
  authorFilter: string,
): PullRequestComment | null => {
  return authorFilter === 'all' || comment.author === authorFilter ? comment : null;
};

const collectAuthors = (comments: PullRequestComments | null): string[] => {
  const authors = new Set<string>();
  comments?.threads.forEach((thread) => thread.comments.forEach((comment) => authors.add(comment.author)));
  return Array.from(authors).sort((a, b) => a.localeCompare(b));
};

const buildDiscussionUrl = (pullRequestUrl: string, threadId: number): string =>
  `${pullRequestUrl}${pullRequestUrl.includes('?') ? '&' : '?'}discussionId=${threadId}`;

const MetadataLink: React.FC<{ label: string; value: string; href: string | null }> = ({
  label, value, href,
}) => (
  <Box
    sx={{
      display: 'flex',
      alignItems: 'center',
      gap: 0.5,
      px: 1,
      py: 0.5,
      borderRadius: 1,
      bgcolor: 'rgba(255,255,255,0.72)',
      border: '1px solid',
      borderColor: 'rgba(25, 70, 130, 0.12)',
      minWidth: 0,
    }}
  >
    <Typography variant="caption" fontWeight={700} color="text.secondary">
      {label}
    </Typography>
    {href ? (
      <Link
        href={href}
        target="_blank"
        rel="noopener noreferrer"
        variant="caption"
        fontWeight={600}
        underline="hover"
        sx={{ overflowWrap: 'anywhere' }}
      >
        {value}
      </Link>
    ) : (
      <Typography variant="caption" fontWeight={600} sx={{ overflowWrap: 'anywhere' }}>
        {value}
      </Typography>
    )}
  </Box>
);

const MarkdownContent: React.FC<{ content: string | null }> = ({ content }) => (
  <Box
    sx={{
      mt: 0.75,
      typography: 'body2',
      overflowWrap: 'anywhere',
      '& p': { my: 0.75 },
      '& p:first-of-type': { mt: 0 },
      '& p:last-child': { mb: 0 },
      '& a': { color: 'primary.main', overflowWrap: 'anywhere' },
      '& ul, & ol': { pl: 2.5 },
      '& blockquote': {
        ml: 0,
        pl: 1.5,
        borderLeft: '3px solid',
        borderColor: 'divider',
        color: 'text.secondary',
      },
      '& pre': {
        p: 1.25,
        overflowX: 'auto',
        borderRadius: 1,
        bgcolor: 'grey.900',
        color: 'common.white',
      },
      '& :not(pre) > code': {
        px: 0.5,
        py: 0.15,
        borderRadius: 0.5,
        bgcolor: 'action.hover',
      },
      '& table': { borderCollapse: 'collapse', display: 'block', overflowX: 'auto' },
      '& th, & td': { p: 0.75, border: '1px solid', borderColor: 'divider' },
    }}
  >
    <ReactMarkdown remarkPlugins={[remarkGfm]}>{content ?? ''}</ReactMarkdown>
  </Box>
);

const PullRequestCommentsDrawer: React.FC<PullRequestCommentsDrawerProps> = ({
  open, onClose, pullRequest, comments, loading, error, onCommentSubmitted, onRefreshComments,
}) => {
  const [statusFilter, setStatusFilter] = useState<StatusFilter>('all');
  const [authorFilter, setAuthorFilter] = useState('all');
  const [collapsedCommentIds, setCollapsedCommentIds] = useState<Set<number>>(() => new Set());
  const [replyDrafts, setReplyDrafts] = useState<Record<number, string>>({});
  const [replyErrors, setReplyErrors] = useState<Record<number, string>>({});
  const [submittingThreadIds, setSubmittingThreadIds] = useState<Set<number>>(() => new Set());
  const [newCommentOpen, setNewCommentOpen] = useState(false);
  const [newCommentDraft, setNewCommentDraft] = useState('');
  const [newCommentError, setNewCommentError] = useState('');
  const [creatingComment, setCreatingComment] = useState(false);
  const authors = useMemo(() => collectAuthors(comments), [comments]);
  const repositoryUrl = /\/pullrequest\/\d+\/?$/i.test(pullRequest.url)
    ? pullRequest.url.replace(/\/pullrequest\/\d+\/?$/i, '')
    : null;
  const targetBranchUrl = repositoryUrl && pullRequest.targetBranch
    ? `${repositoryUrl}?version=GB${encodeURIComponent(pullRequest.targetBranch)}`
    : null;
  const visibleComments = useMemo(() => {
    if (!comments) return [];

    return comments.threads.flatMap((thread) => {
      if (statusFilter !== 'all' && normalizeStatus(thread.status) !== statusFilter) return [];
      return thread.comments.flatMap((comment) => {
        const filtered = filterCommentTree(comment, authorFilter);
        return filtered ? [{ threadId: thread.id, status: thread.status, comment: filtered }] : [];
      });
    });
  }, [comments, statusFilter, authorFilter]);
  const visibleCommentCount = visibleComments.length;

  const toggleComment = (commentId: number) => {
    setCollapsedCommentIds((previous) => {
      const next = new Set(previous);
      if (next.has(commentId)) next.delete(commentId);
      else next.add(commentId);
      return next;
    });
  };

  const submitReply = async (threadId: number) => {
    const content = replyDrafts[threadId]?.trim();
    if (!content || submittingThreadIds.has(threadId)) return;

    setReplyErrors((previous) => ({ ...previous, [threadId]: '' }));
    setSubmittingThreadIds((previous) => new Set(previous).add(threadId));
    try {
      await addPullRequestComment({ pullRequestId: pullRequest.id, threadId, content });
      setReplyDrafts((previous) => ({ ...previous, [threadId]: '' }));
      onCommentSubmitted();
    } catch (submitError) {
      const message = submitError instanceof Error ? submitError.message : 'Could not send the reply.';
      setReplyErrors((previous) => ({ ...previous, [threadId]: `Could not send reply: ${message}` }));
    } finally {
      setSubmittingThreadIds((previous) => {
        const next = new Set(previous);
        next.delete(threadId);
        return next;
      });
    }
  };

  const submitNewComment = async () => {
    const content = newCommentDraft.trim();
    if (!content || creatingComment) return;

    setNewCommentError('');
    setCreatingComment(true);
    try {
      await addPullRequestComment({ pullRequestId: pullRequest.id, content });
      setNewCommentDraft('');
      setNewCommentOpen(false);
      onCommentSubmitted();
    } catch (submitError) {
      const message = submitError instanceof Error ? submitError.message : 'Could not create the comment.';
      setNewCommentError(`Could not create comment: ${message}`);
    } finally {
      setCreatingComment(false);
    }
  };

  const renderReply = (comment: PullRequestComment, threadId: number, depth = 0): React.ReactNode => (
    <Paper
      key={comment.id}
      variant="outlined"
      sx={{
        p: 1.25,
        mt: 1,
        ml: 1.5 + depth * 1.5,
        bgcolor: depth % 2 === 0 ? '#f5f8ff' : '#f6fbfa',
        borderColor: 'grey.200',
      }}
    >
      <Typography variant="subtitle2" fontWeight={700} sx={{ overflowWrap: 'anywhere' }}>
        {comment.author}
      </Typography>
      {pullRequest.url ? (
        <Link
          href={buildDiscussionUrl(pullRequest.url, threadId)}
          target="_blank"
          rel="noopener noreferrer"
          variant="caption"
          underline="hover"
        >
          Reply #{comment.id}
        </Link>
      ) : (
        <Typography variant="caption" color="text.secondary">Reply #{comment.id}</Typography>
      )}
      <MarkdownContent content={comment.content} />
      {comment.replies.map((reply) => renderReply(reply, threadId, depth + 1))}
    </Paper>
  );

  return (
    <Drawer
      anchor="right"
      open={open}
      onClose={onClose}
      slotProps={{ paper: { sx: { width: { xs: '100%', sm: 560 }, maxWidth: '100vw' } } }}
    >
      <Box sx={{ display: 'flex', flexDirection: 'column', height: '100%', bgcolor: '#f3f6fb' }}>
        <Box
          sx={{
            p: 2,
            background: 'linear-gradient(120deg, #eaf2ff 0%, #e8f7f5 100%)',
            borderBottom: '1px solid',
            borderColor: 'primary.light',
          }}
        >
          <Box display="flex" alignItems="flex-start" justifyContent="space-between" gap={1}>
            <Box minWidth={0}>
              <Typography variant="overline" color="primary.dark">Pull request comments</Typography>
              <Link
                href={pullRequest.url}
                target="_blank"
                rel="noopener noreferrer"
                variant="subtitle1"
                fontWeight={700}
                underline="hover"
                sx={{ display: 'block', overflowWrap: 'anywhere', color: 'text.primary' }}
              >
                {pullRequest.title}
              </Link>
              <Stack direction="row" flexWrap="wrap" gap={0.75} mt={1}>
                <MetadataLink label="PR" value={`#${pullRequest.id}`} href={pullRequest.url} />
                <MetadataLink label="Repo" value={pullRequest.repositoryName} href={repositoryUrl} />
                <MetadataLink
                  label="Target branch"
                  value={pullRequest.targetBranch || 'Unavailable'}
                  href={targetBranchUrl}
                />
              </Stack>
            </Box>
            <IconButton size="small" aria-label="Close comments" onClick={onClose}>
              <CloseIcon fontSize="small" />
            </IconButton>
          </Box>

          <Stack direction={{ xs: 'column', sm: 'row' }} spacing={1} mt={2}>
            <FormControl size="small" fullWidth>
              <InputLabel id="comment-status-filter-label">Status</InputLabel>
              <Select
                labelId="comment-status-filter-label"
                value={statusFilter}
                label="Status"
                onChange={(event) => {
                  const value = event.target.value;
                  if (isStatusFilter(value)) setStatusFilter(value);
                }}
              >
                <MenuItem value="all">All statuses</MenuItem>
                <MenuItem value="active">Active</MenuItem>
                <MenuItem value="resolved">Resolved</MenuItem>
              </Select>
            </FormControl>
            <FormControl size="small" fullWidth>
              <InputLabel id="comment-author-filter-label">Author</InputLabel>
              <Select
                labelId="comment-author-filter-label"
                value={authorFilter}
                label="Author"
                onChange={(event) => setAuthorFilter(event.target.value)}
              >
                <MenuItem value="all">All authors</MenuItem>
                {authors.map((author) => <MenuItem key={author} value={author}>{author}</MenuItem>)}
              </Select>
            </FormControl>
          </Stack>
        </Box>
        <Box
          sx={{
            px: 2,
            py: 1,
            bgcolor: '#edf2fa',
            borderBottom: '1px solid',
            borderColor: 'grey.200',
          }}
        >
          <Stack direction="row" alignItems="center" justifyContent="space-between" gap={1}>
            <Typography variant="caption" color="text.secondary" fontWeight={600}>
              {visibleCommentCount} comment{visibleCommentCount === 1 ? '' : 's'}
            </Typography>
            <Stack direction="row" spacing={0.75}>
              <Button
                size="small"
                startIcon={<RefreshIcon />}
                disabled={loading}
                onClick={onRefreshComments}
              >
                Refresh
              </Button>
              <Button
                size="small"
                variant="contained"
                onClick={() => setNewCommentOpen((isOpen) => !isOpen)}
              >
                {newCommentOpen ? 'Cancel' : 'New comment'}
              </Button>
            </Stack>
          </Stack>
        </Box>

        <Box sx={{ p: 2, overflowY: 'auto', flex: 1 }}>
          {newCommentOpen && (
            <Paper
              variant="outlined"
              sx={{ p: 1.5, mb: 2, bgcolor: '#fff', borderColor: 'primary.light' }}
            >
              <Typography variant="subtitle2" fontWeight={700} mb={1}>
                New pull request comment
              </Typography>
              <CommentComposer
                label="Comment"
                submitLabel="Add comment"
                value={newCommentDraft}
                onChange={(value) => {
                  setNewCommentDraft(value);
                  if (newCommentError) setNewCommentError('');
                }}
                onSubmit={() => { void submitNewComment(); }}
                submitting={creatingComment}
                error={newCommentError}
              />
            </Paper>
          )}
          {loading && (
            <Box display="flex" alignItems="center" justifyContent="center" gap={1} py={4}>
              <CircularProgress size={20} />
              <Typography variant="body2" color="text.secondary">Loading comments…</Typography>
            </Box>
          )}
          {error && (
            <Paper variant="outlined" sx={{ p: 3, textAlign: 'center', bgcolor: '#fff7f5', borderColor: '#f2c4bb' }}>
              <ForumOutlinedIcon sx={{ fontSize: 40, color: 'error.main', mb: 1 }} />
              <Typography variant="subtitle1" fontWeight={700}>Comments couldn’t be loaded</Typography>
              <Typography variant="body2" color="text.secondary">
                Try refreshing this pull request and opening the comments again.
              </Typography>
            </Paper>
          )}
          {!loading && !error && comments && visibleComments.length === 0 && (
            <Paper
              variant="outlined"
              sx={{
                p: 4,
                mt: 3,
                textAlign: 'center',
                bgcolor: '#fff',
                borderStyle: 'dashed',
                borderColor: 'primary.light',
              }}
            >
              <Avatar sx={{ width: 58, height: 58, mx: 'auto', mb: 1.5, bgcolor: '#eaf2ff', color: 'primary.main' }}>
                <ForumOutlinedIcon fontSize="large" />
              </Avatar>
              <Typography variant="h6" fontWeight={700}>No comments found</Typography>
              <Typography variant="body2" color="text.secondary" mt={0.5}>
                {statusFilter === 'all' && authorFilter === 'all'
                  ? 'There are no comments on this pull request yet.'
                  : 'No comments match these filters. Try another status or author.'}
              </Typography>
            </Paper>
          )}
          {!loading && !error && visibleComments.map(({ threadId, status, comment }) => {
            const collapsed = collapsedCommentIds.has(comment.id);
            const resolved = normalizeStatus(status) === 'resolved';
            return (
              <Paper
                key={`${threadId}-${comment.id}`}
                variant="outlined"
                sx={{
                  p: 1.5,
                  mb: 1.5,
                  bgcolor: resolved ? '#f0faf3' : '#fffaf0',
                  borderColor: resolved ? '#b7dfc2' : '#f1d39c',
                }}
              >
                <Box display="flex" alignItems="center" gap={1}>
                  <Avatar
                    sx={{
                      width: 34,
                      height: 34,
                      fontSize: 14,
                      bgcolor: resolved ? '#d9f0df' : '#ffedcc',
                      color: resolved ? '#216e39' : '#945600',
                    }}
                  >
                    {comment.author.trim().charAt(0).toUpperCase() || '?'}
                  </Avatar>
                  <Box minWidth={0} flex={1}>
                    <Typography variant="subtitle2" fontWeight={700} sx={{ overflowWrap: 'anywhere' }}>
                      {comment.author}
                    </Typography>
                    <Stack direction="row" spacing={0.5} alignItems="center">
                      {pullRequest.url ? (
                        <Link
                          href={buildDiscussionUrl(pullRequest.url, threadId)}
                          target="_blank"
                          rel="noopener noreferrer"
                          variant="caption"
                          underline="hover"
                        >
                          Comment #{comment.id}
                        </Link>
                      ) : (
                        <Typography variant="caption" color="text.secondary">
                          Comment #{comment.id}
                        </Typography>
                      )}
                      <Typography variant="caption" color="text.secondary">
                        · Thread #{threadId}
                      </Typography>
                    </Stack>
                  </Box>
                  <Chip
                    label={resolved ? 'Resolved' : 'Active'}
                    size="small"
                    sx={{
                      height: 22,
                      fontWeight: 700,
                      bgcolor: resolved ? '#d9f0df' : '#ffedcc',
                      color: resolved ? '#216e39' : '#945600',
                    }}
                  />
                  <IconButton
                    size="small"
                    aria-label={collapsed ? 'Expand comment' : 'Collapse comment'}
                    onClick={() => toggleComment(comment.id)}
                  >
                    <ExpandMoreIcon
                      sx={{
                        transform: collapsed ? 'rotate(-90deg)' : 'rotate(0deg)',
                        transition: 'transform 150ms ease',
                      }}
                    />
                  </IconButton>
                </Box>
                <Collapse in={!collapsed} unmountOnExit>
                  <Divider sx={{ my: 1.25 }} />
                  <MarkdownContent content={comment.content} />
                  {comment.replies.map((reply) => renderReply(reply, threadId))}
                  <Box sx={{ mt: 1.5, pt: 1.5, borderTop: '1px solid', borderColor: 'grey.200' }}>
                    <CommentComposer
                      label="Reply to this thread"
                      submitLabel="Reply"
                      value={replyDrafts[threadId] ?? ''}
                      onChange={(value) => {
                        setReplyDrafts((previous) => ({ ...previous, [threadId]: value }));
                        if (replyErrors[threadId]) {
                          setReplyErrors((previous) => ({ ...previous, [threadId]: '' }));
                        }
                      }}
                      onSubmit={() => { void submitReply(threadId); }}
                      submitting={submittingThreadIds.has(threadId)}
                      error={replyErrors[threadId] ?? ''}
                    />
                  </Box>
                </Collapse>
              </Paper>
            );
          })}
        </Box>
      </Box>
    </Drawer>
  );
};

export default PullRequestCommentsDrawer;
