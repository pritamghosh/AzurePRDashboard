import React from 'react';
import {
  Alert,
  Box,
  Button,
  Chip,
  CircularProgress,
  Link,
  MenuItem,
  Paper,
  Select,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TableSortLabel,
  TextField,
  Typography,
} from '@mui/material';
import type { PullRequest } from '../types/PullRequest';
import { usePRFilter, type SortField } from '../hooks/usePRFilter';
import PRFilterBar from './PRFilterBar';
import PRInfoCell from './PRInfoCell';

interface PullRequestsTableProps {
  pullRequests: PullRequest[];
  loading: boolean;
  error: string | null;
  onRefreshPR: (id: number) => void;
  refreshingPRIds: Set<number>;
  emptyMessage?: string;
  hideStatusColumn?: boolean;
  headerColor?: 'primary' | 'success';
  detailsIcon?: 'reviewers' | 'info';
  allowRefresh?: boolean;
  pagination?: {
    page: number;
    rowsPerPage: number;
    hasNext: boolean;
    onPageChange: (pageIndex: number) => void;
    onRowsPerPageChange: (rowsPerPage: number) => void;
  };
}

/** Shared table for the authenticated user's active and completed pull requests. */
const PullRequestsTable: React.FC<PullRequestsTableProps> = ({
  pullRequests,
  loading,
  error,
  onRefreshPR,
  refreshingPRIds,
  emptyMessage = 'No pull requests created by you.',
  hideStatusColumn = false,
  headerColor = 'primary',
  detailsIcon = 'reviewers',
  allowRefresh = true,
  pagination,
}) => {
  const {
    filtered,
    repositories,
    groups,
    filterState,
    setSearchText,
    setRepoFilter,
    setGroupFilter,
    handleColumnSort,
  } = usePRFilter(pullRequests, 'createdDate');

  const { searchText, repoFilter, groupFilter, sortBy, sortDir } = filterState;
  const [pageInput, setPageInput] = React.useState('1');
  const pageChangeHandler = React.useRef(pagination?.onPageChange);
  const pageChangeTimeout = React.useRef<number | null>(null);
  pageChangeHandler.current = pagination?.onPageChange;

  React.useEffect(() => {
    if (pagination) setPageInput(String(pagination.page + 1));
  }, [pagination?.page]);

  React.useEffect(() => {
    const requestedPage = Number(pageInput);
    if (!pagination || !Number.isInteger(requestedPage) || requestedPage < 1
      || requestedPage === pagination.page + 1) {
      return;
    }

    const timeoutId = window.setTimeout(() => {
      pageChangeTimeout.current = null;
      pageChangeHandler.current?.(requestedPage - 1);
    }, 600);
    pageChangeTimeout.current = timeoutId;
    return () => {
      window.clearTimeout(timeoutId);
      if (pageChangeTimeout.current === timeoutId) pageChangeTimeout.current = null;
    };
  }, [pageInput, pagination?.page]);

  const submitPage = () => {
    if (pageChangeTimeout.current !== null) {
      window.clearTimeout(pageChangeTimeout.current);
      pageChangeTimeout.current = null;
    }

    const requestedPage = Number(pageInput);
    if (pagination && Number.isInteger(requestedPage) && requestedPage >= 1
      && requestedPage !== pagination.page + 1) {
      pageChangeHandler.current?.(requestedPage - 1);
    }
  };

  const sortProps = (col: SortField) => ({
    active: sortBy === col,
    direction: sortBy === col ? sortDir : 'asc' as const,
    onClick: () => handleColumnSort(col),
  });

  return (
    <Box>
      {loading && (
        <Box display="flex" justifyContent="center" py={4}>
          <CircularProgress />
        </Box>
      )}

      {!loading && error && <Alert severity="error">{error}</Alert>}

      {!loading && !error && (
        <PRFilterBar
          searchText={searchText}
          onSearchTextChange={setSearchText}
          repoFilter={repoFilter}
          onRepoFilterChange={setRepoFilter}
          repositories={repositories}
          groupFilter={groupFilter}
          onGroupFilterChange={setGroupFilter}
          groups={groups}
          resultCount={filtered.length}
          totalCount={pullRequests.length}
        />
      )}

      {!loading && !error && pullRequests.length === 0 && (
        <Alert severity="info">{emptyMessage}</Alert>
      )}

      {!loading && !error && pullRequests.length > 0 && filtered.length === 0 && (
        <Alert severity="warning">No pull requests match your filter criteria.</Alert>
      )}

      {!loading && !error && pagination && (
        <Box display="flex" justifyContent="flex-end" alignItems="center" gap={1} mb={1}>
          <Typography variant="body2">Records per page</Typography>
          <Select
            size="small"
            value={pagination.rowsPerPage}
            onChange={(event) => pagination.onRowsPerPageChange(Number(event.target.value))}
            inputProps={{ 'aria-label': 'Rows per page' }}
          >
            {[10, 20, 50, 100, pagination.rowsPerPage]
              .filter((size, index, sizes) => sizes.indexOf(size) === index)
              .sort((a, b) => a - b)
              .map((size) => <MenuItem key={size} value={size}>{size}</MenuItem>)}
          </Select>
          <Typography variant="body2">Page</Typography>
          <TextField
            size="small"
            type="number"
            value={pageInput}
            onChange={(event) => setPageInput(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === 'Enter') {
                event.preventDefault();
                submitPage();
              }
            }}
            inputProps={{ min: 1, step: 1, 'aria-label': 'Go to page' }}
            sx={{ width: 90 }}
          />
          <Button
            size="small"
            disabled={pagination.page === 0}
            onClick={() => pagination.onPageChange(pagination.page - 1)}
          >
            Previous
          </Button>
          <Button
            size="small"
            disabled={!pagination.hasNext}
            onClick={() => pagination.onPageChange(pagination.page + 1)}
          >
            Next
          </Button>
        </Box>
      )}

      {!loading && !error && filtered.length > 0 && (
        <TableContainer component={Paper} elevation={2}>
          <Table size="small">
            <TableHead>
              <TableRow sx={{ bgcolor: `${headerColor}.main` }}>
                <TableCell sx={{ color: 'white', fontWeight: 700 }}>
                  <TableSortLabel sx={{ color: 'white !important', '& .MuiTableSortLabel-icon': { color: 'white !important' } }} {...sortProps('repositoryName')}>
                    Repository
                  </TableSortLabel>
                </TableCell>
                <TableCell sx={{ color: 'white', fontWeight: 700 }}>
                  <TableSortLabel sx={{ color: 'white !important', '& .MuiTableSortLabel-icon': { color: 'white !important' } }} {...sortProps('title')}>
                    Title
                  </TableSortLabel>
                </TableCell>
                {!hideStatusColumn && (
                  <TableCell sx={{ color: 'white', fontWeight: 700 }}>
                    <TableSortLabel sx={{ color: 'white !important', '& .MuiTableSortLabel-icon': { color: 'white !important' } }} {...sortProps('status')}>
                      Status
                    </TableSortLabel>
                  </TableCell>
                )}
                <TableCell sx={{ color: 'white', fontWeight: 700 }}>
                  <TableSortLabel sx={{ color: 'white !important', '& .MuiTableSortLabel-icon': { color: 'white !important' } }} {...sortProps('createdDate')}>
                    Created
                  </TableSortLabel>
                </TableCell>
                {hideStatusColumn && (
                  <TableCell sx={{ color: 'white', fontWeight: 700 }}>
                    <TableSortLabel sx={{ color: 'white !important', '& .MuiTableSortLabel-icon': { color: 'white !important' } }} {...sortProps('completedDate')}>
                      Completed
                    </TableSortLabel>
                  </TableCell>
                )}
                <TableCell sx={{ color: 'white', fontWeight: 700 }}>Link</TableCell>
                <TableCell sx={{ color: 'white', fontWeight: 700 }} align="center">Info</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {filtered.map((pr) => (
                <TableRow key={pr.id} hover>
                  <TableCell>{pr.repositoryName}</TableCell>
                  <TableCell>{pr.title}</TableCell>
                  {!hideStatusColumn && (
                    <TableCell>
                      <StatusChip status={pr.status} isDraft={pr.mergeInfo.draft} />
                    </TableCell>
                  )}
                  <TableCell>{new Date(pr.createdDate).toLocaleDateString()}</TableCell>
                  {hideStatusColumn && (
                    <TableCell>
                      {pr.completedDate ? new Date(pr.completedDate).toLocaleDateString() : '—'}
                    </TableCell>
                  )}
                  <TableCell>
                    <Link
                      href={pr.url || undefined}
                      target="_blank"
                      rel="noopener noreferrer"
                      sx={pr.url ? {} : { pointerEvents: 'none', color: 'text.disabled' }}
                    >
                      {pr.id}
                    </Link>
                  </TableCell>
                  <TableCell align="center">
                    <PRInfoCell
                      pr={pr}
                      onRefresh={allowRefresh ? () => onRefreshPR(pr.id) : undefined}
                      refreshing={refreshingPRIds.has(pr.id)}
                      showRefreshButton={allowRefresh}
                      detailsIcon={detailsIcon}
                    />
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </TableContainer>
      )}
    </Box>
  );
};

const StatusChip: React.FC<{ status: string; isDraft?: boolean }> = ({ status, isDraft }) => {
  if (isDraft) {
    return (
      <Chip
        label="Draft"
        size="small"
        variant="outlined"
        sx={{ color: 'primary.main', borderColor: 'primary.main', bgcolor: 'white', fontWeight: 600 }}
      />
    );
  }
  const colorMap: Record<string, 'primary' | 'success' | 'default' | 'warning'> = {
    active: 'primary',
    completed: 'success',
    abandoned: 'default',
  };
  const color = colorMap[status.toLowerCase()] ?? 'default';
  return <Chip label={status} color={color} size="small" />;
};

export default PullRequestsTable;
