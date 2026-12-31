package com.azuriom.azlink.common.tasks;

import com.azuriom.azlink.common.AzLinkPlugin;
import com.azuriom.azlink.common.command.CommandSender;
import com.azuriom.azlink.common.data.UserInfo;
import com.azuriom.azlink.common.data.WebsiteResponse;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public class FetcherTask implements Runnable {

    private static final Duration MIN_FETCH_INTERVAL = Duration.ofSeconds(5);

    private final AzLinkPlugin plugin;

    private volatile Instant lastFullDataSent = Instant.MIN;
    private Instant lastRequest = Instant.MIN;
    private CompletableFuture<Void> pendingFetch;

    public FetcherTask(AzLinkPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        if (isRateLimited(Instant.now())) {
            return; // A request was just sent, no need to send another one
        }

        fetch();
    }

    public synchronized CompletableFuture<Void> fetch() {
        Instant now = Instant.now();

        if (!this.plugin.getConfig().isValid()) {
            return CompletableFuture.completedFuture(null);
        }

        if (this.pendingFetch != null) {
            return this.pendingFetch;
        }

        return isRateLimited(now) ? scheduleFetch(now) : sendRequest(now);
    }

    private synchronized boolean isRateLimited(Instant now) {
        return this.lastRequest.isAfter(now.minus(MIN_FETCH_INTERVAL));
    }

    private synchronized CompletableFuture<Void> sendPendingRequest() {
        this.pendingFetch = null;

        return sendRequest(Instant.now());
    }

    private CompletableFuture<Void> sendRequest(Instant now) {
        this.plugin.getPlatform().prepareDataAsync();
        this.lastRequest = now;

        Executor sync = this.plugin.getScheduler().syncExecutor();
        Executor async = this.plugin.getScheduler().asyncExecutor();

        LocalDateTime currentTime = LocalDateTime.now();
        boolean sendFullData = currentTime.getMinute() % 15 == 0
                && this.lastFullDataSent.isBefore(now.minusSeconds(60));

        return CompletableFuture.supplyAsync(() -> this.plugin.getServerData(sendFullData), sync)
                .thenComposeAsync(this.plugin.getHttpClient()::postData, async)
                .thenAcceptAsync(res -> handleResponse(res, sendFullData), sync)
                .whenComplete((v, ex) -> {
                    // Logged here and not by the callers, as they can share the same request
                    if (ex != null) {
                        this.plugin.getLogger().error("Unable to send data to the website: " + ex.getMessage());
                    }
                });
    }

    private CompletableFuture<Void> scheduleFetch(Instant now) {
        long delay = Duration.between(now, this.lastRequest.plus(MIN_FETCH_INTERVAL)).toMillis();
        CompletableFuture<Void> trigger = new CompletableFuture<>();

        this.pendingFetch = trigger.thenCompose(v -> sendPendingRequest());
        this.plugin.getScheduler().scheduleAsyncLater(() -> trigger.complete(null), delay, TimeUnit.MILLISECONDS);

        return this.pendingFetch;
    }

    private void handleResponse(WebsiteResponse response, boolean sendFullData) {
        if (response == null) {
            return;
        }

        if (sendFullData) {
            this.lastFullDataSent = Instant.now();
        }

        if (response.getUsers() != null) {
            for (UserInfo user : response.getUsers()) {
                this.plugin.getUserManager().addUser(user);
            }
        }

        if (response.getCommands() == null || response.getCommands().isEmpty()) {
            return;
        }

        dispatchCommands(response.getCommands());
    }

    private void dispatchCommands(Map<String, List<String>> commands) {
        this.plugin.getLogger().info("Dispatching commands to " + commands.size() + " players.");

        Map<String, CommandSender> players = this.plugin.getPlatform()
                .getOnlinePlayers()
                .collect(Collectors.toMap(cs -> cs.getName().toLowerCase(Locale.ROOT), p -> p, (p1, p2) -> {
                    String player1 = p1.getName() + " (" + p1.getUuid() + ')';
                    String player2 = p2.getName() + " (" + p2.getUuid() + ')';
                    this.plugin.getLogger().warn("Duplicate players names: " + player1 + " / " + player2);
                    return p1;
                }));

        for (Map.Entry<String, List<String>> entry : commands.entrySet()) {
            String playerName = entry.getKey();
            CommandSender player = players.get(playerName.toLowerCase(Locale.ROOT));

            if (player != null) {
                playerName = player.getName();
            }

            for (String command : entry.getValue()) {
                command = command.replace("{player}", playerName)
                        .replace("{name}", playerName)
                        .replace("{uuid}", player != null ? player.getUuid().toString() : "?");

                this.plugin.getLogger().info("Dispatching command for player " + playerName + ": " + command);

                try {
                    this.plugin.getPlatform().dispatchConsoleCommand(command);
                } catch (Exception e) {
                    // Don't skip the remaining commands if one of them fails
                    this.plugin.getLogger().error("Error while dispatching command: " + command, e);
                }
            }
        }
    }
}
