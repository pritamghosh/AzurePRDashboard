import React, { useEffect, useMemo, useState } from 'react';
import {
  Avatar,
  Alert,
  Box,
  Button,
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
  Popper,
  Select,
  Stack,
  TextField,
  Typography,
} from '@mui/material';
import CloseIcon from '@mui/icons-material/Close';
import CheckCircleOutlineIcon from '@mui/icons-material/CheckCircleOutline';
import ChecklistIcon from '@mui/icons-material/Checklist';
import ExpandMoreIcon from '@mui/icons-material/ExpandMore';
import FormatBoldIcon from '@mui/icons-material/FormatBold';
import FormatItalicIcon from '@mui/icons-material/FormatItalic';
import FormatListBulletedIcon from '@mui/icons-material/FormatListBulleted';
import FormatListNumberedIcon from '@mui/icons-material/FormatListNumbered';
import ForumOutlinedIcon from '@mui/icons-material/ForumOutlined';
import RefreshIcon from '@mui/icons-material/Refresh';
import ReplayIcon from '@mui/icons-material/Replay';
import SendIcon from '@mui/icons-material/Send';
import {
  addPullRequestComment,
  fetchCurrentUser,
  fetchIdentityById,
  searchIdentities,
  updatePullRequestThreadStatus,
} from '../api/pullRequestApi';
import ReactMarkdown, { defaultUrlTransform } from 'react-markdown';
import remarkGfm from 'remark-gfm';
import type { IdentityInfo, PullRequest, PullRequestComment, PullRequestComments } from '../types/PullRequest';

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
  onCancel: () => void;
  onSubmit: () => void;
  statusAction?: React.ReactNode;
  submitting: boolean;
  error: string;
}

interface MentionQuery {
  start: number;
  end: number;
  query: string;
}

const identityMentionPattern = /@<([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})>/gi;
const identityLookupCache = new Map<string, Promise<IdentityInfo | null>>();
const knownMentionIdentities = new Map<string, IdentityInfo>();

const getIdentityInitials = (displayName: string): string => {
  // Ignore tokens such as "(Contractor)" so annotations do not affect the initials.
  const words = displayName.trim().split(/\s+/)
    .filter((word) => /^[\p{L}\p{N}]/u.test(word));
  if (words.length === 0) {
    return '?';
  }
  if (words.length === 1) {
    const letters = Array.from(words[0]);
    return `${letters[0]}${letters.length > 1 ? letters[letters.length - 1] : ''}`.toUpperCase();
  }
  return `${words[0][0]}${words[words.length - 1][0]}`.toUpperCase();
};

const getKnownMentionIdentities = (value: string): Map<string, IdentityInfo> => {
  const identities = new Map<string, IdentityInfo>();
  for (const match of value.matchAll(identityMentionPattern)) {
    const identity = knownMentionIdentities.get(match[1].toLowerCase());
    if (identity) {
      identities.set(identity.id.toLowerCase(), identity);
    }
  }
  return identities;
};

const displayMentions = (value: string, identities: Map<string, IdentityInfo>): string =>
  value.replace(identityMentionPattern, (mention, id: string) => {
    const displayName = identities.get(id.toLowerCase())?.displayName;
    return displayName ? `@${displayName}` : mention;
  });

const serializeMentions = (value: string, identities: Map<string, IdentityInfo>): string =>
  [...identities.values()]
    .sort((first, second) => second.displayName.length - first.displayName.length)
    .reduce(
      (text, identity) => text.split(`@${identity.displayName}`).join(`@<${identity.id}>`),
      value,
    );

const CommentComposer: React.FC<CommentComposerProps> = ({
  label, submitLabel, value, onChange, onCancel, onSubmit, statusAction, submitting, error,
}) => {
  const [mentionQuery, setMentionQuery] = useState<MentionQuery | null>(null);
  const [suggestions, setSuggestions] = useState<IdentityInfo[]>([]);
  const [activeSuggestionIndex, setActiveSuggestionIndex] = useState(0);
  const [searchingIdentities, setSearchingIdentities] = useState(false);
  const [mentionIdentities, setMentionIdentities] = useState(
    () => getKnownMentionIdentities(value),
  );
  const [editorValue, setEditorValue] = useState(
    () => displayMentions(value, getKnownMentionIdentities(value)),
  );
  const inputRef = React.useRef<HTMLTextAreaElement>(null);
  const query = mentionQuery?.query ?? '';
  const hasMentionQuery = mentionQuery !== null;

  useEffect(() => {
    setMentionIdentities((previous) => {
      const known = getKnownMentionIdentities(value);
      if (known.size === 0) {
        return previous;
      }
      return new Map([...previous, ...known]);
    });
  }, [value]);

  useEffect(() => {
    setEditorValue(displayMentions(value, mentionIdentities));
  }, [value, mentionIdentities]);

  useEffect(() => {
    if (!hasMentionQuery) {
      setSuggestions([]);
      setSearchingIdentities(false);
      return;
    }

    let active = true;
    setSuggestions([]);
    setActiveSuggestionIndex(0);
    setSearchingIdentities(true);
    const timeoutId = window.setTimeout(() => {
      searchIdentities(query)
        .then((matches) => {
          if (active) {
            setSuggestions(matches);
          }
        })
        .catch((searchError: unknown) => {
          if (active) {
            console.warn(`Failed to search identities for "${query}"`, searchError);
          }
        })
        .finally(() => {
          if (active) {
            setSearchingIdentities(false);
          }
        });
    }, 250);

    return () => {
      active = false;
      window.clearTimeout(timeoutId);
    };
  }, [hasMentionQuery, query]);

  const updateMentionQuery = (text: string, cursor: number) => {
    const textBeforeCursor = text.slice(0, cursor);
    const match = /@([^\s@<>]*)$/.exec(textBeforeCursor);
    if (!match) {
      setMentionQuery(null);
      return;
    }
    setMentionQuery({
      start: textBeforeCursor.lastIndexOf('@'),
      end: cursor,
      query: match[1],
    });
  };

  const handleInputChange = (event: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => {
    const nextValue = event.target.value;
    setEditorValue(nextValue);
    onChange(serializeMentions(nextValue, mentionIdentities));
    updateMentionQuery(nextValue, event.target.selectionStart ?? nextValue.length);
  };

  const selectIdentity = (identity: IdentityInfo) => {
    if (!mentionQuery) {
      return;
    }
    const identityKey = identity.id.toLowerCase();
    const nextMentionIdentities = new Map(mentionIdentities);
    nextMentionIdentities.set(identityKey, identity);
    knownMentionIdentities.set(identityKey, identity);
    const visibleMention = `@${identity.displayName} `;
    const nextEditorValue = `${editorValue.slice(0, mentionQuery.start)}${visibleMention}${editorValue.slice(mentionQuery.end)}`;
    const cursor = mentionQuery.start + visibleMention.length;
    setMentionIdentities(nextMentionIdentities);
    setEditorValue(nextEditorValue);
    onChange(serializeMentions(nextEditorValue, nextMentionIdentities));
    setMentionQuery(null);
    setSuggestions([]);
    requestAnimationFrame(() => {
      inputRef.current?.focus();
      inputRef.current?.setSelectionRange(cursor, cursor);
    });
  };

  const toggleMarkdown = (delimiter: '**' | '_' | '`') => {
    const input = inputRef.current;
    if (!input) {
      return;
    }

    const selectionStart = input.selectionStart ?? 0;
    const selectionEnd = input.selectionEnd ?? selectionStart;
    const hasSelection = selectionEnd > selectionStart;
    const rawSelection = editorValue.slice(selectionStart, selectionEnd);
    const selectionIsInCodeBlock = delimiter === '`'
      && editorValue.slice(selectionStart - 4, selectionStart) === '```\n'
      && editorValue.slice(selectionEnd, selectionEnd + 4) === '\n```';
    const codeBlock = delimiter === '`'
      && (rawSelection.includes('\n') || selectionIsInCodeBlock);
    let targetStart = selectionStart;
    let targetEnd = selectionEnd;

    if (hasSelection && codeBlock && !selectionIsInCodeBlock) {
      targetStart = editorValue.lastIndexOf('\n', selectionStart - 1) + 1;
      const lastSelectedCharacter = selectionEnd - 1;
      const endSearchStart = editorValue[lastSelectedCharacter] === '\n'
        ? lastSelectedCharacter
        : selectionEnd;
      const lineEnd = editorValue.indexOf('\n', endSearchStart);
      targetEnd = lineEnd === -1 ? editorValue.length : lineEnd;
    } else if (!hasSelection) {
      const beforeCursor = editorValue.slice(0, selectionStart);
      const afterCursor = editorValue.slice(selectionStart);
      const leftWord = beforeCursor.match(/[\p{L}\p{N}_]+$/u)?.[0] ?? '';
      const rightWord = afterCursor.match(/^[\p{L}\p{N}_]+/u)?.[0] ?? '';
      targetStart -= leftWord.length;
      targetEnd += rightWord.length;
    }

    const selectedText = editorValue.slice(targetStart, targetEnd);
    const opening = codeBlock ? '```\n' : delimiter;
    const closing = codeBlock ? '\n```' : delimiter;
    const wrappedInside = selectedText.length >= opening.length + closing.length
      && selectedText.startsWith(opening)
      && selectedText.endsWith(closing);
    const wrappedOutside = targetStart >= opening.length
      && editorValue.slice(targetStart - opening.length, targetStart) === opening
      && editorValue.slice(targetEnd, targetEnd + closing.length) === closing;

    let nextEditorValue: string;
    let nextSelectionStart: number;
    let nextSelectionEnd: number;

    if (wrappedInside) {
      const unwrappedText = selectedText.slice(opening.length, -closing.length);
      nextEditorValue = `${editorValue.slice(0, targetStart)}${unwrappedText}${editorValue.slice(targetEnd)}`;
      nextSelectionStart = targetStart;
      nextSelectionEnd = targetStart + unwrappedText.length;
    } else if (wrappedOutside) {
      nextEditorValue = `${editorValue.slice(0, targetStart - opening.length)}${selectedText}${editorValue.slice(targetEnd + closing.length)}`;
      if (hasSelection) {
        nextSelectionStart = targetStart - opening.length;
        nextSelectionEnd = nextSelectionStart + selectedText.length;
      } else {
        nextSelectionStart = Math.max(0, selectionStart - opening.length);
        nextSelectionEnd = nextSelectionStart;
      }
    } else if (targetStart < targetEnd) {
      nextEditorValue = `${editorValue.slice(0, targetStart)}${opening}${selectedText}${closing}${editorValue.slice(targetEnd)}`;
      if (hasSelection) {
        nextSelectionStart = targetStart + opening.length;
        nextSelectionEnd = nextSelectionStart + selectedText.length;
      } else {
        nextSelectionStart = selectionStart + opening.length;
        nextSelectionEnd = nextSelectionStart;
      }
    } else {
      nextEditorValue = `${editorValue.slice(0, selectionStart)}${delimiter}${delimiter}${editorValue.slice(selectionEnd)}`;
      nextSelectionStart = selectionStart + delimiter.length;
      nextSelectionEnd = nextSelectionStart;
    }

    setEditorValue(nextEditorValue);
    onChange(serializeMentions(nextEditorValue, mentionIdentities));
    setMentionQuery(null);
    setSuggestions([]);
    requestAnimationFrame(() => {
      inputRef.current?.focus();
      inputRef.current?.setSelectionRange(nextSelectionStart, nextSelectionEnd);
    });
  };

  const toggleList = (listType: 'bullet' | 'numbered' | 'task') => {
    const input = inputRef.current;
    if (!input) {
      return;
    }

    const selectionStart = input.selectionStart ?? 0;
    const selectionEnd = input.selectionEnd ?? selectionStart;
    const hasSelection = selectionEnd > selectionStart;
    const blockStart = editorValue.lastIndexOf('\n', selectionStart - 1) + 1;
    const lastSelectedCharacter = hasSelection ? selectionEnd - 1 : selectionStart;
    const endProbe = hasSelection && editorValue[lastSelectedCharacter] === '\n'
      ? lastSelectedCharacter
      : selectionEnd;
    const nextNewline = editorValue.indexOf('\n', endProbe);
    const blockEnd = nextNewline === -1 ? editorValue.length : nextNewline;
    const originalBlock = editorValue.slice(blockStart, blockEnd);
    const lines = originalBlock.split('\n');
    const markerPattern = listType === 'numbered'
      ? /^([ \t]*)(\d+\. )/
      : listType === 'task'
        ? /^([ \t]*)(- \[ \] )/
        : /^([ \t]*)(- )/;
    const applicableLines = lines.filter((line) => line.trim() || lines.length === 1);
    const allMarked = applicableLines.length > 0
      && applicableLines.every((line) => markerPattern.test(line));

    let cursorLineIndex = 0;
    let cursorLineOffset = 0;
    if (!hasSelection) {
      const beforeCursor = editorValue.slice(blockStart, selectionStart);
      const previousNewline = beforeCursor.lastIndexOf('\n');
      cursorLineIndex = (beforeCursor.match(/\n/g) ?? []).length;
      cursorLineOffset = beforeCursor.length - previousNewline - 1;
    }

    let precedingLineDelta = 0;
    let cursorLineDelta = 0;
    let newBlockLength = 0;
    let numberedLineCount = 0;
    const updatedLines = lines.map((line, index) => {
      const markerMatch = markerPattern.exec(line);
      const applicable = Boolean(line.trim()) || lines.length === 1;
      const listNumber = applicable ? ++numberedLineCount : 0;
      let updatedLine = line;

      if (applicable) {
        if (allMarked) {
          const indentation = markerMatch?.[1] ?? '';
          const markerLength = markerMatch?.[0].length ?? indentation.length;
          updatedLine = line.slice(0, indentation.length) + line.slice(markerLength);
        } else if (listType === 'numbered') {
          const indentation = markerMatch?.[1] ?? line.match(/^[ \t]*/)?.[0] ?? '';
          const content = markerMatch ? line.slice(markerMatch[0].length) : line.slice(indentation.length);
          updatedLine = `${indentation}${listNumber}. ${content}`;
        } else if (!markerMatch) {
          const indentation = line.match(/^[ \t]*/)?.[0] ?? '';
          const marker = listType === 'task' ? '- [ ] ' : '- ';
          updatedLine = `${indentation}${marker}${line.slice(indentation.length)}`;
        }
      }

      const lineDelta = updatedLine.length - line.length;
      if (index < cursorLineIndex) {
        precedingLineDelta += lineDelta;
      } else if (index === cursorLineIndex) {
        const oldMarkerLength = markerMatch?.[2].length ?? 0;
        const newMarkerLength = allMarked
          ? 0
          : listType === 'numbered'
            ? `${listNumber}. `.length
            : listType === 'task'
              ? '- [ ] '.length
              : '- '.length;
        const markerStart = markerMatch?.[1].length ?? line.match(/^[ \t]*/)?.[0].length ?? 0;
        const markerEnd = markerStart + oldMarkerLength;
        cursorLineDelta = cursorLineOffset >= markerEnd
          ? newMarkerLength - oldMarkerLength
          : cursorLineOffset > markerStart
            ? markerStart - cursorLineOffset
            : 0;
      }

      newBlockLength += updatedLine.length + (index < lines.length - 1 ? 1 : 0);
      return updatedLine;
    });
    const nextEditorValue = `${editorValue.slice(0, blockStart)}${updatedLines.join('\n')}${editorValue.slice(blockEnd)}`;
    const nextSelectionStart = hasSelection ? blockStart : selectionStart + precedingLineDelta + cursorLineDelta;
    const nextSelectionEnd = hasSelection ? blockStart + newBlockLength : nextSelectionStart;

    setEditorValue(nextEditorValue);
    onChange(serializeMentions(nextEditorValue, mentionIdentities));
    setMentionQuery(null);
    setSuggestions([]);
    requestAnimationFrame(() => {
      inputRef.current?.focus();
      inputRef.current?.setSelectionRange(nextSelectionStart, nextSelectionEnd);
    });
  };

  return (
    <Box position="relative">
      <TextField
        fullWidth
        multiline
        minRows={2}
        maxRows={8}
        size="small"
        label={label}
        placeholder="Write Markdown…"
        value={editorValue}
        disabled={submitting}
        inputRef={inputRef}
        onChange={handleInputChange}
        onBlur={() => setMentionQuery(null)}
        onClick={() => {
          const input = inputRef.current;
          if (input) {
            updateMentionQuery(input.value, input.selectionStart ?? input.value.length);
          }
        }}
        onKeyUp={(event) => {
          if (!['ArrowDown', 'ArrowUp', 'Enter', 'Escape'].includes(event.key)) {
            const input = inputRef.current;
            if (input) {
              updateMentionQuery(input.value, input.selectionStart ?? input.value.length);
            }
          }
        }}
        onKeyDown={(event) => {
          if (event.key === 'Escape' && mentionQuery) {
            setMentionQuery(null);
            return;
          }
          if (suggestions.length === 0 || !mentionQuery) {
            return;
          }
          if (event.key === 'ArrowDown') {
            event.preventDefault();
            setActiveSuggestionIndex((index) => (index + 1) % suggestions.length);
          } else if (event.key === 'ArrowUp') {
            event.preventDefault();
            setActiveSuggestionIndex((index) => (index - 1 + suggestions.length) % suggestions.length);
          } else if (event.key === 'Enter') {
            event.preventDefault();
            selectIdentity(suggestions[activeSuggestionIndex]);
          }
        }}
      />
      <Popper
        open={Boolean(mentionQuery && (searchingIdentities || suggestions.length > 0))}
        anchorEl={inputRef.current}
        placement="bottom-start"
        sx={{ zIndex: (theme) => theme.zIndex.modal + 1, width: inputRef.current?.clientWidth }}
      >
        <Paper elevation={8} sx={{ maxHeight: 240, overflowY: 'auto', mt: 0.5 }}>
          {searchingIdentities && suggestions.length === 0 && (
            <MenuItem disabled>
              <CircularProgress size={16} sx={{ mr: 1 }} />
              Searching identities…
            </MenuItem>
          )}
          {suggestions.map((identity, index) => (
            <MenuItem
              key={identity.id}
              selected={index === activeSuggestionIndex}
              onMouseDown={(event) => event.preventDefault()}
              onClick={() => selectIdentity(identity)}
              sx={{ display: 'flex', alignItems: 'center', gap: 1, py: 0.75 }}
            >
              <Avatar
                src={identity.imageUrl || undefined}
                alt={identity.displayName}
                sx={{ width: 36, height: 36, flexShrink: 0, fontSize: 13 }}
              >
                {getIdentityInitials(identity.displayName)}
              </Avatar>
              <Box minWidth={0} flex={1}>
                <Typography variant="body2" fontWeight={600} noWrap>
                  {identity.displayName}
                </Typography>
                {identity.email && (
                  <Typography
                    variant="caption"
                    color="text.secondary"
                    sx={{ display: 'block', overflowWrap: 'anywhere' }}
                  >
                    {identity.email}
                  </Typography>
                )}
              </Box>
            </MenuItem>
          ))}
        </Paper>
      </Popper>
      <Box
        display="flex"
        alignItems="center"
        justifyContent="space-between"
        flexWrap="wrap"
        gap={1}
        mt={1}
      >
        <Stack direction="row" alignItems="center" spacing={0.25}>
          <IconButton
            size="small"
            aria-label="Bold"
            title="Bold"
            disabled={submitting}
            onMouseDown={(event) => event.preventDefault()}
            onClick={() => toggleMarkdown('**')}
          >
            <FormatBoldIcon fontSize="small" />
          </IconButton>
          <IconButton
            size="small"
            aria-label="Italic"
            title="Italic"
            disabled={submitting}
            onMouseDown={(event) => event.preventDefault()}
            onClick={() => toggleMarkdown('_')}
          >
            <FormatItalicIcon fontSize="small" />
          </IconButton>
          <IconButton
            size="small"
            aria-label="Inline code"
            title="Inline code"
            disabled={submitting}
            onMouseDown={(event) => event.preventDefault()}
            onClick={() => toggleMarkdown('`')}
          >
            <Typography
              component="span"
              sx={{ fontFamily: 'monospace', fontSize: 12, fontWeight: 700, lineHeight: 1 }}
            >
              {'</>'}
            </Typography>
          </IconButton>
          <IconButton
            size="small"
            aria-label="Bullet list"
            title="Bullet list"
            disabled={submitting}
            onMouseDown={(event) => event.preventDefault()}
            onClick={() => toggleList('bullet')}
          >
            <FormatListBulletedIcon fontSize="small" />
          </IconButton>
          <IconButton
            size="small"
            aria-label="Numbered list"
            title="Numbered list"
            disabled={submitting}
            onMouseDown={(event) => event.preventDefault()}
            onClick={() => toggleList('numbered')}
          >
            <FormatListNumberedIcon fontSize="small" />
          </IconButton>
          <IconButton
            size="small"
            aria-label="Task list"
            title="Task list"
            disabled={submitting}
            onMouseDown={(event) => event.preventDefault()}
            onClick={() => toggleList('task')}
          >
            <ChecklistIcon fontSize="small" />
          </IconButton>
        </Stack>
        <Stack direction="row" alignItems="center" spacing={1}>
          <Button size="small" disabled={submitting} onClick={onCancel}>
            Cancel
          </Button>
          {statusAction}
          <Button
            size="small"
            variant="contained"
            endIcon={submitting ? <CircularProgress size={14} color="inherit" /> : <SendIcon />}
            disabled={!value.trim() || submitting}
            onClick={onSubmit}
          >
            {submitLabel}
          </Button>
        </Stack>
      </Box>
      {value.trim() && (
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
          <MarkdownContent content={value} />
        </Paper>
      )}
      {error && <Alert severity="error" sx={{ mt: 1 }}>{error}</Alert>}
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

let currentUserIdRequest: Promise<string> | null = null;

const fetchCurrentUserId = (): Promise<string> => {
  if (!currentUserIdRequest) {
    currentUserIdRequest = fetchCurrentUser()
      .then((user) => user.id)
      .catch((error: unknown) => {
        currentUserIdRequest = null;
        throw error;
      });
  }
  return currentUserIdRequest;
};

const encodeMarkdownText = (value: string): string =>
  Array.from(value, (character) => {
    const codePoint = character.codePointAt(0);
    return codePoint === undefined ? character : `&#${codePoint};`;
  }).join('');

const fetchIdentityMention = (id: string): Promise<IdentityInfo | null> => {
  const cacheKey = id.toLowerCase();
  const cached = identityLookupCache.get(cacheKey);
  if (cached) {
    return cached;
  }

  const request = (async () => {
    for (let attempt = 0; attempt < 3; attempt += 1) {
      const identity = await fetchIdentityById(id);
      if (identity) {
        knownMentionIdentities.set(cacheKey, identity);
        return identity;
      }
      if (attempt < 2) {
        await new Promise((resolve) => window.setTimeout(resolve, 200));
      }
    }
    return null;
  })();
  identityLookupCache.set(cacheKey, request);
  request.then((identity) => {
    if (!identity) {
      identityLookupCache.delete(cacheKey);
    }
  }).catch(() => identityLookupCache.delete(cacheKey));
  return request;
};

const MarkdownContent: React.FC<{ content: string | null }> = ({ content }) => {
  const source = content ?? '';
  const [resolvedContent, setResolvedContent] = useState(source);

  useEffect(() => {
    let active = true;
    setResolvedContent(source);
    const identityIds = [...new Set(
      Array.from(source.matchAll(identityMentionPattern), (match) => match[1]),
    )];

    if (identityIds.length === 0) {
      setResolvedContent(source);
      return () => {
        active = false;
      };
    }

    const resolveMentions = async () => {
      const [currentUserId, identities] = await Promise.all([
        fetchCurrentUserId().catch((error: unknown) => {
          console.warn('Failed to load the current user for mention highlighting', error);
          return null;
        }),
        Promise.all(identityIds.map(async (id) => {
          try {
            return [id.toLowerCase(), await fetchIdentityMention(id)] as const;
          } catch (error) {
            console.warn(`Failed to resolve Azure DevOps identity ${id}`, error);
            return [id.toLowerCase(), null] as const;
          }
        })),
      ]);
      if (!active) {
        return;
      }

      const displayNames = new Map<string, string>();
      identities.forEach(([id, identity]) => {
        if (identity) {
          displayNames.set(id, identity.displayName);
        }
      });
      setResolvedContent(source.replace(identityMentionPattern, (mention, id: string) => {
        const identityId = id.toLowerCase();
        const displayName = displayNames.get(identityId);
        if (!displayName) {
          return mention;
        }
        const mentionType = identityId === currentUserId?.toLowerCase() ? 'self' : 'other';
        return `[@${encodeMarkdownText(displayName)}](identity-mention-${mentionType}:${identityId})`;
      }));
    };

    void resolveMentions();
    return () => {
      active = false;
    };
  }, [source]);

  return (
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
      <ReactMarkdown
        remarkPlugins={[remarkGfm]}
        urlTransform={(url) => url.startsWith('identity-mention-') ? url : defaultUrlTransform(url)}
        components={{
          a: ({ href, title, children }) => {
            const mentionType = href?.match(/^identity-mention-(self|other):/i)?.[1];
            if (mentionType) {
              return (
                <Box
                  component="span"
                  sx={{
                    color: mentionType.toLowerCase() === 'self' ? 'error.main' : 'primary.main',
                    fontWeight: 700,
                  }}
                >
                  {children}
                </Box>
              );
            }
            return <a href={href} title={title}>{children}</a>;
          },
        }}
      >
        {resolvedContent}
      </ReactMarkdown>
    </Box>
  );
};

const PullRequestCommentsDrawer: React.FC<PullRequestCommentsDrawerProps> = ({
  open, onClose, pullRequest, comments, loading, error, onCommentSubmitted, onRefreshComments,
}) => {
  const [statusFilter, setStatusFilter] = useState<StatusFilter>('all');
  const [authorFilter, setAuthorFilter] = useState('all');
  const [collapsedCommentIds, setCollapsedCommentIds] = useState<Set<number>>(() => new Set());
  const [replyDrafts, setReplyDrafts] = useState<Record<number, string>>({});
  const [replyErrors, setReplyErrors] = useState<Record<number, string>>({});
  const [submittingThreadIds, setSubmittingThreadIds] = useState<Set<number>>(() => new Set());
  const [updatingThreadStatusIds, setUpdatingThreadStatusIds] = useState<Set<number>>(() => new Set());
  const [threadStatusErrors, setThreadStatusErrors] = useState<Record<number, string>>({});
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

  const updateThreadStatus = async (threadId: number, status: 'ACTIVE' | 'RESOLVED') => {
    if (updatingThreadStatusIds.has(threadId)) return;

    setThreadStatusErrors((previous) => ({ ...previous, [threadId]: '' }));
    setUpdatingThreadStatusIds((previous) => new Set(previous).add(threadId));
    try {
      await updatePullRequestThreadStatus(pullRequest.id, threadId, status);
      onCommentSubmitted();
    } catch (statusError) {
      const message = statusError instanceof Error ? statusError.message : 'Could not update the thread status.';
      setThreadStatusErrors((previous) => ({ ...previous, [threadId]: `Could not update thread status: ${message}` }));
    } finally {
      setUpdatingThreadStatusIds((previous) => {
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
      <Box display="flex" alignItems="flex-start" gap={1}>
        <Avatar
          src={comment.authorImageUrl || undefined}
          alt={comment.author}
          sx={{ width: 28, height: 28, flexShrink: 0, fontSize: 12 }}
        >
          {comment.author.trim().charAt(0).toUpperCase() || '?'}
        </Avatar>
        <Box minWidth={0} flex={1}>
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
        </Box>
      </Box>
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
                onClick={() => {
                  if (newCommentOpen) {
                    setNewCommentDraft('');
                    setNewCommentError('');
                  }
                  setNewCommentOpen((isOpen) => !isOpen);
                }}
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
                onCancel={() => {
                  setNewCommentDraft('');
                  setNewCommentError('');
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
                    src={comment.authorImageUrl || undefined}
                    alt={comment.author}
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
                  {threadStatusErrors[threadId] && (
                    <Alert severity="error" sx={{ mb: 1 }}>{threadStatusErrors[threadId]}</Alert>
                  )}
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
                      statusAction={(
                        <Button
                          size="small"
                          startIcon={updatingThreadStatusIds.has(threadId)
                            ? <CircularProgress size={14} color="inherit" />
                            : resolved
                              ? <ReplayIcon />
                              : <CheckCircleOutlineIcon />}
                          disabled={updatingThreadStatusIds.has(threadId)}
                          onClick={() => {
                            void updateThreadStatus(threadId, resolved ? 'ACTIVE' : 'RESOLVED');
                          }}
                        >
                          {resolved ? 'Reactivate' : 'Resolve'}
                        </Button>
                      )}
                      onCancel={() => {
                        setReplyDrafts((previous) => ({ ...previous, [threadId]: '' }));
                        setReplyErrors((previous) => ({ ...previous, [threadId]: '' }));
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
