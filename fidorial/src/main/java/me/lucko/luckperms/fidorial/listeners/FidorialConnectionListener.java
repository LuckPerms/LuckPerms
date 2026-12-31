/*
 * This file is part of LuckPerms, licensed under the MIT License.
 *
 *  Copyright (c) lucko (Luck) <luck@lucko.me>
 *  Copyright (c) contributors
 *
 *  Permission is hereby granted, free of charge, to any person obtaining a copy
 *  of this software and associated documentation files (the "Software"), to deal
 *  in the Software without restriction, including without limitation the rights
 *  to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 *  copies of the Software, and to permit persons to whom the Software is
 *  furnished to do so, subject to the following conditions:
 *
 *  The above copyright notice and this permission notice shall be included in all
 *  copies or substantial portions of the Software.
 *
 *  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 *  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 *  FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 *  AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 *  LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 *  OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 *  SOFTWARE.
 */

package me.lucko.luckperms.fidorial.listeners;

import com.google.gson.JsonElement;
import fr.fidorial.entity.player.OfflinePlayerManager;
import fr.fidorial.entity.player.Player;
import fr.fidorial.entity.player.profile.PlayerProfile;
import fr.fidorial.event.EventBus;
import fr.fidorial.event.EventPriority;
import fr.fidorial.event.connection.ConnectionCloseEvent;
import fr.fidorial.event.connection.ConnectionLoginAttemptEvent;
import fr.fidorial.event.player.PlayerJoinEvent;
import fr.fidorial.event.player.PlayerQuitEvent;
import fr.fidorial.network.Connection;
import me.lucko.luckperms.common.config.ConfigKeys;
import me.lucko.luckperms.common.locale.Message;
import me.lucko.luckperms.common.locale.TranslationManager;
import me.lucko.luckperms.common.model.User;
import me.lucko.luckperms.common.plugin.util.AbstractConnectionListener;
import me.lucko.luckperms.fidorial.LPFidorialPlugin;
import me.lucko.luckperms.fidorial.loader.AdventureBridge;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class FidorialConnectionListener extends AbstractConnectionListener {
    private final LPFidorialPlugin plugin;

    /**
     * The open connections which user data has been loaded for
     */
    private final Map<Connection, UUID> connections = new ConcurrentHashMap<>();

    private final Set<Connection> deniedLogin = ConcurrentHashMap.newKeySet();

    public FidorialConnectionListener(final LPFidorialPlugin plugin) {
        super(plugin);
        this.plugin = plugin;
    }

    public void register(final EventBus bus) {
        bus.subscribe(ConnectionLoginAttemptEvent.class, EventPriority.LOW, this::onLoginAttempt);
        bus.subscribe(ConnectionLoginAttemptEvent.class, EventPriority.MONITOR, this::onLoginAttemptMonitor);
        bus.subscribe(PlayerJoinEvent.class, EventPriority.LOWEST, this::onPlayerJoin);
        bus.subscribe(PlayerQuitEvent.class, EventPriority.MONITOR, this::onPlayerQuit);
        bus.subscribe(ConnectionCloseEvent.class, EventPriority.MONITOR, this::onConnectionClose);
    }

    private void onLoginAttempt(final ConnectionLoginAttemptEvent e) {
        /* Called when the player first attempts a connection with the server.
           Listening on LOW priority, so the data is there for the plugins which listen after us.

           The connection may already be refused at this point (the player is banned, the server is full, etc).
           The data is loaded anyway: other plugins are allowed to let the player in, and are likely to
           check for a permission to decide. */

        final PlayerProfile profile = e.profile();
        final UUID uniqueId = profile.uuid();
        final String username = profile.name();

        if (this.plugin.getConfiguration().get(ConfigKeys.DEBUG_LOGINS)) {
            this.plugin.getLogger().info("Processing pre-login for " + uniqueId + " - " + username);
        }

        // remove the operator status before the player joins. (they get it back from auto-op, if it is enabled)
        if (!this.plugin.getConfiguration().get(ConfigKeys.OPS_ENABLED)) {
            final OfflinePlayerManager players = this.plugin.getBootstrap().getServer().players().offline();
            if (players.isOperator(uniqueId)) {
                players.setOperator(uniqueId, false);
            }
        }

        /* Actually process the login for the connection.
           We do this here to delay the login until the data is ready.
           If the login gets cancelled later on, then this will be cleaned up.

           This includes:
           - loading uuid data
           - loading permissions
           - creating a user instance in the UserManager for this connection.
           - setting up cached data. */
        try {
            final User user = loadUser(uniqueId, username);
            recordConnection(uniqueId);
            this.connections.put(e.connection(), uniqueId);
            this.plugin.getEventDispatcher().dispatchPlayerLoginProcess(uniqueId, username, user);
        } catch (final Exception ex) {
            this.plugin.getLogger().severe("Exception occurred whilst loading data for " + uniqueId + " - " + username, ex);

            // deny the connection
            this.deniedLogin.add(e.connection());
            AdventureBridge.refuseLogin(e, render(Message.LOADING_DATABASE_ERROR.build(), null));
            this.plugin.getEventDispatcher().dispatchPlayerLoginProcess(uniqueId, username, null);
        }
    }

    /**
     * Loads the data of a player who joined before LuckPerms was enabled.
     *
     * @param player the player
     */
    public void loadOnlinePlayer(final Player player) {
        if (this.connections.putIfAbsent(player.connection(), player.uuid()) != null) {
            return;
        }

        try {
            loadUser(player.uuid(), player.name());
            this.plugin.getContextManager().signalContextUpdate(player);
        } catch (final Exception e) {
            this.plugin.getLogger().severe("Exception occurred whilst loading data for " + player.uuid() + " - " + player.name(), e);
        }
    }

    private void onLoginAttemptMonitor(final ConnectionLoginAttemptEvent e) {
        // Check to see if this connection was denied at LOW, but has been allowed since then.
        if (this.deniedLogin.remove(e.connection()) && !e.isCancelled()) {
            this.plugin.getLogger().severe("Player connection was re-allowed for " + e.profile().uuid());
            AdventureBridge.refuseLogin(e, render(Message.LOADING_DATABASE_ERROR.build(), null));
        }
    }

    private void onPlayerJoin(final PlayerJoinEvent e) {
        /* Called when the player enters the world.
           At this point, the users data should be present and loaded. */

        final Player player = e.player();

        if (this.plugin.getConfiguration().get(ConfigKeys.DEBUG_LOGINS)) {
            this.plugin.getLogger().info("Processing login for " + player.uuid() + " - " + player.name());
        }

        handleLoggedIn(player.uuid());

        final User user = this.plugin.getUserManager().getIfLoaded(player.uuid());

        /* User instance is null for whatever reason. Could be that it was unloaded between the login attempt and now. */
        if (user == null) {
            this.plugin.getLogger().warn("User " + player.uuid() + " - " + player.name() +
                    " doesn't currently have data pre-loaded - denying login.");
            AdventureBridge.kick(player, render(Message.LOADING_STATE_ERROR.build(), AdventureBridge.getLocale(player)));
            return;
        }

        this.plugin.getContextManager().signalContextUpdate(player);
    }

    private void onPlayerQuit(final PlayerQuitEvent e) {
        // The player isn't necessarily disconnecting, they may also be going back to the configuration phase.
        // Keep their data loaded until they come back, or until the connection closes.
        recordConnection(e.player().uuid());
    }

    private void onConnectionClose(final ConnectionCloseEvent e) {
        final UUID uniqueId = this.connections.remove(e.connection());

        // The same player can have another connection open: when they attempt to login twice, the server
        // refuses the second connection and keeps the first.
        if (uniqueId != null && !this.connections.containsValue(uniqueId)) {
            handleDisconnect(uniqueId);
        }
    }

    private static JsonElement render(final Component message, final Locale locale) {
        return GsonComponentSerializer.gson().serializeToTree(TranslationManager.render(message, locale));
    }

}
