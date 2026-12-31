package com.azuriom.azlink.common.utils;

import com.azuriom.azlink.common.AzLinkPlugin;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

public class UpdateChecker {

    private static final String RELEASE_URL = "https://api.github.com/repos/Azuriom/AzLink/releases/latest";
    private static final int TIMEOUT = 5_000; // 5 seconds

    private final AzLinkPlugin plugin;

    public UpdateChecker(AzLinkPlugin plugin) {
        this.plugin = plugin;
    }

    public static int compareVersions(String version1, String version2)
            throws NumberFormatException {
        Objects.requireNonNull(version1, "version1");
        Objects.requireNonNull(version2, "version2");

        String[] version1Parts = parseVersion(version1).split("\\.");
        String[] version2Parts = parseVersion(version2).split("\\.");
        int maxLength = Math.max(version1Parts.length, version2Parts.length);

        for (int i = 0; i < maxLength; i++) {
            int v1 = i < version1Parts.length ? Integer.parseInt(version1Parts[i]) : 0;
            int v2 = i < version2Parts.length ? Integer.parseInt(version2Parts[i]) : 0;

            if (v1 != v2) {
                return Integer.compare(v1, v2);
            }
        }

        return 0;
    }

    private static String parseVersion(String version) {
        return version.replace("v", "").replace("-SNAPSHOT", "");
    }

    public void checkUpdates() {
        try {
            URLConnection conn = URI.create(RELEASE_URL).toURL().openConnection();
            conn.setConnectTimeout(TIMEOUT);
            conn.setReadTimeout(TIMEOUT);

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                JsonObject json = AzLinkPlugin.getGson().fromJson(reader, JsonObject.class);
                JsonElement lastVersionJson = json.get("tag_name");

                if (lastVersionJson == null) {
                    return;
                }

                String currentVersion = this.plugin.getPlatform().getPluginVersion();
                String lastVersion = lastVersionJson.getAsString();

                if (compareVersions(lastVersion, currentVersion) > 0) {
                    this.plugin.getLogger().warn("A new update of AzLink is available: " + lastVersion);
                    this.plugin.getLogger().warn("You can download it on https://azuriom.com/azlink");
                }
            }
        } catch (IOException | JsonParseException | NumberFormatException e) {
            this.plugin.getLogger().warn("Failed to check for updates: " + e.getMessage());
        }
    }
}
