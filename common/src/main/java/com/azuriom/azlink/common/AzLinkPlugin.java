package com.azuriom.azlink.common;

import com.azuriom.azlink.common.command.AzLinkCommand;
import com.azuriom.azlink.common.command.CommandSender;
import com.azuriom.azlink.common.config.PluginConfig;
import com.azuriom.azlink.common.data.PlatformData;
import com.azuriom.azlink.common.data.PlayerData;
import com.azuriom.azlink.common.data.ServerData;
import com.azuriom.azlink.common.data.SystemData;
import com.azuriom.azlink.common.data.WorldData;
import com.azuriom.azlink.common.gson.InstantAdapter;
import com.azuriom.azlink.common.http.client.HttpClient;
import com.azuriom.azlink.common.http.server.HttpServer;
import com.azuriom.azlink.common.http.server.NettyHttpServer;
import com.azuriom.azlink.common.logger.LoggerAdapter;
import com.azuriom.azlink.common.scheduler.SchedulerAdapter;
import com.azuriom.azlink.common.tasks.FetcherTask;
import com.azuriom.azlink.common.users.UserManager;
import com.azuriom.azlink.common.utils.SystemUtils;
import com.azuriom.azlink.common.utils.UpdateChecker;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public class AzLinkPlugin {

    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(Instant.class, new InstantAdapter())
            .create();
    private static final Gson GSON_PRETTY_PRINT = new GsonBuilder()
            .setPrettyPrinting()
            .registerTypeAdapter(Instant.class, new InstantAdapter())
            .create();

    private final HttpClient httpClient = new HttpClient(this);
    private final UserManager userManager = new UserManager(this);

    private final AzLinkCommand command = new AzLinkCommand(this);

    private final FetcherTask fetcherTask = new FetcherTask(this);

    private final AzLinkPlatform platform;

    private PluginConfig config = new PluginConfig(null, null);
    private HttpServer httpServer;
    private Path configFile;

    private boolean logCpuError = true;

    public AzLinkPlugin(AzLinkPlatform platform) {
        this.platform = platform;
    }

    public void init() {
        this.configFile = this.platform.getDataDirectory().resolve("config.json");

        try (BufferedReader reader = Files.newBufferedReader(this.configFile)) {
            PluginConfig config = GSON.fromJson(reader, PluginConfig.class);

            if (config != null) {
                this.config = config;
            }
        } catch (NoSuchFileException e) {
            // ignore, not setup yet
        } catch (IOException | JsonParseException e) {
            // Keep going with the default config, so the plugin can still be setup with '/azlink setup'
            getLogger().error("Error while loading configuration", e);
        }

        // Add a random start delay to prevent heavy load on shared web hosts
        // caused by many servers sending requests at the same time
        LocalDateTime start = LocalDateTime.now()
                .truncatedTo(ChronoUnit.MINUTES)
                .plusMinutes(1)
                .plusSeconds(1 + (long) (Math.random() * 30));
        long startDelay = Duration.between(LocalDateTime.now(), start).toMillis();
        long repeatDelay = TimeUnit.MINUTES.toMillis(1);

        getScheduler().scheduleAsyncRepeating(this.fetcherTask, startDelay, repeatDelay, TimeUnit.MILLISECONDS);

        if (!this.config.isValid()) {
            getLogger().warn("Invalid configuration, please use '/azlink' to setup the plugin.");
            return;
        }

        restartHttpServer();

        if (this.config.hasUpdatesCheck()) {
            UpdateChecker updateChecker = new UpdateChecker(this);

            getScheduler().executeAsync(updateChecker::checkUpdates);
        }

        this.httpClient.verifyStatus()
                .thenRun(() -> getLogger().info("Successfully connected to " + this.config.getSiteUrl()))
                .exceptionally(ex -> {
                    getLogger().warn("Unable to verify the website connection: " + ex.getMessage());

                    return null;
                });
    }

    public void restartHttpServer() {
        if (this.httpServer != null) {
            this.httpServer.stop();
            this.httpServer = null;
        }

        // Only create the server when needed, as it can require downloading libraries
        if (!this.config.hasInstantCommands()) {
            return;
        }

        this.httpServer = createHttpServer();

        if (this.httpServer != null) {
            this.httpServer.start();
        }
    }

    public void shutdown() {
        // Stop the HTTP server first, so it doesn't trigger fetches when the scheduler is stopped
        if (this.httpServer != null) {
            getLogger().info("Stopping HTTP server");
            this.httpServer.stop();
        }

        getLogger().info("Shutting down scheduler");

        try {
            getScheduler().shutdown();
        } catch (Exception e) {
            getLogger().warn("Error while shutting down scheduler", e);
        }
    }

    public void saveConfig() throws IOException {
        if (!Files.isDirectory(this.platform.getDataDirectory())) {
            Files.createDirectories(this.platform.getDataDirectory());
        }

        try (BufferedWriter writer = Files.newBufferedWriter(this.configFile)) {
            GSON_PRETTY_PRINT.toJson(this.config, writer);
        }
    }

    public AzLinkCommand getCommand() {
        return this.command;
    }

    public ServerData getServerData(boolean fullData) {
        List<PlayerData> players = this.platform.getOnlinePlayers()
                .map(CommandSender::toData)
                .collect(Collectors.toList());
        int max = this.platform.getMaxPlayers();

        double cpuUsage = getCpuUsage();

        String version = this.platform.getPluginVersion();
        SystemData system = fullData ? new SystemData(SystemUtils.getMemoryUsage(), cpuUsage) : null;
        WorldData world = fullData ? this.platform.getWorldData().orElse(null) : null;
        PlatformData platformData = this.platform.getPlatformData();

        return new ServerData(platformData, version, players, max, system, world, fullData);
    }

    public CompletableFuture<Void> fetch() {
        return this.fetcherTask.fetch();
    }

    public LoggerAdapter getLogger() {
        return this.platform.getLoggerAdapter();
    }

    public SchedulerAdapter getScheduler() {
        return this.platform.getSchedulerAdapter();
    }

    public PluginConfig getConfig() {
        return this.config;
    }

    public AzLinkPlatform getPlatform() {
        return this.platform;
    }

    public HttpClient getHttpClient() {
        return this.httpClient;
    }

    public UserManager getUserManager() {
        return this.userManager;
    }

    protected HttpServer createHttpServer() {
        try {
            // Not included in all servers (e.g. Sponge for Minecraft 1.19+, or Nukkit)
            Class.forName("io.netty.handler.codec.http.HttpServerCodec");
            Class.forName("io.netty.handler.timeout.ReadTimeoutHandler");
        } catch (ClassNotFoundException e) {
            getLogger().warn("Instant commands are not available on this server, as the Netty HTTP codec is missing.");
            getLogger().warn("Commands will be sent every minute instead.");
            return null;
        }

        return new NettyHttpServer(this);
    }

    private double getCpuUsage() {
        try {
            return SystemUtils.getCpuUsage();
        } catch (Throwable t) {
            if (this.logCpuError) {
                this.logCpuError = false;

                getLogger().warn("Error while retrieving CPU usage", t);
            }
        }
        return -1;
    }

    public boolean isConfigured() {
        return this.config != null && this.config.isValid();
    }

    public static Gson getGson() {
        return GSON;
    }

    public static Gson getGsonPrettyPrint() {
        return GSON_PRETTY_PRINT;
    }
}
