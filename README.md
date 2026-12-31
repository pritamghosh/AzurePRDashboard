# Azure DevOps Personal Dashboard

A lightweight, locally-run dashboard that consolidates your Azure DevOps pull request activity into a single view.  
Built with **Spring Boot 4.0.6** (backend) and **React + TypeScript + Material UI** (frontend).

---

## Table of Contents

1. [Architecture Overview](#architecture-overview)
2. [Project Structure](#project-structure)
3. [Technology Stack](#technology-stack)
4. [Configuration](#configuration)
5. [Running the Application](#running-the-application)
6. [API Endpoints](#api-endpoints)
7. [Build & Package](#build--package)
8. [How Azure DevOps Authentication Works](#how-azure-devops-authentication-works)
9. [Development Tips](#development-tips)

---

## Architecture Overview

```
┌─────────────────────────────────────────────────────────────────┐
│                        Your Browser                             │
│                                                                 │
│   ┌─────────────────────────────────────────────────────────┐  │
│   │         React App  (MUI + TypeScript)                   │  │
│   │                                                         │  │
│   │  ┌───────────────┐  ┌───────────────┐  ┌────────────┐  │  │
│   │  │ SummaryCards  │  │ My PRs Table  │  │ ReviewPRs  │  │  │
│   │  │ (counts +     │  │ Table         │  │ Table      │  │  │
│   │  │  last refresh)│  │ (active +     │  │ (review)   │  │  │
│   │  │               │  │ completed)    │  │            │  │  │
│   │  └───────────────┘  └───────────────┘  └────────────┘  │  │
│   │                         │ Axios /api/*                  │  │
│   └─────────────────────────┼───────────────────────────────┘  │
└─────────────────────────────┼───────────────────────────────────┘
                              │ HTTP (same origin in prod /
                              │       Vite proxy in dev)
┌─────────────────────────────┼───────────────────────────────────┐
│              Spring Boot 4.0.6  (port 8080)                     │
│                             │                                   │
│   ┌─────────────────────────▼───────────────────────────────┐  │
│   │             PullRequestController                        │  │
│   │   GET /api/pullrequests/mine                            │  │
│   │   GET /api/pullrequests/mine/completed                  │  │
│   │   GET /api/pullrequests/review                          │  │
│   │   GET /api/dashboard/summary                            │  │
│   │             PullRequestCommentController                 │  │
│   │   GET /api/pullrequests/{id}/comments                   │  │
│   │   POST /api/pullrequests/comments                       │  │
│   │   PATCH .../comments/{threadId}/status                  │  │
│   │             PullRequestWorkItemController                │  │
│   │   GET /api/pullrequests/{id}/workitems                  │  │
│   └─────────────────────────┬───────────────────────────────┘  │
│                             │                                   │
│   ┌─────────────────────────▼───────────────────────────────┐  │
│   │             PullRequest services                         │  │
│   │   · Resolves current user GUID via profile API          │  │
│   │   · Fetches PRs created by user                         │  │
│   │   · Fetches PRs where user is a reviewer                │  │
│   │   · Comment and linked-work-item services               │  │
│   │   · Combines counts for summary (parallel Mono.zip)     │  │
│   └─────────────────────────┬───────────────────────────────┘  │
│                             │                                   │
│   ┌─────────────────────────▼───────────────────────────────┐  │
│   │             AzureDevOpsClient  (WebClient)               │  │
│   │   · PAT encoded as HTTP Basic Auth header               │  │
│   │   · All calls over HTTPS                                │  │
│   └─────────────┬───────────────────────────┬───────────────┘  │
│                 │                           │                   │
└─────────────────┼───────────────────────────┼───────────────────┘
                  │ HTTPS                     │ HTTPS
      ┌───────────▼──────────┐   ┌────────────▼────────────────┐
      │  dev.azure.com       │   │  app.vssps.visualstudio.com  │
      │  /{org}/{project}/   │   │  /_apis/profile/profiles/me  │
      │  _apis/git/          │   │  (user identity resolution)  │
      │  pullrequests        │   └─────────────────────────────┘
      └──────────────────────┘
```

### Key Design Decisions

| Decision | Choice | Reason |
|----------|--------|--------|
| Frontend bundling | Maven `frontend-maven-plugin` + Vite | Single JAR, no separate deployment |
| HTTP client | Spring `WebClient` (reactive) | Non-blocking; easy to compose parallel calls |
| Auth | HTTP Basic with PAT as password | Azure DevOps standard; simple to implement |
| PAT storage | Gitignored local YAML file | Never in source control; no secrets manager needed for personal use |
| Dev proxy | Vite proxy → `:8080` | Eliminates CORS issues during development |
| Identity cache | Bounded Caffeine caches via `@Cacheable`: 10 minutes for ID lookups and 1 minute for searches | Reduces repeated Azure identity requests while keeping search results fresher |

---

## Project Structure

```
AzureDashboard/
│
├── docs/
│   └── BDD.md                          ← Business-driven requirements (all phases)
│
├── frontend/                           ← React application (Vite + TypeScript + MUI)
│   ├── index.html                      ← HTML entry point
│   ├── package.json                    ← npm dependencies & scripts
│   ├── tsconfig.json                   ← TypeScript compiler options
│   ├── vite.config.ts                  ← Vite config + dev proxy to :8080
│   └── src/
│       ├── main.tsx                    ← React entry point + MUI ThemeProvider
│       ├── App.tsx                     ← Root component; manages all data fetching
│       ├── api/
│       │   └── pullRequestApi.ts       ← All Axios API calls (typed)
│       ├── types/
│       │   └── PullRequest.ts          ← Shared TypeScript interfaces
│       └── components/
│           ├── SummaryCards.tsx        ← Active, completed, review counts + refresh time
│           ├── PullRequestsTable.tsx   ← Shared table: my active and completed PRs
│           └── ReviewPRsTable.tsx      ← Table: PRs awaiting my review
│
├── src/
│   ├── main/
│   │   ├── java/io/github/pritamghosh/azuredashboard/
│   │   │   ├── AzureDashboardApplication.java     ← Spring Boot entry point
│   │   │   ├── config/
│   │   │   │   ├── AzureDevOpsProperties.java     ← @ConfigurationProperties binding
│   │   │   │   ├── DashboardUiProperties.java     ← UI feature-flag binding
│   │   │   │   └── WebClientConfig.java           ← WebClient beans (PAT auth)
│   │   │   ├── client/
│   │   │   │   ├── AzureDevOpsClient.java         ← Low-level Azure DevOps API calls
│   │   │   │   └── model/
│   │   │   │       ├── AzureProfile.java          ← Profile API response model
│   │   │   │       ├── AzurePullRequest.java      ← PR API response model
│   │   │   │       └── AzurePullRequestResponse.java ← Paginated list wrapper
│   │   │   ├── service/
│   │   │   │   ├── PullRequestService.java        ← Pull request business logic
│   │   │   │   ├── PullRequestCommentService.java ← Comment thread business logic
│   │   │   │   └── PullRequestWorkItemService.java ← Linked work-item business logic
│   │   │   ├── controller/
│   │   │   │   ├── PullRequestController.java     ← Pull request REST endpoints
│   │   │   │   ├── PullRequestCommentController.java ← Pull request comment endpoints
│   │   │   │   ├── PullRequestWorkItemController.java ← Linked work-item endpoint
│   │   │   │   └── UiConfigController.java        ← UI configuration REST endpoint
│   │   │   └── model/
│   │   │       ├── PullRequestDto.java            ← Frontend-facing PR payload
│   │   │       ├── DashboardSummaryDto.java       ← Frontend-facing summary payload
│   │   │       ├── DashboardSummaryRequest.java   ← Summary query flags
│   │   │       └── UiConfigDto.java               ← Frontend-facing UI feature flags
│   │   └── resources/
│   │       ├── application.yml                    ← Safe defaults (committed ✔)
│   │       └── application-local.yml              ← Your real PAT (gitignored ✔)
│   └── test/
│       └── java/io/github/pritamghosh/azuredashboard/
│           ├── AzureDashboardApplicationTests.java
│           ├── controller/
│           │   ├── PullRequestCommentControllerTest.java  ← @WebMvcTest comment endpoints
│           │   └── PullRequestWorkItemControllerTest.java ← @WebMvcTest work-item endpoint
│           └── service/
│               ├── IdentityServiceTest.java
│               ├── PullRequestCommentServiceTest.java     ← Mockito comment service tests
│               └── PullRequestWorkItemServiceTest.java    ← Mockito work-item service tests
│
├── pom.xml                             ← Spring Boot 4.0.6 + frontend-maven-plugin
├── .gitignore                          ← Excludes PAT file, node_modules, target/
└── README.md                           ← This file
```

---

## Technology Stack

### Backend

| Technology | Version | Purpose |
|------------|---------|---------|
| Java | 25 | Runtime |
| Spring Boot | 4.0.6 | Application framework |
| Spring Web | (via Boot) | REST controllers, serves static React build |
| Spring WebFlux | (via Boot) | `WebClient` for non-blocking Azure API calls |
| Spring Actuator | (via Boot) | `/actuator/health` endpoint |
| Jackson | (via Boot) | JSON serialisation / deserialisation |
| Maven | 3.9+ | Build tool |
| frontend-maven-plugin | 1.15.1 | Downloads Node, runs `npm install` + `npm run build` |

### Frontend

| Technology | Version | Purpose |
|------------|---------|---------|
| React | 18 | UI framework |
| TypeScript | 5 | Type safety |
| Material UI (MUI) | 6 | Component library + theming |
| Vite | 6 | Build tool + dev server with proxy |
| Axios | 1.7 | HTTP client for backend API calls |

---

## Configuration

### `src/main/resources/application.yml` _(committed to source control)_

```yaml
server:
  port: 8080

dashboard:
  ui:
    repository-groups-enabled: true
    completed-pull-requests-enabled: true

azure:
  devops:
    pat: ""           # ← Leave empty here
    organization: ""  # ← Leave empty here
    project: ""       # ← Leave empty here
    api-version: "7.1"

management:
  endpoints:
    web:
      exposure:
        include: health, info
```

This file defines the structure but contains **no secrets**. It is safe to commit.

---

### `src/main/resources/application-local.yml` _(gitignored — your secrets go here)_

```yaml
azure:
  devops:
    pat: "YOUR_PERSONAL_ACCESS_TOKEN"
    organization: "your-azure-devops-org"
    project: "your-project-name"
```

> ⚠️ **This file is listed in `.gitignore` and must NEVER be committed.**

This file is automatically picked up by Spring Boot via:
```yaml
spring:
  config:
    import: "optional:classpath:application-local.yml"
```
defined in `application.yml`. No extra profile flag is needed.

---

### How to Create a Personal Access Token (PAT)

1. Go to `https://dev.azure.com/{your-org}` → **User Settings** → **Personal access tokens**
2. Click **New Token**
3. Set a descriptive name: e.g. `local-dashboard`
4. Set expiry as appropriate
5. Under **Scopes**, select:
   - `Code` → **Read** (to access pull requests)
6. Click **Create** and copy the token immediately — it won't be shown again
7. Paste it into `application-local.yml`

---

## Running the Application

### Prerequisites

- **Java 25** (minimum required)
- Maven 3.9+
- Azure DevOps organization and project (required)
- Azure DevOps Personal Access Token (PAT) with "Read" scope
- _(Node.js is NOT required — the frontend-maven-plugin downloads it automatically)_

---

### Option 1 – Development Mode (recommended while coding)

Run the Spring Boot backend and the React dev server separately.  
The Vite dev server proxies all `/api` requests to Spring Boot on port 8080,  
so both servers appear as a single app from the browser's perspective.

```bash
# Terminal 1 — Start the Spring Boot backend
mvn spring-boot:run

# Terminal 2 — Start the React dev server (hot reload)
cd frontend
npm install        # only needed on first run
npm run dev
```

Open your browser at: **`http://localhost:5173`**

---

### Option 2 – Production JAR (fully self-contained)

Maven builds the React app and bundles it into the JAR as static resources.  
One JAR, one command to run.

```bash
# Build everything (downloads Node, builds React, packages JAR)
mvn clean package

# Run the self-contained JAR (reads config from application-local.yml automatically)
java -jar target/azure-dashboard-1.0.0-SNAPSHOT.jar
```

Open your browser at: **`http://localhost:8080`**

---

### Option 2b – Windows PowerShell Script

For Windows users, the `azuredashboard.ps1` script provides a convenient one-command launch with embedded configuration.

**Edit these settings in the script:**

```powershell
# Personal Access Token (required)
$pat = "YOUR_PAT_VALUE_HERE"

# Azure DevOps organization and project (required)
$organization = "YOUR_ORGANIZATION_NAME"
$project = "YOUR_PROJECT_NAME"

# Java location (update if installed elsewhere)
$env:JAVA_HOME="C:\Program Files\Java\jdk-25.0.2"

# Server port (default 8080)
$serverPort = 8080

# Repository groups (customize to your needs)
$repositoryGroups = @(
    @{ name = "Team A"; prefixes = @("team-a-", "proj1-") },
    @{ name = "Team B"; prefixes = @("team-b-", "proj2-") }
)
```

**Run:**
```powershell
.\azuredashboard.ps1
```

The script validates your configuration and displays helpful error messages if any required value is missing.

---

## API Endpoints

All endpoints return JSON. Base URL: `http://localhost:8080`

The backend keeps an application-lifetime, one-to-one map between Azure DevOps identity IDs and display names, with lookups available in either direction. ID keys and reverse display-name keys are stored in lowercase, and ID-map values are `IdentityDto` records containing the display name, email/unique name, image URL, and job title. On startup it loads the existing `azure-dashboard-identities.json` snapshot from the JVM temp directory when present. Parsed pull-request and comment-thread lists are passed directly to a bounded, non-blocking queue; the low-priority worker traverses them and collects creators, closers, auto-complete owners, reviewers, and all thread identities/authors, including system comments. The latest update wins if an ID or display name conflicts with an existing pair. After three quiet seconds, the worker logs the full map as pretty JSON and atomically saves the snapshot. If the queue is full, the list batch is dropped and logged rather than delaying PR requests. Identity lookup by ID queries Azure DevOps IdentityPicker with the `uid` query hint. Identity search sends the query to the same endpoint, filters non-ID queries to case-insensitive display-name prefixes, returns at most 20 identities, and does not cache search results. Blank queries return MRU user suggestions from the IdentityPicker response; the client also exposes the raw `me/mru/common` response. Comment composers autocomplete `@name` using live Azure DevOps results, showing the avatar and email in suggestions; typing only `@` offers up to 20 users. Selecting a match shows `@Name` in the editor while preserving `@<UUID>` in the submitted comment. The Markdown preview is shown whenever the composer contains text, without a preview toggle; Cancel clears the composer text. The composer toolbar toggles bold, italic, inline/fenced code, bullet lists, numbered lists, and task lists for selected lines. Active comment threads can be resolved from the drawer. Every comment and reply shows a Like button and total like count; likes use Azure DevOps comment `/likes` APIs, and each action returns updated comment details that patch the like state and count in place without reloading the full comment list. Add, update, and delete comment actions return the complete updated thread, which the drawer patches into the matching thread area without reloading all comments. Comments written by the current user also show Edit and Delete buttons. Edit opens an inline Markdown/mention composer for the selected parent comment or reply; Cancel restores the read-only view, and Update sends `PATCH /api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}` to update the comment in Azure DevOps. Delete uses a custom confirmation dialog and calls `DELETE /api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}`, which verifies that the current user wrote the comment (403 otherwise) before deleting it in Azure DevOps. Deleted comments and replies remain in the comments response as tombstones and appear in the drawer as a bold gray `Comment deleted` label. Resolved mentions render bold blue, or bold red for the current user.

| Endpoint | Description | Response |
|----------|-------------|----------|
| `GET /api/user` | Returns the authenticated user's ID, display name, and Azure DevOps avatar URL | `{id, displayName, imageUrl}` |
| `GET /api/identities/{id}` | Returns a cached identity by Azure DevOps ID | `{id, displayName, email, imageUrl}` |
| `GET /api/identities/search?query=alex` | Searches Azure DevOps for display names beginning with the query; a blank query returns the first 20 users. Search results are not cached | `[{id, displayName, email, imageUrl}]` |
| `GET /api/pullrequests/mine` | Active PRs created by you | `[{id, title, repositoryName, repositoryId, targetBranch, status, createdDate, author, url}]` |
| `GET /api/pullrequests/mine/completed?page=1&pageSize=20` | Your PRs completed within the configured lookback period; page numbers are 1-based and `pageSize` is 1–100 | `{items, page, pageSize, hasNext}` |
| `GET /api/pullrequests/review` | Active PRs awaiting your review | Same shape as above |
| `GET /api/pullrequests/{id}/comments` | Explicit text/code-change comment threads (system-generated events are excluded); threads with only deleted comments are omitted. Threads are ordered newest first; parent comments and replies within a thread are ordered oldest first, and the drawer shows a compact relative timestamp beside each comment/reply link. Fixed and closed threads are included in `resolvedThreads` | `{totalComments, activeThreads, resolvedThreads, threads:[{id,status,comments:[{id,content,author,authorId,authorImageUrl,publishedDate,deleted,likedByCurrentUser,likeCount,replies}]}]}` |
| `POST /api/pullrequests/comments` | Adds a reply to an existing PR comment thread when `threadId` is supplied, or creates a new top-level comment thread when omitted. The body requires `pullRequestId` and nonblank `content`; returns the updated full thread | `{id, status, comments}` |
| `PATCH /api/pullrequests/{pullRequestId}/comments/{threadId}/status` | Updates the thread status; the body accepts `{"status":"RESOLVED"}` or `{"status":"ACTIVE"}` | `204 No Content` |
| `PATCH /api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}` | Updates a comment or reply authored by the current user; the body accepts `{"content":"Updated text"}` and the response contains the complete updated thread | `{id, status, comments}` |
| `DELETE /api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}` | Deletes a comment or reply authored by the current user; deleted items remain visible as tombstones in the returned full thread | `{id, status, comments}` |
| `PUT /api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}/like?repositoryId={repositoryId}` | Adds a comment like reaction and returns the updated comment | `{id, likedByCurrentUser, likeCount, ...}` |
| `DELETE /api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}/like?repositoryId={repositoryId}` | Removes the current user's like reaction and returns the updated comment | `{id, likedByCurrentUser, likeCount, ...}` |
| `GET /api/dashboard/summary?active=true&assigned=true&completed=false` | Selected active, assigned/review, and completed counts plus last refresh time | `{myActiveCount, myCompletedCount, completedSince, reviewCount, lastRefreshed}` |
| `GET /api/ui-config` | UI feature flags loaded during startup | `{repositoryGroupsEnabled, completedPullRequestsEnabled}` |
| `GET /actuator/health` | Spring Boot health check | `{status: "UP"}` |

The summary endpoint parameters default to `active=true`, `assigned=true`, and `completed=false`. The UI sends all three flags explicitly; `active` selects the user's active PR count, `assigned` selects the reviewer-assigned count, and `completed` selects the completed count. The UI enables completed counts only when that feature is enabled. UI visibility flags are configured in `dashboard.ui.repository-groups-enabled` and `dashboard.ui.completed-pull-requests-enabled` in `application.yml` (both default to `true`); a disabled section is hidden and its data is not requested.

Pull request DTOs include `targetBranch`, derived from Azure DevOps `targetRefName` with the `refs/heads/` prefix removed.

The completed-PR endpoint defaults to `P6M` (six calendar months), page `1`, and `pageSize=20`, configurable with `azure.devops.pr.my.completed.default-timeframe`, `azure.devops.pr.my.completed.default-page`, and `azure.devops.pr.my.completed.default-page-size` in `application.yml`. An explicit `timeframe` query parameter accepts Spring Boot duration units, for example `30d` (days), `30m` (minutes), or `2h` (hours); `m` means minutes. `pageSize` must be between 1 and 100.

The dashboard's **My Completed Pull Requests** tab uses this paginated endpoint and provides previous/next, direct page-number, and page-size controls. The Azure DevOps query filters by close time using `searchCriteria.queryTimeRangeType=closed` and `searchCriteria.minTime`; the response returns `hasNext` because the Azure DevOps API does not provide a global total for the paginated results.

All dashboard API handlers return reactive responses without blocking on Azure DevOps calls. On startup, UI configuration, user details, and the initially selected Active tab load independently; the summary request follows UI configuration so it can include completed counts only when enabled. After Active settles, Review and Completed load sequentially, with the selected tab first; repository groups load when enabled after Active settles or one second elapses. Refresh prioritizes the selected tab.

---

## Build & Package

The Maven build process automatically:
1. Compiles React frontend with Vite (`frontend/dist/`)
2. Copies frontend build into Spring Boot static resources
3. Packages everything into a single JAR with embedded static files

```bash
mvn clean verify
```

This runs Checkstyle using `checkstyle/checkstyle.xml` and `checkstyle/suppressions.xml`, then packages the application into a self-contained JAR.
JaCoCo instruments tests and generates the HTML coverage report at `target/site/jacoco/index.html`.

On pushes, CI deploys the Maven artifact after the build, CodeQL analysis, and dependency check all succeed. Pull requests run validation but do not publish artifacts. The CI build runs `verify` before SonarQube analysis so JaCoCo's XML report is generated and imported from `target/site/jacoco/jacoco.xml`.

---

## How Azure DevOps Authentication Works

The app uses **HTTP Basic Auth** with a Personal Access Token (PAT) as the password:

```
Authorization: Basic BASE64(":" + PAT)
```

(Username is intentionally empty; Azure DevOps uses the colon as delimiter.)

**User Resolution:**

On startup, the app calls:
```
GET https://app.vssps.visualstudio.com/_apis/profile/profiles/me?api-version=7.1
```

This returns your GUID (identity ID), which is used for subsequent queries:
- My PRs: `searchCriteria.creatorId={guid}`
- Review requests: `searchCriteria.reviewerId={guid}`

The PAT is configured at runtime and **never logged**.

---

## PR Info Column

Every PR table renders a unified **Info** column powered by the `PRInfoCell` component with:

- **PR details button** — always visible as the leading blue info icon
- **Status icon** — merge-readiness (click for details popover)
- **Auto-complete badge** _(purple play icon)_ — shown when auto-complete is enabled
- **Work-item count** _(link icon)_ — number of linked work items
- **Comment count** _(comment icon)_ — click to open the comment drawer with Active selected; Active/Resolved chips in the details popover open it with that status filter
- **Refresh button** _(rotate icon)_ — re-fetch that single PR without refreshing the whole dashboard

---

## Development Tips

### Enable WebClient request/response logging

In `application-local.yml`, add:

```yaml
logging:
  level:
    org.springframework.web.reactive.function.client: DEBUG
    reactor.netty.http.client: DEBUG
```

### Switch Azure DevOps project without rebuilding

Simply update `application-local.yml` and restart Spring Boot.  
The React frontend requires no changes — it calls the backend which reads config at startup.

### Adding a new Phase 2 feature (Stories)

1. Add new Azure DevOps API call in `AzureDevOpsClient`
2. Add a new `StoryDto` in `model/`
3. Add a new `StoryService`
4. Add endpoints to a new `StoryController` (or extend `PullRequestController`)
5. Add a new `StoryTable.tsx` component in `frontend/src/components/`
6. Wire it up in `App.tsx`
