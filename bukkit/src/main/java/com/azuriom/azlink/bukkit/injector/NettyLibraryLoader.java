package com.azuriom.azlink.bukkit.injector;

import com.azuriom.azlink.common.AzLinkPlugin;
import io.netty.util.Version;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Since Spigot 1.19, netty-codec-http is no longer included, so we need to manually load it.
 * <p>
 * We are not including it in the plugin.yml 'libraries' list, because it's not needed for all Minecraft versions,
 * and the Netty version changes between Minecraft versions.
 */
public class NettyLibraryLoader {

    private static final String MAVEN_CENTRAL = "https://repo1.maven.org/maven2/%s/%s/%s/%s-%s.jar";

    private final AzLinkPlugin plugin;
    private final Path libsFolder;

    public NettyLibraryLoader(AzLinkPlugin plugin) {
        this.plugin = plugin;
        this.libsFolder = plugin.getPlatform().getDataDirectory().resolve("libs");
    }

    public void loadRequiredLibraries() throws Exception {
        if (isHttpCodecAvailable()) {
            // netty-codec-http is already loaded
            return;
        }

        this.plugin.getLogger().info("Loading netty-codec-http...");

        String version = identifyNettyVersion();
        URLClassLoader libraryLoader = loadLibrary("io.netty", "netty-codec-http", version);

        if (isHttpCodecAvailable()) {
            return; // Correctly downloaded and loaded
        }

        // The jar may be invalid, retry
        this.plugin.getLogger().warn("Invalid netty-codec-http library, downloading it again...");

        libraryLoader.close();
        Files.deleteIfExists(getLibraryPath("netty-codec-http", version));
        loadLibrary("io.netty", "netty-codec-http", version);

        if (!isHttpCodecAvailable()) {
            throw new IllegalStateException("Unable to load netty-codec-http v" + version);
        }

        this.plugin.getLogger().info("Loaded netty-codec-http successfully.");
    }

    private URLClassLoader loadLibrary(String groupId, String artifactId, String version) throws Exception {
        Path jar = getLibraryPath(artifactId, version);

        if (!Files.exists(jar)) {
            Files.createDirectories(jar.getParent());

            this.plugin.getLogger().warn("Downloading " + artifactId + " v" + version + "...");

            String url = String.format(MAVEN_CENTRAL, groupId.replace('.', '/'), artifactId, version, artifactId, version);

            // Download to a temporary file first to avoid keeping a corrupted jar if the download fails
            Path tempJar = Files.createTempFile(jar.getParent(), artifactId, ".jar.tmp");

            try (InputStream in = openConnection(url).getInputStream()) {
                Files.copy(in, tempJar, StandardCopyOption.REPLACE_EXISTING);
                Files.move(tempJar, jar, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tempJar);
            }

            this.plugin.getLogger().info("Successfully downloaded " + artifactId + ".");
        }

        URL[] urls = {jar.toUri().toURL()};
        ClassLoader classLoader = this.plugin.getClass().getClassLoader();
        Field classLoaderField = classLoader.getClass().getDeclaredField("libraryLoader");

        URLClassLoader libraryLoader = new URLClassLoader(urls, classLoader.getParent());

        classLoaderField.setAccessible(true);
        classLoaderField.set(classLoader, libraryLoader);

        return libraryLoader;
    }

    private Path getLibraryPath(String artifactId, String version) {
        return this.libsFolder.resolve(artifactId + "-" + version + ".jar");
    }

    private boolean isHttpCodecAvailable() {
        try {
            Class.forName("io.netty.handler.codec.http.HttpServerCodec");

            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    private URLConnection openConnection(String url) throws IOException {
        URLConnection conn = URI.create(url).toURL().openConnection();
        conn.setConnectTimeout(10_000);
        conn.setReadTimeout(10_000);
        return conn;
    }

    private String identifyNettyVersion() {
        Version version = Version.identify().get("netty-codec");

        return version != null ? version.artifactVersion() : "4.1.97.Final";
    }
}
