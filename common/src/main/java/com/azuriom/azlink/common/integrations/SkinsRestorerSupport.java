package com.azuriom.azlink.common.integrations;

import com.azuriom.azlink.common.AzLinkPlugin;

/**
 * Checks the SkinsRestorer API version before loading {@link BaseSkinsRestorer}.
 */
public final class SkinsRestorerSupport {

    private SkinsRestorerSupport() {
        throw new UnsupportedOperationException();
    }

    public static boolean isSupported(AzLinkPlugin plugin) {
        try {
            Class.forName("net.skinsrestorer.api.SkinsRestorer");

            return true;
        } catch (ClassNotFoundException e) {
            plugin.getLogger().error("SkinsRestorer integration requires SkinsRestorer v15.0.0 or higher");

            return false;
        }
    }
}
