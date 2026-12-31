import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  AppBar,
  Alert,
  Avatar,
  Badge,
  Box,
  Button,
  CircularProgress,
  Container,
  Divider,
  Tab,
  Tabs,
  Toolbar,
  Tooltip,
  Typography,
} from '@mui/material';
import RefreshIcon from '@mui/icons-material/Refresh';
import DashboardIcon from '@mui/icons-material/Dashboard';
import AssignmentIndIcon from '@mui/icons-material/AssignmentInd';
import RateReviewIcon from '@mui/icons-material/RateReview';
import TaskAltIcon from '@mui/icons-material/TaskAlt';

import SummaryCards from './components/SummaryCards';
import PullRequestsTable from './components/PullRequestsTable';
import ReviewPRsTable from './components/ReviewPRsTable';
import RepositoryGroupWidget from './components/RepositoryGroupWidget';
import {
  fetchMyActivePullRequests,
  fetchMyCompletedPullRequests,
  fetchCurrentUser,
  fetchDashboardSummary,
  fetchPullRequestById,
  fetchRepositoryGroupSummary,
  fetchReviewPullRequests,
  fetchUiConfig,
} from './api/pullRequestApi';
import type { DashboardSummary, PullRequest, PullRequestPage, RepositoryGroupSummary, UiConfig, UserInfo } from './types/PullRequest';

/** Wraps a tab label with a count badge. */
const TabLabel: React.FC<{ label: string; count: number; loading: boolean; loaded: boolean; badgeColor?: 'primary' | 'warning' | 'success' }> = ({
  label,
  count,
  loading,
  loaded,
  badgeColor = 'primary',
}) => (
  <Box display="flex" alignItems="center" gap={1.5}>
    {label}
    <Badge
      badgeContent={loading || !loaded ? '…' : count}
      color={badgeColor}
      showZero
      sx={{ '& .MuiBadge-badge': { position: 'relative', transform: 'none', fontSize: '0.7rem' } }}
    />
  </Box>
);

const App: React.FC = () => {
  const [activeTab, setActiveTab] = useState(0);
  const activeTabRef = useRef(activeTab);

  const [currentUser, setCurrentUser] = useState<UserInfo | null>(null);
  const [summary, setSummary] = useState<DashboardSummary | null>(null);
  const [uiConfig, setUiConfig] = useState<UiConfig | null>(null);
  const [myActivePRs, setMyActivePRs] = useState<PullRequest[]>([]);
  const [myCompletedPRPage, setMyCompletedPRPage] = useState<PullRequestPage | null>(null);
  const [reviewPRs, setReviewPRs] = useState<PullRequest[]>([]);
  const [groupSummary, setGroupSummary] = useState<RepositoryGroupSummary | null>(null);

  const [uiConfigLoading, setUiConfigLoading] = useState(true);
  const [userLoading, setUserLoading] = useState(true);
  const [summaryLoading, setSummaryLoading] = useState(true);
  const [myLoading, setMyLoading] = useState(true);
  const [myCompletedLoading, setMyCompletedLoading] = useState(false);
  const [reviewLoading, setReviewLoading] = useState(false);
  const [groupLoading, setGroupLoading] = useState(true);

  const [myError, setMyError] = useState<string | null>(null);
  const [uiConfigError, setUiConfigError] = useState<string | null>(null);
  const [myCompletedError, setMyCompletedError] = useState<string | null>(null);
  const [reviewError, setReviewError] = useState<string | null>(null);
  const [groupError, setGroupError] = useState<string | null>(null);

  /** IDs of PRs currently being individually refreshed. */
  const [refreshingPRIds, setRefreshingPRIds] = useState<Set<number>>(new Set());

  const completedLoaded = useRef(false);
  const completedRequest = useRef<Promise<void> | null>(null);
  const reviewLoaded = useRef(false);
  const reviewRequest = useRef<Promise<void> | null>(null);
  const activeLoaded = useRef(false);
  const groupsLoaded = useRef(false);
  const groupsRequest = useRef<Promise<void> | null>(null);
  const groupsDelay = useRef<number | null>(null);
  const initialLoadStarted = useRef(false);
  const initialActiveLoad = useRef<Promise<void> | null>(null);
  const initialActiveLoadComplete = useRef(false);
  const initialDeferredLoadsStarted = useRef(false);

  const isAnyLoading = uiConfigLoading || userLoading || summaryLoading || myLoading
    || myCompletedLoading || reviewLoading || groupLoading;

  // ── Data fetching ──────────────────────────────────────────────────────
  const loadCompletedPRs = useCallback((
    params?: { page?: number; pageSize?: number },
    force = false,
  ): Promise<void> => {
    if (!params && !force && completedLoaded.current) return Promise.resolve();
    if (!params && completedRequest.current) return completedRequest.current;

    setMyCompletedLoading(true);
    setMyCompletedError(null);
    const request = fetchMyCompletedPullRequests(params)
      .then((page) => {
        setMyCompletedPRPage(page);
        completedLoaded.current = true;
      })
      .catch((err) => {
        console.error('Completed PRs fetch failed:', err);
        setMyCompletedError('Failed to load your completed pull requests.');
      });
    let trackedRequest: Promise<void>;
    trackedRequest = request.finally(() => {
      setMyCompletedLoading(false);
      if (completedRequest.current === trackedRequest) completedRequest.current = null;
    });
    completedRequest.current = trackedRequest;
    return trackedRequest;
  }, []);

  const loadReviewPRs = useCallback((force = false): Promise<void> => {
    if (!force && reviewLoaded.current) return Promise.resolve();
    if (reviewRequest.current) return reviewRequest.current;

    setReviewLoading(true);
    setReviewError(null);
    const request = fetchReviewPullRequests()
      .then((prs) => {
        setReviewPRs(prs);
        reviewLoaded.current = true;
      })
      .catch((err) => {
        console.error('Review PRs fetch failed:', err);
        setReviewError('Failed to load pull requests awaiting review.');
      });
    let trackedRequest: Promise<void>;
    trackedRequest = request.finally(() => {
      setReviewLoading(false);
      if (reviewRequest.current === trackedRequest) reviewRequest.current = null;
    });
    reviewRequest.current = trackedRequest;
    return trackedRequest;
  }, []);

  const loadMyActivePRs = useCallback((): Promise<void> => {
    setMyLoading(true);
    setMyError(null);
    return fetchMyActivePullRequests()
      .then((prs) => {
        setMyActivePRs(prs);
        activeLoaded.current = true;
      })
      .catch((err) => {
        console.error('My PRs fetch failed:', err);
        setMyError('Failed to load your pull requests.');
      })
      .finally(() => setMyLoading(false));
  }, []);

  const loadCurrentUser = useCallback((): Promise<void> => {
    setUserLoading(true);
    return fetchCurrentUser()
      .then(setCurrentUser)
      .catch((err) => console.error('User fetch failed:', err))
      .finally(() => setUserLoading(false));
  }, []);

  const loadSummary = useCallback((completed: boolean): Promise<void> => {
    setSummaryLoading(true);
    return fetchDashboardSummary({ active: true, assigned: true, completed })
      .then(setSummary)
      .catch((err) => console.error('Summary fetch failed:', err))
      .finally(() => setSummaryLoading(false));
  }, []);

  const loadRepositoryGroups = useCallback((force = false): Promise<void> => {
    if (!force && groupsLoaded.current) return Promise.resolve();
    if (groupsRequest.current) return groupsRequest.current;

    setGroupLoading(true);
    setGroupError(null);
    const request = fetchRepositoryGroupSummary()
      .then((groups) => {
        setGroupSummary(groups);
        groupsLoaded.current = true;
      })
      .catch((err) => {
        console.error('Repository group fetch failed:', err);
        setGroupError('Failed to load repository group summary.');
      });
    let trackedRequest: Promise<void>;
    trackedRequest = request.finally(() => {
      setGroupLoading(false);
      if (groupsRequest.current === trackedRequest) groupsRequest.current = null;
    });
    groupsRequest.current = trackedRequest;
    return trackedRequest;
  }, []);

  const loadDeferredPRs = useCallback(async () => {
    const order: Array<'review' | 'completed'> = activeTabRef.current === 2
      ? ['completed', 'review']
      : ['review', 'completed'];

    for (const category of order) {
      if (category === 'review') {
        await loadReviewPRs();
      } else if (uiConfig?.completedPullRequestsEnabled) {
        await loadCompletedPRs();
      }
    }
  }, [loadCompletedPRs, loadReviewPRs, uiConfig]);

  const scheduleRepositoryGroups = useCallback((priorityLoad: Promise<void>, force: boolean) => {
    if (groupsLoaded.current && !force) return;

    setGroupLoading(true);
    setGroupError(null);
    let started = false;
    const start = () => {
      if (started) return;
      started = true;
      if (groupsDelay.current !== null) {
        window.clearTimeout(groupsDelay.current);
        groupsDelay.current = null;
      }
      void loadRepositoryGroups(force);
    };
    groupsDelay.current = window.setTimeout(start, 1000);
    void priorityLoad.then(start, start);
  }, [loadRepositoryGroups]);

  const loadDashboard = useCallback((selectedTab: number, refresh: boolean) => {
    if (!uiConfig) return;

    const loadSelectedTab = () => {
      if (selectedTab === 1) return loadReviewPRs(refresh);
      if (selectedTab === 2 && uiConfig.completedPullRequestsEnabled) {
        return loadCompletedPRs(undefined, refresh);
      }
      return loadMyActivePRs();
    };

    let selectedTabLoad: Promise<void>;
    if (refresh) {
      selectedTabLoad = loadSelectedTab();
      void loadSummary(uiConfig.completedPullRequestsEnabled);
      void loadCurrentUser();
    } else {
      void loadSummary(uiConfig.completedPullRequestsEnabled);
      void loadCurrentUser();
      selectedTabLoad = loadSelectedTab();
    }

    if (uiConfig.repositoryGroupsEnabled) {
      scheduleRepositoryGroups(selectedTabLoad, refresh);
    }
  }, [
    loadCompletedPRs,
    loadCurrentUser,
    loadMyActivePRs,
    loadReviewPRs,
    loadSummary,
    scheduleRepositoryGroups,
    uiConfig,
  ]);

  const loadCompletedPage = (pageIndex: number) => {
    if (!myCompletedPRPage) return;
    void loadCompletedPRs({ page: pageIndex + 1, pageSize: myCompletedPRPage.pageSize });
  };

  const changeCompletedPageSize = (pageSize: number) => {
    void loadCompletedPRs({ page: 1, pageSize });
  };

  useEffect(() => {
    if (initialLoadStarted.current) return;
    initialLoadStarted.current = true;
    void loadCurrentUser();
    initialActiveLoad.current = loadMyActivePRs().then(() => {
      initialActiveLoadComplete.current = true;
    });
  }, [loadCurrentUser, loadMyActivePRs]);

  useEffect(() => {
    let active = true;
    fetchUiConfig()
      .then((config) => {
        if (active) setUiConfig(config);
      })
      .catch((err) => {
        console.error('UI config fetch failed:', err);
        if (active) {
          setUiConfigError('Failed to load dashboard configuration.');
          setUserLoading(false);
          setSummaryLoading(false);
          setMyLoading(false);
          setMyCompletedLoading(false);
          setReviewLoading(false);
          setGroupLoading(false);
        }
      })
      .finally(() => {
        if (active) setUiConfigLoading(false);
      });
    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    if (!uiConfig) return;
    void loadSummary(uiConfig.completedPullRequestsEnabled);
    if (!uiConfig.repositoryGroupsEnabled) {
      setGroupLoading(false);
    } else {
      scheduleRepositoryGroups(initialActiveLoad.current ?? Promise.resolve(), false);
    }
    if (!initialDeferredLoadsStarted.current && initialActiveLoad.current) {
      initialDeferredLoadsStarted.current = true;
      void initialActiveLoad.current.then(loadDeferredPRs, loadDeferredPRs);
    }
  }, [loadDeferredPRs, loadSummary, scheduleRepositoryGroups, uiConfig]);

  const refreshDashboard = useCallback(
    () => loadDashboard(activeTab, true),
    [activeTab, loadDashboard],
  );

  /**
   * Refreshes a single PR by ID without touching the rest of the dashboard.
   * Updates whichever list(s) contain that PR.
   */
  const refreshSinglePR = useCallback(async (id: number) => {
    setRefreshingPRIds((prev) => new Set(prev).add(id));
    try {
      const updated = await fetchPullRequestById(id);
      setMyActivePRs((prev) => prev.map((pr) => pr.id === id ? updated : pr));
      setMyCompletedPRPage((prev) =>
        prev ? { ...prev, items: prev.items.map((pr) => pr.id === id ? updated : pr) } : null,
      );
      setReviewPRs((prev) => prev.map((pr) => pr.id === id ? updated : pr));
    } catch (err) {
      console.error(`Failed to refresh PR #${id}:`, err);
    } finally {
      setRefreshingPRIds((prev) => { const s = new Set(prev); s.delete(id); return s; });
    }
  }, []);

  // ── Render ─────────────────────────────────────────────────────────────
  let activeTabIndicatorColor = 'primary.main';
  if (activeTab === 1) {
    activeTabIndicatorColor = 'warning.main';
  } else if (activeTab === 2) {
    activeTabIndicatorColor = 'success.main';
  }

  return (
    <Box sx={{ display: 'flex', flexDirection: 'column', minHeight: '100vh', bgcolor: '#f5f6fa' }}>
      {/* Top AppBar */}
      <AppBar position="static" elevation={2}>
        <Toolbar>
          <DashboardIcon sx={{ mr: 1.5 }} />
          <Typography variant="h6" component="div" sx={{ flexGrow: 1, fontWeight: 700 }}>
            Azure DevOps Dashboard
          </Typography>
          <Button
            variant="outlined"
            color="inherit"
            startIcon={isAnyLoading ? <CircularProgress size={16} color="inherit" /> : <RefreshIcon />}
            onClick={refreshDashboard}
            disabled={isAnyLoading || Boolean(uiConfigError)}
          >
            {isAnyLoading ? 'Refreshing…' : 'Refresh'}
          </Button>

          {/* Current user */}
          {currentUser && (
            <Tooltip title={currentUser.displayName}>
              <Box display="flex" alignItems="center" gap={1} ml={2}>
                <Avatar
                  src={currentUser.imageUrl || undefined}
                  alt={currentUser.displayName}
                  sx={{ width: 30, height: 30, fontSize: '0.85rem', bgcolor: 'primary.light' }}
                >
                  {currentUser.displayName.split(' ').map((n) => n[0]).join('').slice(0, 2).toUpperCase()}
                </Avatar>
                <Typography variant="body2" color="inherit" sx={{ display: { xs: 'none', sm: 'block' } }}>
                  {currentUser.displayName}
                </Typography>
              </Box>
            </Tooltip>
          )}
        </Toolbar>
      </AppBar>

      {/* Main Content */}
      <Container maxWidth="xl" sx={{ py: 4, flexGrow: 1 }}>
        {uiConfigLoading && <Alert severity="info" sx={{ mb: 3 }}>Loading dashboard configuration…</Alert>}
        {uiConfigError && <Alert severity="error" sx={{ mb: 3 }}>{uiConfigError}</Alert>}
        {/* Summary cards */}
        <SummaryCards
          summary={summary}
          loading={summaryLoading}
          showCompleted={uiConfig?.completedPullRequestsEnabled ?? false}
        />

        <Divider sx={{ my: 3 }} />

        {/* Repository group widget */}
        {uiConfig?.repositoryGroupsEnabled && (
          <>
            <Typography variant="subtitle1" fontWeight={700} mb={1.5} color="text.secondary">
              Repository Groups
            </Typography>
            <RepositoryGroupWidget
              summary={groupSummary}
              loading={groupLoading}
              error={groupError}
              myActivePRs={myActivePRs}
              reviewPRs={reviewPRs}
              onRefreshPR={refreshSinglePR}
              refreshingPRIds={refreshingPRIds}
            />

            <Divider sx={{ my: 3 }} />
          </>
        )}

        {/* Tabs */}
        <Box sx={{ bgcolor: 'white', borderRadius: 1, boxShadow: 2 }}>
          <Tabs
            value={activeTab}
            onChange={(_, tab) => {
              setActiveTab(tab);
              activeTabRef.current = tab;
              if (initialActiveLoadComplete.current && tab === 1) void loadReviewPRs();
              if (initialActiveLoadComplete.current && tab === 2 && uiConfig?.completedPullRequestsEnabled) {
                void loadCompletedPRs();
              }
            }}
            textColor="inherit"
            sx={{
              borderBottom: 1,
              borderColor: 'divider',
              px: 2,
              '& .MuiTabs-indicator': {
                backgroundColor: activeTabIndicatorColor,
              },
            }}
          >
            <Tab
              icon={<AssignmentIndIcon fontSize="small" />}
              iconPosition="start"
              label={
                <TabLabel
                  label="My Active Pull Requests"
                  count={myActivePRs.length}
                  loading={myLoading}
                  loaded={activeLoaded.current}
                  badgeColor="primary"
                />
              }
              sx={{
                textTransform: 'none',
                fontWeight: 600,
                minHeight: 56,
                color: 'text.secondary',
                '&.Mui-selected': { color: 'primary.main' },
              }}
            />
            <Tab
              icon={<RateReviewIcon fontSize="small" />}
              iconPosition="start"
              label={
                <TabLabel
                  label="Awaiting My Review"
                  count={reviewPRs.length}
                  loading={reviewLoading}
                  loaded={reviewLoaded.current}
                  badgeColor="warning"
                />
              }
              sx={{
                textTransform: 'none',
                fontWeight: 600,
                minHeight: 56,
                color: 'text.secondary',
                '&.Mui-selected': { color: 'warning.main' },
              }}
            />
            {uiConfig?.completedPullRequestsEnabled && (
              <Tab
                icon={<TaskAltIcon fontSize="small" />}
                iconPosition="start"
                label={
                  <TabLabel
                    label="My Completed Pull Requests"
                    count={myCompletedPRPage?.items.length ?? 0}
                    loading={myCompletedLoading}
                    loaded={completedLoaded.current}
                    badgeColor="success"
                  />
                }
                sx={{
                  textTransform: 'none',
                  fontWeight: 600,
                  minHeight: 56,
                  color: 'text.secondary',
                  '&.Mui-selected': { color: 'success.main' },
                }}
              />
            )}
          </Tabs>

          {/* Tab panels */}
          <Box sx={{ p: 3 }}>
            {activeTab === 0 && (
              <PullRequestsTable
                pullRequests={myActivePRs}
                loading={myLoading}
                error={myError}
                onRefreshPR={refreshSinglePR}
                refreshingPRIds={refreshingPRIds}
              />
            )}
            {activeTab === 1 && (
              <ReviewPRsTable
                pullRequests={reviewPRs}
                loading={reviewLoading}
                error={reviewError}
                onRefreshPR={refreshSinglePR}
                refreshingPRIds={refreshingPRIds}
              />
            )}
            {activeTab === 2 && uiConfig?.completedPullRequestsEnabled && (
              <PullRequestsTable
                pullRequests={myCompletedPRPage?.items ?? []}
                loading={myCompletedLoading}
                error={myCompletedError}
                onRefreshPR={refreshSinglePR}
                refreshingPRIds={refreshingPRIds}
                emptyMessage="No completed pull requests found."
                hideStatusColumn
                headerColor="success"
                detailsIcon="info"
                allowRefresh={false}
                pagination={myCompletedPRPage ? {
                  page: myCompletedPRPage.page - 1,
                  rowsPerPage: myCompletedPRPage.pageSize,
                  hasNext: myCompletedPRPage.hasNext,
                  onPageChange: loadCompletedPage,
                  onRowsPerPageChange: changeCompletedPageSize,
                } : undefined}
              />
            )}
          </Box>
        </Box>
      </Container>

      {/* Footer */}
      <Box
        component="footer"
        sx={{ py: 2, textAlign: 'center', bgcolor: 'white', borderTop: '1px solid #e0e0e0' }}
      >
        <Typography variant="caption" color="text.secondary">
          Azure DevOps Personal Dashboard · Phase 1
        </Typography>
      </Box>
    </Box>
  );
};

export default App;
