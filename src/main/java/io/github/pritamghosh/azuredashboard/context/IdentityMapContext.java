package io.github.pritamghosh.azuredashboard.context;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequest;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequestThread;
import io.github.pritamghosh.azuredashboard.model.IdentityDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Holds Azure DevOps identity names for the lifetime of the application and
 * persists a snapshot asynchronously after updates become quiet.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IdentityMapContext implements SmartLifecycle {

    private static final int QUEUE_CAPACITY = 1_024;
    private static final long QUIET_PERIOD_NANOS = TimeUnit.SECONDS.toNanos(3);
    private static final String SNAPSHOT_FILE_NAME = "azure-dashboard-identities.json";

    private final ObjectMapper objectMapper;
    private final BlockingQueue<IdentityBatch> pendingUpdates =
            new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private final Map<String, IdentityDto> displayNamesById = new HashMap<>();
    private final Map<String, String> idsByDisplayName = new HashMap<>();
    private final Object identityLock = new Object();

    private volatile boolean running;
    private Thread workerThread;

    public void updateIdentity(String id, String displayName, String email, String imageUrl) {
        if (StringUtils.isAnyBlank(id, displayName)) {
            return;
        }
        enqueue(new SingleIdentityBatch(new IdentityDto(id, displayName, email, imageUrl)));
    }

    public void enqueuePullRequests(List<AzurePullRequest> pullRequests) {
        if (CollectionUtils.isEmpty(pullRequests)) {
            return;
        }
        enqueue(new PullRequestBatch(pullRequests));
    }

    public void enqueueThreads(List<AzurePullRequestThread> threads) {
        if (CollectionUtils.isEmpty(threads)) {
            return;
        }
        enqueue(new ThreadBatch(threads));
    }

    public IdentityDto getIdentityById(String id) {
        if (StringUtils.isBlank(id)) {
            return null;
        }
        synchronized (identityLock) {
            return displayNamesById.get(normalizeId(id));
        }
    }

    public List<IdentityDto> searchByDisplayName(String query) {
        if (StringUtils.isBlank(query)) {
            return List.of();
        }
        synchronized (identityLock) {
            return displayNamesById.values().stream()
                    .filter(identity -> Strings.CI.startsWith(identity.displayName(), query))
                    .sorted((first, second) -> Strings.CI.compare(
                            first.displayName(), second.displayName()))
                    .toList();
        }
    }

    private void enqueue(IdentityBatch batch) {
        if (!pendingUpdates.offer(batch)) {
            log.warn("Identity update queue is full; dropping {}",
                    batch.getClass().getSimpleName());
        }
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        loadSnapshot();
        running = true;
        workerThread = new Thread(this::processUpdates, "azure-identity-map-worker");
        workerThread.setDaemon(true);
        workerThread.setPriority(Thread.NORM_PRIORITY - 1);
        workerThread.start();
    }

    @Override
    public synchronized void stop() {
        running = false;
        if (workerThread == null) {
            return;
        }

        workerThread.interrupt();
        try {
            workerThread.join();
            workerThread = null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Interrupted while waiting for the identity map worker to stop", e);
        }
    }

    @Override
    public void stop(Runnable callback) {
        stop();
        callback.run();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public boolean isAutoStartup() {
        return true;
    }

    @Override
    public int getPhase() {
        return Integer.MIN_VALUE;
    }

    private void processUpdates() {
        boolean dirty = false;
        long lastUpdateNanos = 0;

        while (running || !pendingUpdates.isEmpty()) {
            try {
                IdentityBatch batch = pollNextBatch(dirty, lastUpdateNanos);
                if (batch == null) {
                    if (isQuietPeriodElapsed(dirty, lastUpdateNanos)) {
                        writeSnapshot();
                        dirty = false;
                    }
                    continue;
                }
                if (processBatch(batch)) {
                    dirty = true;
                    lastUpdateNanos = System.nanoTime();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (running) {
                    log.warn("Identity map worker was interrupted unexpectedly", e);
                    running = false;
                }
            }
        }

        if (dirty) {
            writeSnapshot();
        }
    }

    private IdentityBatch pollNextBatch(boolean dirty, long lastUpdateNanos) throws InterruptedException {
        if (!running) {
            return pendingUpdates.poll();
        }
        if (!dirty) {
            return pendingUpdates.poll(250, TimeUnit.MILLISECONDS);
        }
        long remainingNanos = QUIET_PERIOD_NANOS - (System.nanoTime() - lastUpdateNanos);
        return remainingNanos <= 0
                ? null
                : pendingUpdates.poll(remainingNanos, TimeUnit.NANOSECONDS);
    }

    private boolean isQuietPeriodElapsed(boolean dirty, long lastUpdateNanos) {
        return dirty && System.nanoTime() - lastUpdateNanos >= QUIET_PERIOD_NANOS;
    }

    private boolean processBatch(IdentityBatch batch) {
        Map<String, IdentityDto> discovered = new LinkedHashMap<>();
        if (batch instanceof PullRequestBatch(var pullRequests)) {
            collectPullRequestIdentities(pullRequests, discovered);
        } else if (batch instanceof ThreadBatch(var threads)) {
            collectThreadIdentities(threads, discovered);
        } else if (batch instanceof SingleIdentityBatch(var identity)) {
            addIdentity(discovered, identity);
        }

        return mergeIdentities(discovered);
    }

    private void collectPullRequestIdentities(
            List<AzurePullRequest> pullRequests,
            Map<String, IdentityDto> discovered) {
        for (AzurePullRequest pullRequest : pullRequests) {
            if (pullRequest == null) {
                continue;
            }
            addIdentity(discovered, pullRequest.getCreatedBy());
            addIdentity(discovered, pullRequest.getClosedBy());
            addIdentity(discovered, pullRequest.getAutoCompleteSetBy());
            if (CollectionUtils.isNotEmpty(pullRequest.getReviewers())) {
                pullRequest.getReviewers().forEach(reviewer -> {
                    if (reviewer != null) {
                        addIdentity(discovered, reviewer.getId(), reviewer.getDisplayName(),
                                reviewer.getUniqueName(), reviewer.getImageUrl());
                    }
                });
            }
        }
    }

    private void collectThreadIdentities(
            List<AzurePullRequestThread> threads,
            Map<String, IdentityDto> discovered) {
        for (AzurePullRequestThread thread : threads) {
            if (thread == null) {
                continue;
            }
            if (MapUtils.isNotEmpty(thread.getIdentities())) {
                thread.getIdentities().values().forEach(identity -> addIdentity(discovered, identity));
            }
            if (CollectionUtils.isNotEmpty(thread.getComments())) {
                thread.getComments().forEach(comment -> {
                    if (comment != null) {
                        addIdentity(discovered, comment.getAuthor());
                    }
                });
            }
        }
    }

    private void addIdentity(Map<String, IdentityDto> identities, AzurePullRequest.Identity identity) {
        if (identity != null) {
            addIdentity(identities, identity.getId(), identity.getDisplayName(),
                    identity.getUniqueName(), identity.getImageUrl());
        }
    }

    private void addIdentity(
            Map<String, IdentityDto> identities,
            String id,
            String displayName,
            String email,
            String imageUrl) {
        if (StringUtils.isNoneBlank(id, displayName)) {
            IdentityDto updatedIdentity = new IdentityDto(id, displayName, email, imageUrl);
            identities.merge(id, updatedIdentity, (previous, updated) -> new IdentityDto(
                    id,
                    updated.displayName(),
                    StringUtils.defaultIfBlank(updated.email(), previous.email()),
                    StringUtils.defaultIfBlank(updated.imageUrl(), previous.imageUrl())));
        }
    }

    private void addIdentity(Map<String, IdentityDto> identities, IdentityDto identity) {
        if (identity != null) {
            addIdentity(identities, identity.id(), identity.displayName(), identity.email(), identity.imageUrl());
        }
    }

    private boolean mergeIdentities(Map<String, IdentityDto> updates) {
        synchronized (identityLock) {
            boolean changed = false;
            for (Map.Entry<String, IdentityDto> entry : updates.entrySet()) {
                IdentityDto identity = entry.getValue();
                if (identity != null && StringUtils.isNoneBlank(entry.getKey(), identity.displayName())) {
                    changed |= putIdentity(entry.getKey(), identity);
                }
            }
            return changed;
        }
    }

    private boolean putIdentity(String id, IdentityDto updatedIdentity) {
        id = normalizeId(id);
        String normalizedDisplayName = normalizeDisplayName(updatedIdentity.displayName());
        IdentityDto previousIdentity = displayNamesById.get(id);
        IdentityDto identity = new IdentityDto(
                id,
                updatedIdentity.displayName(),
                StringUtils.defaultIfBlank(updatedIdentity.email(),
                        previousIdentity == null ? null : previousIdentity.email()),
                StringUtils.defaultIfBlank(updatedIdentity.imageUrl(),
                        previousIdentity == null ? null : previousIdentity.imageUrl()));
        String previousId = idsByDisplayName.get(normalizedDisplayName);
        boolean changed = !identity.equals(previousIdentity) || !id.equals(previousId);

        if (previousIdentity != null) {
            idsByDisplayName.remove(normalizeDisplayName(previousIdentity.displayName()), id);
        }
        if (previousId != null) {
            displayNamesById.remove(previousId);
        }
        displayNamesById.put(id, identity);
        idsByDisplayName.put(normalizedDisplayName, id);
        return changed;
    }

    private String normalizeId(String id) {
        return StringUtils.lowerCase(id, Locale.ROOT);
    }

    private String normalizeDisplayName(String displayName) {
        return StringUtils.lowerCase(displayName, Locale.ROOT);
    }

    private void loadSnapshot() {
        Path snapshotPath = Path.of(System.getProperty("java.io.tmpdir"))
                .resolve(SNAPSHOT_FILE_NAME);
        if (!Files.exists(snapshotPath)) {
            return;
        }

        try {
            Map<String, Object> savedIdentities = objectMapper.readValue(
                    Files.readString(snapshotPath),
                    new TypeReference<>() {});
            Map<String, IdentityDto> identityUpdates = parseSnapshotIdentities(savedIdentities, snapshotPath);
            if (!identityUpdates.isEmpty() && mergeIdentities(identityUpdates)) {
                log.info("Loaded {} Azure DevOps identities from {}",
                        getIdentityCount(), snapshotPath);
            }
        } catch (IOException e) {
            log.error("Failed to load the Azure DevOps identity map from {}", snapshotPath, e);
        }
    }

    private Map<String, IdentityDto> parseSnapshotIdentities(
            Map<String, Object> savedIdentities,
            Path snapshotPath) {
        Map<String, IdentityDto> identityUpdates = new LinkedHashMap<>();
        if (MapUtils.isEmpty(savedIdentities)) {
            return identityUpdates;
        }
        savedIdentities.forEach((id, value) -> {
            IdentityDto identity = parseSnapshotIdentity(id, value, snapshotPath);
            if (identity != null) {
                identityUpdates.put(id, identity);
            }
        });
        return identityUpdates;
    }

    private IdentityDto parseSnapshotIdentity(String id, Object value, Path snapshotPath) {
        return switch (value) {
            case null -> invalidSnapshotIdentity(id, snapshotPath);
            case String displayName -> new IdentityDto(id, displayName, null, null);
            case Map<?, ?> identity -> parseSnapshotIdentityObject(id, identity, snapshotPath);
            default -> invalidSnapshotIdentity(id, snapshotPath);
        };
    }

    private IdentityDto parseSnapshotIdentityObject(
            String id,
            Map<?, ?> identity,
            Path snapshotPath) {
        Object displayName = identity.get("displayName");
        if (!(displayName instanceof String name)) {
            return invalidSnapshotIdentity(id, snapshotPath);
        }
        return new IdentityDto(
                id,
                name,
                snapshotString(identity.get("email")),
                snapshotString(identity.get("imageUrl")));
    }

    private String snapshotString(Object value) {
        return value instanceof String string ? string : null;
    }

    private IdentityDto invalidSnapshotIdentity(String id, Path snapshotPath) {
        log.warn("Skipping invalid identity entry for ID {} in {}", id, snapshotPath);
        return null;
    }

    private int getIdentityCount() {
        synchronized (identityLock) {
            return displayNamesById.size();
        }
    }

    private interface IdentityBatch {
    }

    private record PullRequestBatch(List<AzurePullRequest> pullRequests) implements IdentityBatch {
    }

    private record ThreadBatch(List<AzurePullRequestThread> threads) implements IdentityBatch {
    }

    private record SingleIdentityBatch(IdentityDto identity) implements IdentityBatch {
    }

    private void writeSnapshot() {
        Path tempDirectory = Path.of(System.getProperty("java.io.tmpdir"));
        Path snapshotPath = tempDirectory.resolve(SNAPSHOT_FILE_NAME);
        Path stagingPath = null;

        try {
            Map<String, IdentityDto> snapshot;
            synchronized (identityLock) {
                snapshot = new TreeMap<>(displayNamesById);
            }
            String json = objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(snapshot);
            Files.createDirectories(tempDirectory);
            stagingPath = Files.createTempFile(tempDirectory, "azure-dashboard-identities-", ".tmp");
            Files.writeString(stagingPath, json + System.lineSeparator(), StandardCharsets.UTF_8);
            moveSnapshot(stagingPath, snapshotPath);

            log.debug("Azure DevOps identity map after quiet period:\n{}", json);
            log.info("Azure DevOps identity snapshot saved to {}", snapshotPath);
        } catch (IOException e) {
            log.error("Failed to write the Azure DevOps identity map snapshot", e);
        } finally {
            deleteStagingFile(stagingPath);
        }
    }

    private void deleteStagingFile(Path stagingPath) {
        if (stagingPath == null) {
            return;
        }
        try {
            Files.deleteIfExists(stagingPath);
        } catch (IOException e) {
            log.warn("Failed to remove temporary identity snapshot file {}", stagingPath, e);
        }
    }

    private void moveSnapshot(Path stagingPath, Path snapshotPath) throws IOException {
        try {
            Files.move(stagingPath, snapshotPath,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException | FileAlreadyExistsException _) {
            Files.move(stagingPath, snapshotPath, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
