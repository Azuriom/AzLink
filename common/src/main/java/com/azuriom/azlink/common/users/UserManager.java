package com.azuriom.azlink.common.users;

import com.azuriom.azlink.common.AzLinkPlugin;
import com.azuriom.azlink.common.data.UserInfo;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class UserManager {

    private final Map<String, UserInfo> usersByName = new ConcurrentHashMap<>();
    private final AzLinkPlugin plugin;

    public UserManager(AzLinkPlugin plugin) {
        this.plugin = plugin;
    }

    public Optional<UserInfo> getUserByName(String name) {
        if (name == null) {
            return Optional.empty();
        }

        return Optional.ofNullable(this.usersByName.get(name.toLowerCase(Locale.ROOT)));
    }

    public void addUser(UserInfo user) {
        this.usersByName.put(user.getName().toLowerCase(Locale.ROOT), user);
    }

    public CompletableFuture<UserInfo> editMoney(UserInfo user, MoneyAction action, double amount) {
        return this.plugin.getHttpClient().editMoney(user, action.toString(), amount)
                .thenApply(result -> {
                    user.setMoney(result.getNewBalance());
                    return user;
                });
    }

    /**
     * @deprecated Use {@link #editMoney(UserInfo, MoneyAction, double)} instead.
     */
    @Deprecated
    public CompletableFuture<UserInfo> editMoney(UserInfo user, String action, double amount) {
        return editMoney(user, MoneyAction.valueOf(action.toUpperCase(Locale.ROOT)), amount);
    }
}
