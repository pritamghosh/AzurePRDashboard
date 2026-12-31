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
  Dialog,
  DialogActions,
  DialogContent,
  DialogContentText,
  DialogTitle,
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
  Tooltip,
  Typography,
} from '@mui/material';
import CloseIcon from '@mui/icons-material/Close';
import CheckCircleOutlineIcon from '@mui/icons-material/CheckCircleOutline';
import ChecklistIcon from '@mui/icons-material/Checklist';
import DeleteOutlineIcon from '@mui/icons-material/DeleteOutline';
import EditOutlinedIcon from '@mui/icons-material/EditOutlined';
import ExpandMoreIcon from '@mui/icons-material/ExpandMore';
import FormatBoldIcon from '@mui/icons-material/FormatBold';
import FormatItalicIcon from '@mui/icons-material/FormatItalic';
import FormatListBulletedIcon from '@mui/icons-material/FormatListBulleted';
import FormatListNumberedIcon from '@mui/icons-material/FormatListNumbered';
import ForumOutlinedIcon from '@mui/icons-material/ForumOutlined';
import RefreshIcon from '@mui/icons-material/Refresh';
import ReplayIcon from '@mui/icons-material/Replay';
import SendIcon from '@mui/icons-material/Send';
import ThumbUpIcon from '@mui/icons-material/ThumbUp';
import ThumbUpOutlinedIcon from '@mui/icons-material/ThumbUpOutlined';
import {
  addPullRequestComment,
  deletePullRequestComment,
  fetchCurrentUser,
  fetchIdentityById,
  likePullRequestComment,
  searchIdentities,
  unlikePullRequestComment,
  updatePullRequestComment,
  updatePullRequestThreadStatus,
} from '../api/pullRequestApi';
import ReactMarkdown, { defaultUrlTransform } from 'react-markdown';
import type { Components } from 'react-markdown';
import remarkGfm from 'remark-gfm';
import type {
  IdentityInfo,
  PullRequest,
  PullRequestComment,
  PullRequestComments,
  PullRequestCommentThread,
} from '../types/PullRequest';

export type CommentStatusFilter = 'all' | 'active' | 'resolved';
const STATUS_FILTERS = new Set<CommentStatusFilter>(['all', 'active', 'resolved']);

const getEmptyCommentsMessage = (statusFilter: CommentStatusFilter, authorFilter: string): string => {
  if (statusFilter === 'all' && authorFilter === 'all') {
    return 'There are no comments on this pull request yet.';
  }

  const selectedFilters: string[] = [];
  if (statusFilter !== 'all') {
    selectedFilters.push(`status "${statusFilter}"`);
  }
  if (authorFilter !== 'all') {
    selectedFilters.push(`author "${authorFilter}"`);
  }
  return `No comments found for ${selectedFilters.join(' and ')}.`;
};

interface PullRequestCommentsDrawerProps {
  open: boolean;
  initialStatusFilter: CommentStatusFilter;
  onClose: () => void;
  pullRequest: Pick<PullRequest, 'id' | 'title' | 'repositoryId' | 'repositoryName' | 'targetBranch' | 'url'>;
  comments: PullRequestComments | null;
  loading: boolean;
  error: boolean;
  onCommentSubmitted: () => void;
  onCommentThreadUpdated: (updatedThread: PullRequestCommentThread) => void;
  onCommentLikeUpdated: (threadId: number, updatedComment: PullRequestComment) => void;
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
const identityMentionHrefPattern = /^identity-mention-(self|other):/i;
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
    const firstLetter = letters.at(0) ?? '';
    const lastLetter = letters.length > 1 ? letters.at(-1) ?? '' : '';
    return `${firstLetter}${lastLetter}`.toUpperCase();
  }
  return `${words.at(0)?.at(0) ?? ''}${words.at(-1)?.at(0) ?? ''}`.toUpperCase();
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

type MarkdownDelimiter = '**' | '_' | '`';
type ListType = 'bullet' | 'numbered' | 'task';

interface MarkdownToggleResult {
  value: string;
  selectionStart: number;
  selectionEnd: number;
}

interface MarkdownTargetRange {
  hasSelection: boolean;
  start: number;
  end: number;
  codeBlock: boolean;
}

const isMarkdownWordCharacter = (character: string): boolean =>
  /^[\p{L}\p{N}_]$/u.test(character);

const getTrailingWordLength = (value: string): number => {
  let length = 0;
  for (const character of value) {
    length = isMarkdownWordCharacter(character) ? length + character.length : 0;
  }
  return length;
};

const getLeadingWordLength = (value: string): number => {
  let length = 0;
  for (const character of value) {
    if (!isMarkdownWordCharacter(character)) {
      break;
    }
    length += character.length;
  }
  return length;
};

const getMarkdownTargetRange = (
  value: string,
  selectionStart: number,
  selectionEnd: number,
  delimiter: MarkdownDelimiter,
): MarkdownTargetRange => {
  const hasSelection = selectionEnd > selectionStart;
  const rawSelection = value.slice(selectionStart, selectionEnd);
  const selectionIsInCodeBlock = delimiter === '`'
    && value.slice(selectionStart - 4, selectionStart) === '```\n'
    && value.slice(selectionEnd, selectionEnd + 4) === '\n```';
  const codeBlock = delimiter === '`'
    && (rawSelection.includes('\n') || selectionIsInCodeBlock);
  let start = selectionStart;
  let end = selectionEnd;

  if (hasSelection && codeBlock && !selectionIsInCodeBlock) {
    start = value.lastIndexOf('\n', selectionStart - 1) + 1;
    const lastSelectedCharacter = selectionEnd - 1;
    const endSearchStart = value[lastSelectedCharacter] === '\n'
      ? lastSelectedCharacter
      : selectionEnd;
    const lineEnd = value.indexOf('\n', endSearchStart);
    end = lineEnd === -1 ? value.length : lineEnd;
  } else if (!hasSelection) {
    const beforeCursor = value.slice(0, selectionStart);
    const afterCursor = value.slice(selectionStart);
    start -= getTrailingWordLength(beforeCursor);
    end += getLeadingWordLength(afterCursor);
  }

  return { hasSelection, start, end, codeBlock };
};

const toggleMarkdownText = (
  value: string,
  selectionStart: number,
  selectionEnd: number,
  delimiter: MarkdownDelimiter,
): MarkdownToggleResult => {
  const target = getMarkdownTargetRange(value, selectionStart, selectionEnd, delimiter);
  const selectedText = value.slice(target.start, target.end);
  const opening = target.codeBlock ? '```\n' : delimiter;
  const closing = target.codeBlock ? '\n```' : delimiter;
  const wrappedInside = selectedText.length >= opening.length + closing.length
    && selectedText.startsWith(opening)
    && selectedText.endsWith(closing);
  const wrappedOutside = target.start >= opening.length
    && value.slice(target.start - opening.length, target.start) === opening
    && value.slice(target.end, target.end + closing.length) === closing;

  if (wrappedInside) {
    const unwrappedText = selectedText.slice(opening.length, -closing.length);
    return {
      value: `${value.slice(0, target.start)}${unwrappedText}${value.slice(target.end)}`,
      selectionStart: target.start,
      selectionEnd: target.start + unwrappedText.length,
    };
  }
  if (wrappedOutside) {
    const nextSelectionStart = target.hasSelection
      ? target.start - opening.length
      : Math.max(0, selectionStart - opening.length);
    const nextSelectionEnd = target.hasSelection
      ? nextSelectionStart + selectedText.length
      : nextSelectionStart;
    return {
      value: `${value.slice(0, target.start - opening.length)}${selectedText}${value.slice(target.end + closing.length)}`,
      selectionStart: nextSelectionStart,
      selectionEnd: nextSelectionEnd,
    };
  }
  if (target.start < target.end) {
    const nextSelectionStart = target.start + opening.length;
    const nextSelectionEnd = target.hasSelection
      ? nextSelectionStart + selectedText.length
      : nextSelectionStart;
    return {
      value: `${value.slice(0, target.start)}${opening}${selectedText}${closing}${value.slice(target.end)}`,
      selectionStart: nextSelectionStart,
      selectionEnd: nextSelectionEnd,
    };
  }

  const nextSelectionStart = selectionStart + delimiter.length;
  return {
    value: `${value.slice(0, selectionStart)}${delimiter}${delimiter}${value.slice(selectionEnd)}`,
    selectionStart: nextSelectionStart,
    selectionEnd: nextSelectionStart,
  };
};

const getListMarkerPattern = (listType: ListType): RegExp => {
  switch (listType) {
    case 'numbered':
      return /^([ \t]*)(\d+\. )/;
    case 'task':
      return /^([ \t]*)(- \[ \] )/;
    default:
      return /^([ \t]*)(- )/;
  }
};

const getLineIndentation = (line: string): string => /^[ \t]*/.exec(line)?.[0] ?? '';

interface UpdatedListLine {
  line: string;
  markerMatch: RegExpExecArray | null;
}

const updateListLine = (
  line: string,
  markerPattern: RegExp,
  listType: ListType,
  listNumber: number,
  applicable: boolean,
  allMarked: boolean,
): UpdatedListLine => {
  const markerMatch = markerPattern.exec(line);
  if (!applicable) {
    return { line, markerMatch };
  }
  if (allMarked) {
    const indentation = markerMatch?.[1] ?? '';
    const markerLength = markerMatch?.[0].length ?? indentation.length;
    return { line: line.slice(0, indentation.length) + line.slice(markerLength), markerMatch };
  }
  if (listType === 'numbered') {
    const indentation = markerMatch?.[1] ?? getLineIndentation(line);
    const content = markerMatch ? line.slice(markerMatch[0].length) : line.slice(indentation.length);
    return { line: `${indentation}${listNumber}. ${content}`, markerMatch };
  }
  if (markerMatch) {
    return { line, markerMatch };
  }
  const indentation = getLineIndentation(line);
  const marker = listType === 'task' ? '- [ ] ' : '- ';
  return { line: `${indentation}${marker}${line.slice(indentation.length)}`, markerMatch };
};

const getNewListMarkerLength = (listType: ListType, listNumber: number, allMarked: boolean): number => {
  if (allMarked) {
    return 0;
  }
  switch (listType) {
    case 'numbered':
      return `${listNumber}. `.length;
    case 'task':
      return '- [ ] '.length;
    default:
      return '- '.length;
  }
};

const getCursorLineDelta = (
  cursorOffset: number,
  markerStart: number,
  oldMarkerLength: number,
  newMarkerLength: number,
): number => {
  const markerEnd = markerStart + oldMarkerLength;
  if (cursorOffset >= markerEnd) {
    return newMarkerLength - oldMarkerLength;
  }
  if (cursorOffset > markerStart) {
    return markerStart - cursorOffset;
  }
  return 0;
};

const toggleListText = (
  value: string,
  selectionStart: number,
  selectionEnd: number,
  listType: ListType,
): MarkdownToggleResult => {
  const hasSelection = selectionEnd > selectionStart;
  const blockStart = value.lastIndexOf('\n', selectionStart - 1) + 1;
  const lastSelectedCharacter = hasSelection ? selectionEnd - 1 : selectionStart;
  const endProbe = hasSelection && value[lastSelectedCharacter] === '\n'
    ? lastSelectedCharacter
    : selectionEnd;
  const nextNewline = value.indexOf('\n', endProbe);
  const blockEnd = nextNewline === -1 ? value.length : nextNewline;
  const lines = value.slice(blockStart, blockEnd).split('\n');
  const markerPattern = getListMarkerPattern(listType);
  const applicableLines = lines.filter((line) => line.trim() || lines.length === 1);
  const allMarked = applicableLines.length > 0
    && applicableLines.every((line) => markerPattern.test(line));
  let cursorLineIndex = 0;
  let cursorLineOffset = 0;

  if (!hasSelection) {
    const beforeCursor = value.slice(blockStart, selectionStart);
    const previousNewline = beforeCursor.lastIndexOf('\n');
    cursorLineIndex = beforeCursor.split('\n').length - 1;
    cursorLineOffset = beforeCursor.length - previousNewline - 1;
  }

  let precedingLineDelta = 0;
  let cursorLineDelta = 0;
  let newBlockLength = 0;
  let numberedLineCount = 0;
  const updatedLines: string[] = [];

  lines.forEach((line, index) => {
    const applicable = Boolean(line.trim()) || lines.length === 1;
    if (applicable) {
      numberedLineCount += 1;
    }
    const listNumber = applicable ? numberedLineCount : 0;
    const updated = updateListLine(line, markerPattern, listType, listNumber, applicable, allMarked);
    updatedLines.push(updated.line);

    const lineDelta = updated.line.length - line.length;
    if (index < cursorLineIndex) {
      precedingLineDelta += lineDelta;
    } else if (index === cursorLineIndex) {
      const oldMarkerLength = updated.markerMatch?.[2].length ?? 0;
      const newMarkerLength = getNewListMarkerLength(listType, listNumber, allMarked);
      const markerStart = updated.markerMatch?.[1].length ?? getLineIndentation(line).length;
      cursorLineDelta = getCursorLineDelta(
        cursorLineOffset, markerStart, oldMarkerLength, newMarkerLength,
      );
    }

    newBlockLength += updated.line.length + (index < lines.length - 1 ? 1 : 0);
  });

  const nextSelectionStart = hasSelection
    ? blockStart
    : selectionStart + precedingLineDelta + cursorLineDelta;
  const nextSelectionEnd = hasSelection ? blockStart + newBlockLength : nextSelectionStart;
  return {
    value: `${value.slice(0, blockStart)}${updatedLines.join('\n')}${value.slice(blockEnd)}`,
    selectionStart: nextSelectionStart,
    selectionEnd: nextSelectionEnd,
  };
};

const transformMarkdownUrl = (url: string): string => {
  if (url.startsWith('identity-mention-')) {
    return url;
  }
  return defaultUrlTransform(url);
};

const MarkdownLink: Components['a'] = ({ href, title, children }) => {
  const mentionType = identityMentionHrefPattern.exec(href ?? '')?.[1];
  if (mentionType) {
    const color = mentionType.toLowerCase() === 'self' ? 'error.main' : 'primary.main';
    return (
      <Box
        component="span"
        sx={{ color, fontWeight: 700 }}
      >
        {children}
      </Box>
    );
  }
  return <a href={href} title={title}>{children}</a>;
};

const markdownComponents: Components = { a: MarkdownLink };

const getThreadStatusIcon = (updating: boolean, resolved: boolean): React.ReactNode => {
  if (updating) {
    return <CircularProgress size={14} color="inherit" />;
  }
  if (resolved) {
    return <ReplayIcon />;
  }
  return <CheckCircleOutlineIcon />;
};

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

  const toggleMarkdown = (delimiter: MarkdownDelimiter) => {
    const input = inputRef.current;
    if (!input) {
      return;
    }

    const selectionStart = input.selectionStart ?? 0;
    const selectionEnd = input.selectionEnd ?? selectionStart;
    const result = toggleMarkdownText(editorValue, selectionStart, selectionEnd, delimiter);
    setEditorValue(result.value);
    onChange(serializeMentions(result.value, mentionIdentities));
    setMentionQuery(null);
    setSuggestions([]);
    requestAnimationFrame(() => {
      inputRef.current?.focus();
      inputRef.current?.setSelectionRange(result.selectionStart, result.selectionEnd);
    });
  };

  const toggleList = (listType: ListType) => {
    const input = inputRef.current;
    if (!input) {
      return;
    }

    const selectionStart = input.selectionStart ?? 0;
    const selectionEnd = input.selectionEnd ?? selectionStart;
    const result = toggleListText(editorValue, selectionStart, selectionEnd, listType);
    setEditorValue(result.value);
    onChange(serializeMentions(result.value, mentionIdentities));
    setMentionQuery(null);
    setSuggestions([]);
    requestAnimationFrame(() => {
      inputRef.current?.focus();
      inputRef.current?.setSelectionRange(result.selectionStart, result.selectionEnd);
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

const isStatusFilter = (value: string): value is CommentStatusFilter =>
  STATUS_FILTERS.has(value as CommentStatusFilter);

const normalizeStatus = (status: string | null): string | null => {
  const normalized = status?.toLowerCase() ?? null;
  return normalized === 'fixed' || normalized === 'closed' ? 'resolved' : normalized;
};

const formatShortRelativeTime = (publishedDate: string | null): string | null => {
  if (!publishedDate) return null;
  const timestamp = Date.parse(publishedDate);
  if (Number.isNaN(timestamp)) return null;

  const elapsedSeconds = Math.max(0, Math.floor((Date.now() - timestamp) / 1000));
  if (elapsedSeconds < 60) return 'now';
  if (elapsedSeconds < 3600) return `${Math.floor(elapsedSeconds / 60)}m ago`;
  if (elapsedSeconds < 86400) return `${Math.floor(elapsedSeconds / 3600)}h ago`;
  if (elapsedSeconds < 604800) return `${Math.floor(elapsedSeconds / 86400)}d ago`;
  if (elapsedSeconds < 2592000) return `${Math.floor(elapsedSeconds / 604800)}w ago`;
  if (elapsedSeconds < 31536000) return `${Math.floor(elapsedSeconds / 2592000)}mo ago`;
  return `${Math.floor(elapsedSeconds / 31536000)}y ago`;
};

const CommentTimestamp: React.FC<{ publishedDate: string | null }> = ({ publishedDate }) => {
  const relativeTime = formatShortRelativeTime(publishedDate);
  if (!relativeTime || !publishedDate) return null;

  return (
    <Tooltip title={new Date(publishedDate).toLocaleString()}>
      <Typography component="span" variant="caption" color="text.secondary">
        {relativeTime}
      </Typography>
    </Tooltip>
  );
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
  currentUserIdRequest ??= fetchCurrentUser()
    .then((user) => user.id)
    .catch((error: unknown) => {
      currentUserIdRequest = null;
      throw error;
    });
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
        urlTransform={transformMarkdownUrl}
        components={markdownComponents}
      >
        {resolvedContent}
      </ReactMarkdown>
    </Box>
  );
};

const PullRequestCommentsDrawer: React.FC<PullRequestCommentsDrawerProps> = ({
  open,
  initialStatusFilter,
  onClose,
  pullRequest,
  comments,
  loading,
  error,
  onCommentSubmitted,
  onCommentThreadUpdated,
  onCommentLikeUpdated,
  onRefreshComments,
}) => {
  const [statusFilter, setStatusFilter] = useState<CommentStatusFilter>(initialStatusFilter);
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
  const [currentUserId, setCurrentUserId] = useState<string | null>(null);
  const [deletingCommentIds, setDeletingCommentIds] = useState<Set<string>>(() => new Set());
  const [likingCommentIds, setLikingCommentIds] = useState<Set<string>>(() => new Set());
  const [commentActionErrors, setCommentActionErrors] = useState<Record<string, string>>({});
  const [commentToDelete, setCommentToDelete] = useState<{ threadId: number; commentId: number } | null>(null);
  const [editingComment, setEditingComment] = useState<{ threadId: number; commentId: number } | null>(null);
  const [editCommentDraft, setEditCommentDraft] = useState('');
  const [editCommentError, setEditCommentError] = useState('');
  const [updatingCommentKeys, setUpdatingCommentKeys] = useState<Set<string>>(() => new Set());
  const commentActionKey = (threadId: number, commentId: number): string => `${threadId}:${commentId}`;
  useEffect(() => {
    if (open) {
      setStatusFilter(initialStatusFilter);
    }
  }, [open, initialStatusFilter]);

  useEffect(() => {
    setCommentActionErrors({});
    setEditCommentError('');
  }, [comments, loading, open]);

  useEffect(() => {
    if (!open) return undefined;
    let active = true;
    fetchCurrentUserId()
      .then((id) => {
        if (active) setCurrentUserId(id);
      })
      .catch((userError: unknown) => {
        console.warn('Failed to load the current user for comment actions', userError);
      });
    return () => {
      active = false;
    };
  }, [open]);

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
  const emptyCommentsMessage = getEmptyCommentsMessage(statusFilter, authorFilter);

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
      const updatedThread = await addPullRequestComment({ pullRequestId: pullRequest.id, threadId, content });
      setReplyDrafts((previous) => ({ ...previous, [threadId]: '' }));
      onCommentThreadUpdated(updatedThread);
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
      const updatedThread = await addPullRequestComment({ pullRequestId: pullRequest.id, content });
      setNewCommentDraft('');
      setNewCommentOpen(false);
      onCommentThreadUpdated(updatedThread);
    } catch (submitError) {
      const message = submitError instanceof Error ? submitError.message : 'Could not create the comment.';
      setNewCommentError(`Could not create comment: ${message}`);
    } finally {
      setCreatingComment(false);
    }
  };

  const isMyComment = (comment: PullRequestComment): boolean =>
    !!currentUserId && comment.authorId?.toLowerCase() === currentUserId.toLowerCase();

  const startEditingComment = (
    comment: PullRequestComment,
    threadId: number,
    isThreadParent = false,
  ) => {
    setEditingComment({ threadId, commentId: comment.id });
    setEditCommentDraft(comment.content ?? '');
    setEditCommentError('');
    if (isThreadParent) {
      setCollapsedCommentIds((previous) => {
        if (!previous.has(comment.id)) return previous;
        const next = new Set(previous);
        next.delete(comment.id);
        return next;
      });
    }
  };

  const cancelEditingComment = () => {
    setEditingComment(null);
    setEditCommentDraft('');
    setEditCommentError('');
  };

  const updateEditedComment = async () => {
    const target = editingComment;
    const content = editCommentDraft.trim();
    if (!target || !content) return;

    const actionKey = commentActionKey(target.threadId, target.commentId);
    if (updatingCommentKeys.has(actionKey)) return;
    setEditCommentError('');
    setUpdatingCommentKeys((previous) => new Set(previous).add(actionKey));
    try {
      const updatedThread = await updatePullRequestComment(
        pullRequest.id, target.threadId, target.commentId, content);
      onCommentThreadUpdated(updatedThread);
      cancelEditingComment();
    } catch (updateError) {
      const message = updateError instanceof Error ? updateError.message : 'Could not update the comment.';
      setEditCommentError(`Could not update comment: ${message}`);
    } finally {
      setUpdatingCommentKeys((previous) => {
        const next = new Set(previous);
        next.delete(actionKey);
        return next;
      });
    }
  };

  const deleteComment = async (threadId: number, commentId: number) => {
    const actionKey = commentActionKey(threadId, commentId);
    if (deletingCommentIds.has(actionKey)) return;

    setCommentActionErrors((previous) => ({ ...previous, [actionKey]: '' }));
    setDeletingCommentIds((previous) => new Set(previous).add(actionKey));
    try {
      const updatedThread = await deletePullRequestComment(pullRequest.id, threadId, commentId);
      setCommentToDelete(null);
      onCommentThreadUpdated(updatedThread);
    } catch (deleteError) {
      const message = deleteError instanceof Error ? deleteError.message : 'Could not delete the comment.';
      setCommentActionErrors((previous) => ({ ...previous, [actionKey]: `Could not delete comment: ${message}` }));
    } finally {
      setDeletingCommentIds((previous) => {
        const next = new Set(previous);
        next.delete(actionKey);
        return next;
      });
    }
  };

  const toggleCommentLike = async (comment: PullRequestComment, threadId: number) => {
    const actionKey = commentActionKey(threadId, comment.id);
    if (likingCommentIds.has(actionKey)) return;
    if (!pullRequest.repositoryId) {
      setCommentActionErrors((previous) => ({
        ...previous,
        [actionKey]: 'Could not update like: Repository ID is unavailable.',
      }));
      return;
    }

    setCommentActionErrors((previous) => ({ ...previous, [actionKey]: '' }));
    setLikingCommentIds((previous) => new Set(previous).add(actionKey));
    try {
      let updatedComment: PullRequestComment;
      if (comment.likedByCurrentUser) {
        updatedComment = await unlikePullRequestComment(
          pullRequest.id, pullRequest.repositoryId, threadId, comment.id);
      } else {
        updatedComment = await likePullRequestComment(
          pullRequest.id, pullRequest.repositoryId, threadId, comment.id);
      }
      onCommentLikeUpdated(threadId, updatedComment);
    } catch (likeError) {
      const message = likeError instanceof Error ? likeError.message : 'Could not update the like.';
      setCommentActionErrors((previous) => ({ ...previous, [actionKey]: `Could not update like: ${message}` }));
    } finally {
      setLikingCommentIds((previous) => {
        const next = new Set(previous);
        next.delete(actionKey);
        return next;
      });
    }
  };

  const renderCommentActions = (
    comment: PullRequestComment,
    threadId: number,
    isThreadParent = false,
  ): React.ReactNode => {
    if (comment.deleted) return null;
    const actionKey = commentActionKey(threadId, comment.id);
    const deleting = deletingCommentIds.has(actionKey);
    const liking = likingCommentIds.has(actionKey);
    const editing = editingComment !== null
      && editingComment.threadId === threadId
      && editingComment.commentId === comment.id;
    const liked = comment.likedByCurrentUser;
    if (editing) return null;
    return (
      <Stack direction="row" spacing={0.25} alignItems="center" flexShrink={0}>
        <Tooltip title={liked ? 'Unlike' : 'Like'}>
          <span>
            <IconButton
              size="small"
              aria-label={`${liked ? 'Unlike' : 'Like'} comment; ${comment.likeCount} likes`}
              disabled={liking}
              onClick={() => { void toggleCommentLike(comment, threadId); }}
              sx={{ color: liked ? '#e6ac00' : 'primary.main' }}
            >
              {liking
                ? <CircularProgress size={16} color="inherit" />
                : liked
                  ? <ThumbUpIcon fontSize="small" />
                  : <ThumbUpOutlinedIcon fontSize="small" />}
              <Typography component="span" variant="caption" sx={{ ml: 0.5 }}>
                {comment.likeCount}
              </Typography>
            </IconButton>
          </span>
        </Tooltip>
        {isMyComment(comment) && (
          <>
            <Tooltip title="Edit">
              <span>
                <IconButton
                  size="small"
                  aria-label="Edit comment"
                  disabled={deleting || liking}
                  onClick={() => startEditingComment(comment, threadId, isThreadParent)}
                >
                  <EditOutlinedIcon fontSize="small" />
                </IconButton>
              </span>
            </Tooltip>
            <Tooltip title="Delete">
              <span>
                <IconButton
                  size="small"
                  color="error"
                  aria-label="Delete comment"
                  disabled={deleting}
                  onClick={() => {
                    setCommentActionErrors((previous) => ({ ...previous, [actionKey]: '' }));
                    setCommentToDelete({ threadId, commentId: comment.id });
                  }}
                >
                  {deleting ? <CircularProgress size={16} /> : <DeleteOutlineIcon fontSize="small" />}
                </IconButton>
              </span>
            </Tooltip>
          </>
        )}
      </Stack>
    );
  };

  const renderCommentActionError = (threadId: number, commentId: number): React.ReactNode => {
    const errorMessage = commentActionErrors[commentActionKey(threadId, commentId)];
    return errorMessage
      ? <Alert severity="error" sx={{ mt: 1 }}>{errorMessage}</Alert>
      : null
  };

  const renderCommentContent = (comment: PullRequestComment, threadId: number): React.ReactNode => {
    if (comment.deleted) return null;
    const actionKey = commentActionKey(threadId, comment.id);
    if (editingComment !== null
      && editingComment.threadId === threadId
      && editingComment.commentId === comment.id) {
      return (
        <Box sx={{ mt: 1 }}>
          <CommentComposer
            label="Edit comment"
            submitLabel="Update"
            value={editCommentDraft}
            onChange={(value) => {
              setEditCommentDraft(value);
              if (editCommentError) setEditCommentError('');
            }}
            onCancel={cancelEditingComment}
            onSubmit={updateEditedComment}
            submitting={updatingCommentKeys.has(actionKey)}
            error={editCommentError}
          />
        </Box>
      );
    }
    return <MarkdownContent content={comment.content} />;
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
        {!comment.deleted && (
          <Avatar
            src={comment.authorImageUrl || undefined}
            alt={comment.author}
            sx={{ width: 28, height: 28, flexShrink: 0, fontSize: 12 }}
          >
            {comment.author.trim().charAt(0).toUpperCase() || '?'}
          </Avatar>
        )}
        <Box minWidth={0} flex={1}>
          {comment.deleted ? (
            <Stack direction="row" spacing={1} alignItems="center">
              <Typography variant="subtitle2" fontWeight={700} color="text.secondary">
                Comment deleted
              </Typography>
              <CommentTimestamp publishedDate={comment.publishedDate} />
            </Stack>
          ) : (
            <>
              <Typography variant="subtitle2" fontWeight={700} sx={{ overflowWrap: 'anywhere' }}>
                {comment.author}
              </Typography>
              <Stack direction="row" spacing={1} alignItems="center">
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
                <CommentTimestamp publishedDate={comment.publishedDate} />
              </Stack>
            </>
          )}
          {renderCommentActionError(threadId, comment.id)}
          {renderCommentContent(comment, threadId)}
          {comment.replies.map((reply) => renderReply(reply, threadId, depth + 1))}
        </Box>
        {renderCommentActions(comment, threadId)}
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
                {emptyCommentsMessage}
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
                  {!comment.deleted && (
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
                  )}
                  <Box minWidth={0} flex={1}>
                    {!comment.deleted && (
                      <>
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
                          <CommentTimestamp publishedDate={comment.publishedDate} />
                        </Stack>
                      </>
                    )}
                    {comment.deleted && (
                      <Stack direction="row" spacing={1} alignItems="center">
                        <Typography variant="subtitle2" color="text.secondary" fontWeight={700}>
                          Comment deleted
                        </Typography>
                        <CommentTimestamp publishedDate={comment.publishedDate} />
                      </Stack>
                    )}
                  </Box>
                  {renderCommentActions(comment, threadId, true)}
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
                  {renderCommentActionError(threadId, comment.id)}
                  {renderCommentContent(comment, threadId)}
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
                          startIcon={getThreadStatusIcon(
                            updatingThreadStatusIds.has(threadId),
                            resolved,
                          )}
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
      <Dialog
        open={commentToDelete !== null}
        onClose={() => {
          if (!commentToDelete
            || !deletingCommentIds.has(commentActionKey(commentToDelete.threadId, commentToDelete.commentId))) {
            setCommentToDelete(null);
          }
        }}
        aria-labelledby="delete-comment-dialog-title"
        aria-describedby="delete-comment-dialog-description"
      >
        <DialogTitle id="delete-comment-dialog-title">Delete comment?</DialogTitle>
        <DialogContent>
          <DialogContentText id="delete-comment-dialog-description">
            This will permanently delete this comment or reply from the pull request.
          </DialogContentText>
          {commentToDelete && renderCommentActionError(commentToDelete.threadId, commentToDelete.commentId)}
        </DialogContent>
        <DialogActions>
          <Button
            onClick={() => setCommentToDelete(null)}
            disabled={commentToDelete !== null
              && deletingCommentIds.has(commentActionKey(commentToDelete.threadId, commentToDelete.commentId))}
          >
            Cancel
          </Button>
          <Button
            color="error"
            variant="contained"
            disabled={commentToDelete === null
              || deletingCommentIds.has(commentActionKey(commentToDelete.threadId, commentToDelete.commentId))}
            startIcon={
              commentToDelete !== null
                && deletingCommentIds.has(commentActionKey(commentToDelete.threadId, commentToDelete.commentId))
                ? <CircularProgress size={16} color="inherit" />
                : <DeleteOutlineIcon />
            }
            onClick={() => {
              if (commentToDelete) {
                void deleteComment(commentToDelete.threadId, commentToDelete.commentId);
              }
            }}
          >
            Delete
          </Button>
        </DialogActions>
      </Dialog>
    </Drawer>
  );
};

export default PullRequestCommentsDrawer;
